
CREATE TABLE payment_operations (
    id UUID PRIMARY KEY,
    operation_reference VARCHAR(255) NOT NULL UNIQUE,
    protocol VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    amount BIGINT,
    currency VARCHAR(10),
    request_fingerprint VARCHAR(128) NOT NULL,
    provider_reference VARCHAR(255),
    failure_reason TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_payment_operation_status
        CHECK (status IN (
            'PENDING',
            'PROCESSING',
            'SUCCEEDED',
            'FAILED',
            'UNKNOWN',
            'REQUIRES_RECONCILIATION'
        ))
);

CREATE TABLE idempotency_records (
    id UUID PRIMARY KEY,
    idempotency_key VARCHAR(255) NOT NULL UNIQUE,
    request_fingerprint VARCHAR(128) NOT NULL,
    operation_id UUID NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,

    CONSTRAINT fk_idempotency_operation
        FOREIGN KEY (operation_id)
        REFERENCES payment_operations(id)
);

CREATE INDEX idx_payment_operations_status
    ON payment_operations(status);

CREATE INDEX idx_payment_operations_created_at
    ON payment_operations(created_at);

CREATE INDEX idx_idempotency_records_expires_at
    ON idempotency_records(expires_at);

