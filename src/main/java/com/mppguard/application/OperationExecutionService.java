package com.mppguard.application;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.RetryPolicy;
import com.mppguard.domain.TransitionActor;
import com.mppguard.domain.exception.OperationNotFoundException;
import com.mppguard.observability.OperationMetrics;
import com.mppguard.persistence.entity.PaymentOperationAttemptEntity;
import com.mppguard.persistence.entity.PaymentOperationEntity;
import com.mppguard.persistence.entity.PaymentOperationEventEntity;
import com.mppguard.persistence.repository.PaymentOperationAttemptRepository;
import com.mppguard.persistence.repository.PaymentOperationEventRepository;
import com.mppguard.persistence.repository.PaymentOperationRepository;
import com.mppguard.port.ProviderAdapterRegistry;
import com.mppguard.port.ProviderRequest;
import com.mppguard.port.ProviderResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Performs one provider attempt and records what happened.
 *
 * <p>The provider call happens <strong>between</strong> two short transactions,
 * never inside one:
 *
 * <pre>
 *   tx1  PENDING/RETRY_SCHEDULED -> PROCESSING, insert attempt row (outcome = null)
 *   ---- provider call (no transaction, no locks held) ----
 *   tx2  complete attempt row, resolve status, append transition event
 * </pre>
 *
 * <p>Holding a database transaction open across a network call would pin a
 * connection for the provider's latency and turn a slow provider into database
 * contention. The cost of this ordering is that a process crash between the two
 * transactions leaves an attempt with no outcome — which is exactly the
 * evidence an operator needs, and precisely what the durable attempt row exists
 * to preserve.
 *
 * <p>Retry decisions are made in tx2 by {@link RetryPolicy}. Only failures that
 * provably produced no payment side effect are scheduled again; an ambiguous
 * result always becomes {@code UNKNOWN} and is left to reconciliation.
 */
@Service
public class OperationExecutionService {

    private static final Logger log = LoggerFactory.getLogger(OperationExecutionService.class);

    private final PaymentOperationRepository operations;
    private final PaymentOperationAttemptRepository attempts;
    private final PaymentOperationEventRepository events;
    private final ProviderAdapterRegistry adapters;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final OperationMetrics metrics;
    private final RetryPolicy retryPolicy;

    public OperationExecutionService(
            PaymentOperationRepository operations,
            PaymentOperationAttemptRepository attempts,
            PaymentOperationEventRepository events,
            ProviderAdapterRegistry adapters,
            TransactionTemplate transactionTemplate,
            Clock clock,
            OperationMetrics metrics,
            MppGuardProperties properties) {
        this.operations = operations;
        this.attempts = attempts;
        this.events = events;
        this.adapters = adapters;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.metrics = metrics;
        this.retryPolicy = properties.retry().toPolicy();
    }

    /**
     * Executes a single attempt for an operation that is {@code PENDING} or due
     * for a scheduled retry.
     *
     * <p>Idempotent by construction: an operation that is already executing or
     * already resolved is left untouched.
     */
    public void execute(UUID operationId) {
        AttemptStart start;
        try {
            start = transactionTemplate.execute(status -> beginAttempt(operationId));
        } catch (OptimisticLockingFailureException conflict) {
            // Another worker won the transition. Not an error: it is the lock
            // doing its job, and it prevents a duplicate provider call.
            log.debug("Operation {} was claimed by another worker", operationId);
            return;
        }

        if (start == null) {
            return;
        }

        ProviderResult result;
        long startedNanos = System.nanoTime();
        try {
            result = start.adapter().authorize(new ProviderRequest(
                    start.providerIdempotencyKey(), operationId,
                    start.amount(), start.currency(), start.protocol(),
                    start.simulationScenario()));
        } catch (RuntimeException transportFailure) {
            // The adapter threw, so we do not know whether the provider applied
            // the payment. Model it as unknown; never as a failure.
            log.warn("Provider call for operation {} threw; outcome is unknown", operationId, transportFailure);
            result = new ProviderResult.Uncertain(
                    "provider_call_exception:" + transportFailure.getClass().getSimpleName());
        }
        int latencyMs = (int) ((System.nanoTime() - startedNanos) / 1_000_000L);

        ResolvedOutcome outcome = ProviderOutcomeMapper.resolve(result);
        OperationStatus resolved = transactionTemplate.execute(
                status -> completeAttempt(start, outcome, latencyMs));

        if (resolved != null) {
            metrics.attemptCompleted(start.protocol(), resolved, latencyMs);
            metrics.operationResolved(resolved, outcome.failureCategory());
        }
    }

    private AttemptStart beginAttempt(UUID operationId) {
        PaymentOperationEntity operation = operations.findById(operationId)
                .orElseThrow(() -> new OperationNotFoundException(operationId));

        OperationStatus current = operation.getStatus();
        if (current != OperationStatus.PENDING && current != OperationStatus.RETRY_SCHEDULED) {
            return null;
        }

        Instant now = clock.instant();
        OperationStatus from = current;

        operation.transitionTo(OperationStatus.PROCESSING, now);
        operation.setLastAttemptAt(now);
        operation.setNextAttemptAt(null);
        operation.setRetryCount(operation.getRetryCount() + 1);
        // Stable per operation: a provider that deduplicates on this key cannot
        // apply the same payment twice, however often the attempt is replayed.
        String providerIdempotencyKey = operationId.toString();
        operation.setProviderIdempotencyKey(providerIdempotencyKey);
        operations.saveAndFlush(operation);

        PaymentOperationAttemptEntity attempt = attempts.saveAndFlush(
                PaymentOperationAttemptEntity.started(operationId, operation.getRetryCount(), now));

        events.save(PaymentOperationEventEntity.record(
                operationId, from, OperationStatus.PROCESSING,
                TransitionActor.ENGINE,
                from == OperationStatus.RETRY_SCHEDULED ? "RETRY_DISPATCHED" : "ATTEMPT_DISPATCHED",
                now));

        return new AttemptStart(
                operationId,
                attempt.getId(),
                operation.getRetryCount(),
                operation.getProtocol(),
                operation.getAmount(),
                operation.getCurrency(),
                providerIdempotencyKey,
                operation.getSimulationScenario(),
                adapters.require(operation.getProtocol()));
    }

    private OperationStatus completeAttempt(AttemptStart start, ResolvedOutcome outcome, int latencyMs) {
        Instant now = clock.instant();

        PaymentOperationEntity operation = operations.findById(start.operationId())
                .orElseThrow(() -> new OperationNotFoundException(start.operationId()));
        PaymentOperationAttemptEntity attempt = attempts.findById(start.attemptId())
                .orElseThrow(() -> new IllegalStateException("Attempt " + start.attemptId() + " disappeared"));

        attempt.complete(outcome.attemptOutcome(), outcome.failureCategory(),
                outcome.providerReference(), latencyMs, now);
        attempts.saveAndFlush(attempt);

        OperationStatus from = operation.getStatus();
        operation.setFailureCategory(outcome.failureCategory());
        operation.setFailureReason(outcome.reason());
        if (outcome.providerReference() != null) {
            operation.setProviderReference(outcome.providerReference());
        }

        OperationStatus resolvedStatus;
        String reasonCode;

        if (outcome.isRetryableFailure()
                && retryPolicy.canRetry(
                        operation.getRetryCount(), outcome.failureCategory(), operation.getCreatedAt(), now)) {
            Duration delay = retryPolicy.delayFor(operation.getRetryCount());
            resolvedStatus = OperationStatus.RETRY_SCHEDULED;
            operation.transitionTo(resolvedStatus, now);
            operation.setNextAttemptAt(now.plus(delay));
            operations.saveAndFlush(operation);
            reasonCode = "RETRY_SCHEDULED";
            metrics.retryScheduled(outcome.failureCategory());
            log.info("Operation {} scheduled for retry {} in {}ms",
                    start.operationId(), operation.getRetryCount() + 1, delay.toMillis());
        } else {
            resolvedStatus = outcome.status();
            operation.transitionTo(resolvedStatus, now);
            operation.setNextAttemptAt(null);
            operations.saveAndFlush(operation);
            reasonCode = reasonCode(resolvedStatus);

            if (outcome.isRetryableFailure()) {
                boolean deadlineExceeded = retryPolicy.deadlineExceeded(operation.getCreatedAt(), now);
                reasonCode = deadlineExceeded ? "RETRY_DEADLINE_EXCEEDED" : "RETRY_EXHAUSTED";
                metrics.retryExhausted(outcome.failureCategory(), deadlineExceeded);
            }
        }

        events.save(PaymentOperationEventEntity.record(
                start.operationId(), from, resolvedStatus,
                TransitionActor.ENGINE, reasonCode, now));

        return resolvedStatus;
    }

    private String reasonCode(OperationStatus status) {
        return switch (status) {
            case SUCCEEDED -> "PROVIDER_APPROVED";
            case FAILED -> "PROVIDER_DECLINED";
            case UNKNOWN -> "PROVIDER_OUTCOME_UNKNOWN";
            case REQUIRES_RECONCILIATION -> "ESCALATED_FOR_RECONCILIATION";
            case PROCESSING -> "ATTEMPT_DISPATCHED";
            case RETRY_SCHEDULED -> "RETRY_SCHEDULED";
            case PENDING -> "OPERATION_CREATED";
        };
    }
}
