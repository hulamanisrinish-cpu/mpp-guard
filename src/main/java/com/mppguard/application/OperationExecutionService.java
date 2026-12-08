package com.mppguard.application;

import com.mppguard.domain.OperationStatus;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Performs one provider attempt and records what happened.
 *
 * <p>The provider call happens <strong>between</strong> two short transactions,
 * never inside one:
 *
 * <pre>
 *   tx1  PENDING -> PROCESSING, insert attempt row (outcome = null)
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

    public OperationExecutionService(
            PaymentOperationRepository operations,
            PaymentOperationAttemptRepository attempts,
            PaymentOperationEventRepository events,
            ProviderAdapterRegistry adapters,
            TransactionTemplate transactionTemplate,
            Clock clock,
            OperationMetrics metrics) {
        this.operations = operations;
        this.attempts = attempts;
        this.events = events;
        this.adapters = adapters;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.metrics = metrics;
    }

    /**
     * Executes a single attempt for a {@code PENDING} operation.
     *
     * <p>Idempotent by construction: an operation that is already executing or
     * already resolved is left untouched.
     */
    public void execute(UUID operationId) {
        AttemptStart start = transactionTemplate.execute(status -> beginAttempt(operationId));
        if (start == null) {
            return;
        }

        ProviderResult result;
        long startedNanos = System.nanoTime();
        try {
            result = start.adapter().authorize(new ProviderRequest(
                    start.providerIdempotencyKey(), operationId,
                    start.amount(), start.currency(), start.protocol()));
        } catch (RuntimeException transportFailure) {
            // The adapter threw, so we do not know whether the provider applied
            // the payment. Model it as unknown; never as a failure.
            log.warn("Provider call for operation {} threw; outcome is unknown", operationId, transportFailure);
            result = new ProviderResult.Uncertain(
                    "provider_call_exception:" + transportFailure.getClass().getSimpleName());
        }
        int latencyMs = (int) ((System.nanoTime() - startedNanos) / 1_000_000L);

        ResolvedOutcome outcome = ProviderOutcomeMapper.resolve(result);
        transactionTemplate.executeWithoutResult(status -> completeAttempt(start, outcome, latencyMs));
        metrics.operationResolved(outcome.status(), outcome.failureCategory());
    }

    private AttemptStart beginAttempt(UUID operationId) {
        PaymentOperationEntity operation = operations.findById(operationId)
                .orElseThrow(() -> new OperationNotFoundException(operationId));

        if (operation.getStatus() != OperationStatus.PENDING) {
            return null;
        }

        Instant now = clock.instant();
        OperationStatus from = operation.getStatus();

        operation.transitionTo(OperationStatus.PROCESSING, now);
        operation.setLastAttemptAt(now);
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
                TransitionActor.ENGINE, "ATTEMPT_DISPATCHED", now));

        return new AttemptStart(
                operationId,
                attempt.getId(),
                operation.getProtocol(),
                operation.getAmount(),
                operation.getCurrency(),
                providerIdempotencyKey,
                adapters.require(operation.getProtocol()));
    }

    private void completeAttempt(AttemptStart start, ResolvedOutcome outcome, int latencyMs) {
        Instant now = clock.instant();

        PaymentOperationEntity operation = operations.findById(start.operationId())
                .orElseThrow(() -> new OperationNotFoundException(start.operationId()));
        PaymentOperationAttemptEntity attempt = attempts.findById(start.attemptId())
                .orElseThrow(() -> new IllegalStateException("Attempt " + start.attemptId() + " disappeared"));

        attempt.complete(outcome.attemptOutcome(), outcome.failureCategory(),
                outcome.providerReference(), latencyMs, now);
        attempts.saveAndFlush(attempt);

        OperationStatus from = operation.getStatus();
        operation.transitionTo(outcome.status(), now);
        if (outcome.providerReference() != null) {
            operation.setProviderReference(outcome.providerReference());
        }
        operation.setFailureCategory(outcome.failureCategory());
        operation.setFailureReason(outcome.reason());
        operations.saveAndFlush(operation);

        events.save(PaymentOperationEventEntity.record(
                start.operationId(), from, outcome.status(),
                TransitionActor.ENGINE, reasonCode(outcome.status()), now));
    }

    private String reasonCode(OperationStatus status) {
        return switch (status) {
            case SUCCEEDED -> "PROVIDER_APPROVED";
            case FAILED -> "PROVIDER_DECLINED";
            case UNKNOWN -> "PROVIDER_OUTCOME_UNKNOWN";
            case REQUIRES_RECONCILIATION -> "ESCALATED_FOR_RECONCILIATION";
            case PROCESSING -> "ATTEMPT_DISPATCHED";
            case PENDING -> "OPERATION_CREATED";
        };
    }
}
