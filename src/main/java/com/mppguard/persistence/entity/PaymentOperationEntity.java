package com.mppguard.persistence.entity;

import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * The current state of a payment operation.
 *
 * <p>JPA entity rather than a mapped domain object: the aggregate carries
 * persistence identity and optimistic locking, while all rules that matter
 * (legal transitions, retry safety) live in {@code com.mppguard.domain} and are
 * tested without a database. See docs/adr/0002-domain-vs-persistence.md.
 *
 * <p>{@code version} makes concurrent transitions fail instead of silently
 * overwriting each other.
 */
@Entity
@Table(name = "payment_operations")
public class PaymentOperationEntity {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "operation_reference", nullable = false, unique = true, length = 255, updatable = false)
    private String operationReference;

    @Column(name = "protocol", nullable = false, length = 50, updatable = false)
    private String protocol;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 30)
    private OperationStatus status;

    @Column(name = "amount", nullable = false, updatable = false)
    private long amount;

    @Column(name = "currency", nullable = false, length = 10, updatable = false)
    private String currency;

    @Column(name = "request_fingerprint", nullable = false, length = 128, updatable = false)
    private String requestFingerprint;

    @Column(name = "provider_reference", length = 255)
    private String providerReference;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "failure_category", length = 40)
    private FailureCategory failureCategory;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "provider_idempotency_key", length = 255)
    private String providerIdempotencyKey;

    /** Simulation scenario that produced this operation, replayable by retries. */
    @Column(name = "simulation_scenario", length = 40)
    private String simulationScenario;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected PaymentOperationEntity() {
        // for JPA
    }

    public static PaymentOperationEntity newPending(
            String operationReference,
            String protocol,
            long amount,
            String currency,
            String requestFingerprint,
            Instant createdAt) {
        PaymentOperationEntity operation = new PaymentOperationEntity();
        operation.operationReference = operationReference;
        operation.protocol = protocol;
        operation.amount = amount;
        operation.currency = currency;
        operation.requestFingerprint = requestFingerprint;
        operation.status = OperationStatus.PENDING;
        operation.retryCount = 0;
        operation.createdAt = createdAt;
        operation.updatedAt = createdAt;
        return operation;
    }

    /**
     * Moves the operation to {@code target}, refusing illegal moves.
     *
     * @throws com.mppguard.domain.InvalidOperationTransitionException when the
     *         move violates the lifecycle graph
     */
    public void transitionTo(OperationStatus target, Instant at) {
        status.requireTransitionTo(target);
        this.status = target;
        this.updatedAt = at;
    }

    public UUID getId() {
        return id;
    }

    public String getOperationReference() {
        return operationReference;
    }

    public String getProtocol() {
        return protocol;
    }

    public OperationStatus getStatus() {
        return status;
    }

    public long getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public void setProviderReference(String providerReference) {
        this.providerReference = providerReference;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public FailureCategory getFailureCategory() {
        return failureCategory;
    }

    public void setFailureCategory(FailureCategory failureCategory) {
        this.failureCategory = failureCategory;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(int retryCount) {
        this.retryCount = retryCount;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public void setNextAttemptAt(Instant nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public void setLastAttemptAt(Instant lastAttemptAt) {
        this.lastAttemptAt = lastAttemptAt;
    }

    public String getSimulationScenario() {
        return simulationScenario;
    }

    public void setSimulationScenario(String simulationScenario) {
        this.simulationScenario = simulationScenario;
    }

    public String getProviderIdempotencyKey() {
        return providerIdempotencyKey;
    }

    public void setProviderIdempotencyKey(String providerIdempotencyKey) {
        this.providerIdempotencyKey = providerIdempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
