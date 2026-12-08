package com.mppguard.persistence.entity;

import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.TransitionActor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable record of one lifecycle transition.
 *
 * <p>Append-only by convention and by design: nothing in the application updates
 * or deletes these rows, so the history of an operation cannot be rewritten
 * after the fact.
 */
@Entity
@Table(name = "payment_operation_events")
public class PaymentOperationEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "operation_id", nullable = false, updatable = false)
    private UUID operationId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "from_status", length = 30, updatable = false)
    private OperationStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "to_status", nullable = false, length = 30, updatable = false)
    private OperationStatus toStatus;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "actor", nullable = false, length = 20, updatable = false)
    private TransitionActor actor;

    @Column(name = "reason_code", length = 60, updatable = false)
    private String reasonCode;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected PaymentOperationEventEntity() {
        // for JPA
    }

    public static PaymentOperationEventEntity record(
            UUID operationId,
            OperationStatus fromStatus,
            OperationStatus toStatus,
            TransitionActor actor,
            String reasonCode,
            Instant occurredAt) {
        PaymentOperationEventEntity event = new PaymentOperationEventEntity();
        event.operationId = operationId;
        event.fromStatus = fromStatus;
        event.toStatus = toStatus;
        event.actor = actor;
        event.reasonCode = reasonCode;
        event.occurredAt = occurredAt;
        return event;
    }

    public Long getId() {
        return id;
    }

    public UUID getOperationId() {
        return operationId;
    }

    public OperationStatus getFromStatus() {
        return fromStatus;
    }

    public OperationStatus getToStatus() {
        return toStatus;
    }

    public TransitionActor getActor() {
        return actor;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
