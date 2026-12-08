package com.mppguard.persistence.repository;

import com.mppguard.persistence.entity.PaymentOperationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PaymentOperationRepository
        extends JpaRepository<PaymentOperationEntity, UUID>, JpaSpecificationExecutor<PaymentOperationEntity> {

    /**
     * Claims due retries for one worker sweep.
     *
     * <p>{@code FOR UPDATE SKIP LOCKED} is the concurrency strategy: two workers
     * polling at the same instant each get a disjoint set instead of blocking on
     * the same row. The lock is held only for this short selection transaction;
     * the provider call never runs inside it. Optimistic locking on the operation
     * row is the second line of defence, so even a lost race cannot dispatch the
     * same attempt twice.
     */
    @Query(value = """
            SELECT id
            FROM payment_operations
            WHERE status = 'RETRY_SCHEDULED'
              AND next_attempt_at IS NOT NULL
              AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockDueRetries(@Param("now") Instant now, @Param("batchSize") int batchSize);

    /**
     * Finds operations whose PROCESSING lease expired: the worker disappeared
     * between dispatch and completion. Such a call may have reached the provider,
     * so the only safe destination is UNKNOWN.
     */
    @Query(value = """
            SELECT id
            FROM payment_operations
            WHERE status = 'PROCESSING'
              AND last_attempt_at IS NOT NULL
              AND last_attempt_at < :staleBefore
            ORDER BY last_attempt_at
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockStaleProcessing(@Param("staleBefore") Instant staleBefore, @Param("batchSize") int batchSize);

    /**
     * Unknown operations that are due for another automated look: fewer than
     * {@code maxAttempts} lookups so far, and none finished after {@code since}.
     */
    @Query(value = """
            SELECT o.id
            FROM payment_operations o
            WHERE o.status = 'UNKNOWN'
              AND (SELECT count(*)
                   FROM payment_operation_reconciliations r
                   WHERE r.operation_id = o.id) < :maxAttempts
              AND NOT EXISTS (SELECT 1
                              FROM payment_operation_reconciliations r2
                              WHERE r2.operation_id = o.id
                                AND r2.finished_at IS NOT NULL
                                AND r2.finished_at > :since)
            ORDER BY o.updated_at
            LIMIT :batchSize
            FOR UPDATE OF o SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockReconciliationCandidates(
            @Param("since") Instant since,
            @Param("maxAttempts") int maxAttempts,
            @Param("batchSize") int batchSize);

    long countByStatusIn(java.util.Collection<com.mppguard.domain.OperationStatus> statuses);
}
