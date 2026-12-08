package com.mppguard.application;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.observability.OperationMetrics;
import com.mppguard.observability.WorkerStatus;
import com.mppguard.persistence.repository.PaymentOperationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Dispatches due retries.
 *
 * <p>Two phases, on purpose:
 *
 * <ol>
 *   <li><strong>Claim</strong> — one short transaction selects due operations
 *       with {@code FOR UPDATE SKIP LOCKED}. Concurrent workers get disjoint
 *       batches instead of racing.</li>
 *   <li><strong>Dispatch</strong> — each operation is executed in its own
 *       attempt transactions, so one slow provider call cannot delay the rest of
 *       the batch.</li>
 * </ol>
 *
 * <p>Locks are released when the claim transaction commits, so the status check
 * and optimistic locking in the execution service are what ultimately guarantee
 * a single dispatch.
 */
@Service
public class RetryDispatchService {

    private static final Logger log = LoggerFactory.getLogger(RetryDispatchService.class);
    public static final String WORKER = "retry";

    private final PaymentOperationRepository operations;
    private final OperationExecutionService executionService;
    private final TransactionTemplate transactionTemplate;
    private final OperationMetrics metrics;
    private final WorkerStatus workerStatus;
    private final MppGuardProperties properties;

    public RetryDispatchService(
            PaymentOperationRepository operations,
            OperationExecutionService executionService,
            TransactionTemplate transactionTemplate,
            OperationMetrics metrics,
            WorkerStatus workerStatus,
            MppGuardProperties properties) {
        this.operations = operations;
        this.executionService = executionService;
        this.transactionTemplate = transactionTemplate;
        this.metrics = metrics;
        this.workerStatus = workerStatus;
        this.properties = properties;
    }

    /**
     * Runs one sweep.
     *
     * @param now the instant used to decide which retries are due
     * @return number of operations dispatched
     */
    public int dispatchDue(Instant now) {
        int batchSize = properties.retry().worker().batchSize();
        List<UUID> due = transactionTemplate.execute(
                status -> operations.lockDueRetries(now, batchSize));

        if (due == null || due.isEmpty()) {
            workerStatus.recordRun(WORKER, 0);
            return 0;
        }

        int dispatched = 0;
        for (UUID operationId : due) {
            try {
                executionService.execute(operationId);
                dispatched++;
            } catch (RuntimeException failure) {
                // One broken operation must not starve the batch. The row stays
                // RETRY_SCHEDULED with its next_attempt_at intact, so the next
                // sweep picks it up again.
                log.error("Retry dispatch failed for operation {}", operationId, failure);
                metrics.workerFailure(WORKER);
                workerStatus.recordFailure(WORKER, failure.getClass().getSimpleName());
            }
        }

        workerStatus.recordRun(WORKER, dispatched);
        if (dispatched > 0) {
            log.debug("Retry worker dispatched {} operation(s)", dispatched);
        }
        return dispatched;
    }
}
