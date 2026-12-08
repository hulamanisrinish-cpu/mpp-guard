# Database relationships

```mermaid
erDiagram
    PAYMENT_OPERATIONS ||--o| IDEMPOTENCY_RECORDS : "claimed by"
    PAYMENT_OPERATIONS ||--o{ PAYMENT_OPERATION_ATTEMPTS : "has"
    PAYMENT_OPERATIONS ||--o{ PAYMENT_OPERATION_EVENTS : "records"
    PAYMENT_OPERATIONS ||--o{ PAYMENT_OPERATION_RECONCILIATIONS : "reconciled by"

    PAYMENT_OPERATIONS {
        uuid id PK
        varchar operation_reference UK
        varchar protocol
        varchar status "PENDING..REQUIRES_RECONCILIATION"
        bigint amount "minor units, > 0"
        varchar currency "ISO-4217, 3 uppercase"
        varchar request_fingerprint
        varchar provider_reference
        text failure_reason
        varchar failure_category
        int retry_count
        timestamptz next_attempt_at
        timestamptz last_attempt_at
        varchar provider_idempotency_key
        varchar simulation_scenario
        timestamptz created_at
        timestamptz updated_at
        bigint version "optimistic lock"
    }

    IDEMPOTENCY_RECORDS {
        uuid id PK
        varchar scope "UNIQUE with idempotency_key"
        varchar idempotency_key
        varchar request_fingerprint
        uuid operation_id UK
        timestamptz created_at
        timestamptz expires_at
    }

    PAYMENT_OPERATION_ATTEMPTS {
        uuid id PK
        uuid operation_id FK
        int attempt_number "UNIQUE per operation"
        varchar outcome "null while in flight"
        varchar failure_category
        varchar provider_reference
        int latency_ms
        timestamptz started_at
        timestamptz finished_at
    }

    PAYMENT_OPERATION_EVENTS {
        bigserial id PK
        uuid operation_id FK
        varchar from_status
        varchar to_status
        varchar actor "CLIENT/ENGINE/RECONCILER/OPERATOR"
        varchar reason_code
        timestamptz occurred_at
    }

    PAYMENT_OPERATION_RECONCILIATIONS {
        uuid id PK
        uuid operation_id FK
        int reconciliation_number "UNIQUE per operation"
        varchar outcome
        varchar source "AUTOMATED/MANUAL"
        varchar provider_reference
        text detail
        timestamptz started_at
        timestamptz finished_at
    }
```

Worker access patterns are served by partial indexes:
`idx_ops_due_retry (next_attempt_at) WHERE status = 'RETRY_SCHEDULED'` and
`idx_ops_stale_processing (last_attempt_at) WHERE status = 'PROCESSING'`.
