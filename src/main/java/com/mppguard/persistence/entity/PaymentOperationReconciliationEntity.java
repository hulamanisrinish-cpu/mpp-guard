package com.mppguard.persistence.entity;

import com.mppguard.domain.ReconciliationOutcome;
import com.mppguard.domain.ReconciliationTrigger;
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
 * One provider reconciliation lookup.
 *
 * <p>Inserted before the lookup and completed afterwards, for the same reason as
 * provider attempts: an interrupted lookup must remain visible.
 */
@Entity
@Table(name = "payment_operation_reconciliations")
public class PaymentOperationReconciliationEntity {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "operation_id", nullable = false, updatable = false)
    private UUID operationId;

    @Column(name = "reconciliation_number", nullable = false, updatable = false)
    private int reconciliationNumber;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "outcome", nullable = false, length = 30)
    private ReconciliationOutcome outcome;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "source", nullable = false, length = 20)
    private ReconciliationTrigger source;

    @Column(name = "provider_reference", length = 255)
    private String providerReference;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "detail", columnDefinition = "text")
    private String detail;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected PaymentOperationReconciliationEntity() {
        // for JPA
    }

    public static PaymentOperationReconciliationEntity started(
            UUID operationId, int reconciliationNumber, ReconciliationTrigger source, Instant startedAt) {
        PaymentOperationReconciliationEntity entity = new PaymentOperationReconciliationEntity();
        entity.operationId = operationId;
        entity.reconciliationNumber = reconciliationNumber;
        entity.source = source;
        entity.startedAt = startedAt;
        // Outcome is NOT NULL, so record the honest default until the lookup returns.
        entity.outcome = ReconciliationOutcome.STILL_UNKNOWN;
        return entity;
    }

    public void complete(
            ReconciliationOutcome outcome,
            String providerReference,
            String detail,
            Instant finishedAt) {
        this.outcome = outcome;
        this.providerReference = providerReference;
        this.detail = detail;
        this.finishedAt = finishedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOperationId() {
        return operationId;
    }

    public int getReconciliationNumber() {
        return reconciliationNumber;
    }

    public ReconciliationOutcome getOutcome() {
        return outcome;
    }

    public ReconciliationTrigger getSource() {
        return source;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public String getDetail() {
        return detail;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
