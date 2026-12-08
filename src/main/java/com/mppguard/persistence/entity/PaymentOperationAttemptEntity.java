package com.mppguard.persistence.entity;

import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * One provider call.
 *
 * <p>The row is inserted when the call starts, with {@code outcome} still null,
 * and completed when it returns. That ordering is what makes an interrupted
 * execution visible: a crash mid-call leaves an attempt with no outcome instead
 * of erasing the evidence and leaving an operator to guess whether money moved.
 */
@Entity
@Table(name = "payment_operation_attempts")
public class PaymentOperationAttemptEntity {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "operation_id", nullable = false, updatable = false)
    private UUID operationId;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "outcome", length = 30)
    private AttemptOutcome outcome;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "failure_category", length = 40)
    private FailureCategory failureCategory;

    @Column(name = "provider_reference", length = 255)
    private String providerReference;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected PaymentOperationAttemptEntity() {
        // for JPA
    }

    public static PaymentOperationAttemptEntity started(UUID operationId, int attemptNumber, Instant startedAt) {
        PaymentOperationAttemptEntity attempt = new PaymentOperationAttemptEntity();
        attempt.operationId = operationId;
        attempt.attemptNumber = attemptNumber;
        attempt.startedAt = startedAt;
        return attempt;
    }

    public void complete(
            AttemptOutcome outcome,
            FailureCategory failureCategory,
            String providerReference,
            Integer latencyMs,
            Instant finishedAt) {
        this.outcome = outcome;
        this.failureCategory = failureCategory;
        this.providerReference = providerReference;
        this.latencyMs = latencyMs;
        this.finishedAt = finishedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOperationId() {
        return operationId;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public AttemptOutcome getOutcome() {
        return outcome;
    }

    public FailureCategory getFailureCategory() {
        return failureCategory;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public Integer getLatencyMs() {
        return latencyMs;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
