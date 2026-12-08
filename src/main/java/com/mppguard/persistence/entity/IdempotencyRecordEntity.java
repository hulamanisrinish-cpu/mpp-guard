package com.mppguard.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * The database-side record that a key has been claimed.
 *
 * <p>This table is authoritative for idempotency. Its
 * {@code UNIQUE (scope, idempotency_key)} constraint — not application logic —
 * decides which of several concurrent requests wins.
 *
 * <p>{@code operation_id} also carries its own {@code UNIQUE} constraint from
 * V1, so one operation can never be claimed by two keys.
 */
@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecordEntity {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "scope", nullable = false, length = 100)
    private String scope;

    @Column(name = "idempotency_key", nullable = false, length = 255, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", nullable = false, length = 128, updatable = false)
    private String requestFingerprint;

    @Column(name = "operation_id", nullable = false, updatable = false)
    private UUID operationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    protected IdempotencyRecordEntity() {
        // for JPA
    }

    public static IdempotencyRecordEntity claim(
            String scope,
            String idempotencyKey,
            String requestFingerprint,
            UUID operationId,
            Instant createdAt,
            Instant expiresAt) {
        IdempotencyRecordEntity record = new IdempotencyRecordEntity();
        record.scope = scope;
        record.idempotencyKey = idempotencyKey;
        record.requestFingerprint = requestFingerprint;
        record.operationId = operationId;
        record.createdAt = createdAt;
        record.expiresAt = expiresAt;
        return record;
    }

    public UUID getId() {
        return id;
    }

    public String getScope() {
        return scope;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public UUID getOperationId() {
        return operationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
