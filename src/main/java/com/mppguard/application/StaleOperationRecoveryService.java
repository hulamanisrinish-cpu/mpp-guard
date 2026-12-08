package com.mppguard.application;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.TransitionActor;
import com.mppguard.observability.OperationMetrics;
import com.mppguard.observability.WorkerStatus;
import com.mppguard.persistence.entity.PaymentOperationAttemptEntity;
import com.mppguard.persistence.entity.PaymentOperationEntity;
import com.mppguard.persistence.entity.PaymentOperationEventEntity;
import com.mppguard.persistence.repository.PaymentOperationAttemptRepository;
import com.mppguard.persistence.repository.PaymentOperationEventRepository;
import com.mppguard.persistence.repository.PaymentOperationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Recovers operations whose worker died mid-attempt.
 *
 * <p>A {@code PROCESSING} operation that has not moved for longer than the lease
 * timeout means the process that dispatched it is gone. The provider may or may
 * not have applied the payment, so recovery <strong>never re-dispatches</strong>:
 * it closes the dangling attempt as uncertain and moves the operation to
 * {@code UNKNOWN}, where reconciliation takes over. Re-dispatching here would be
 * the textbook double-payment bug.
 */
@Service
public class StaleOperationRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(StaleOperationRecoveryService.class);
    public static final String WORKER = "recovery";

    private final PaymentOperationRepository operations;
    private final PaymentOperationAttemptRepository attempts;
    private final PaymentOperationEventRepository events;
    private final TransactionTemplate transactionTemplate;
    private final OperationMetrics metrics;
    private final WorkerStatus workerStatus;
    private final MppGuardProperties properties;

    public StaleOperationRecoveryService(
            PaymentOperationRepository operations,
            PaymentOperationAttemptRepository attempts,
            PaymentOperationEventRepository events,
            TransactionTemplate transactionTemplate,
            OperationMetrics metrics,
            WorkerStatus workerStatus,
            MppGuardProperties properties) {
        this.operations = operations;
        this.attempts = attempts;
        this.events = events;
        this.transactionTemplate = transactionTemplate;
        this.metrics = metrics;
        this.workerStatus = workerStatus;
        this.properties = properties;
    }

    /**
     * Runs one recovery sweep.
     *
     * @param now the instant from which the lease age is measured
     * @return number of operations recovered
     */
    public int recoverAbandoned(Instant now) {
        Instant staleBefore = now.minus(properties.recovery().staleProcessingTimeout());
        int batchSize = properties.recovery().batchSize();

        List<UUID> stale = transactionTemplate.execute(
                status -> operations.lockStaleProcessing(staleBefore, batchSize));

        if (stale == null || stale.isEmpty()) {
            workerStatus.recordRun(WORKER, 0);
            return 0;
        }

        int recovered = 0;
        for (UUID operationId : stale) {
            try {
                Boolean changed = transactionTemplate.execute(status -> recoverOne(operationId, now));
                if (Boolean.TRUE.equals(changed)) {
                    recovered++;
                }
            } catch (RuntimeException failure) {
                log.error("Lease recovery failed for operation {}", operationId, failure);
                metrics.workerFailure(WORKER);
                workerStatus.recordFailure(WORKER, failure.getClass().getSimpleName());
            }
        }

        workerStatus.recordRun(WORKER, recovered);
        if (recovered > 0) {
            log.warn("Recovered {} abandoned operation(s) into UNKNOWN for reconciliation", recovered);
        }
        return recovered;
    }

    private boolean recoverOne(UUID operationId, Instant now) {
        PaymentOperationEntity operation = operations.findById(operationId).orElse(null);
        if (operation == null || operation.getStatus() != OperationStatus.PROCESSING) {
            return false;
        }

        List<PaymentOperationAttemptEntity> openAttempts =
                attempts.findByOperationIdAndFinishedAtIsNullOrderByAttemptNumberAsc(operationId);
        for (PaymentOperationAttemptEntity attempt : openAttempts) {
            attempt.complete(AttemptOutcome.UNCERTAIN, FailureCategory.AMBIGUOUS, null, null, now);
            attempts.save(attempt);
        }

        operation.transitionTo(OperationStatus.UNKNOWN, now);
        operation.setFailureCategory(FailureCategory.AMBIGUOUS);
        operation.setFailureReason("Worker lease expired during provider call; outcome unknown");
        operations.saveAndFlush(operation);

        events.save(PaymentOperationEventEntity.record(
                operationId, OperationStatus.PROCESSING, OperationStatus.UNKNOWN,
                TransitionActor.ENGINE, "ATTEMPT_LEASE_EXPIRED", now));

        return true;
    }
}
