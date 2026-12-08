-- ---------------------------------------------------------------------------
-- V2 — Idempotency scoping, payment invariants, and operation history.
--
-- V1 is immutable and already applied (see flyway_schema_history checksum).
-- This migration is additive except for one deliberate, replaced constraint:
--   the global UNIQUE(idempotency_key) is replaced by UNIQUE(scope, idempotency_key).
--
-- Optional rollback: see docs/DATABASE.md. Flyway Community Edition has no
-- automatic undo, so rollback is a documented manual procedure.
-- ---------------------------------------------------------------------------

-- ---------------------------------------------------------------------------
-- 1) Idempotency keys are scoped to a caller.
--
-- V1 enforced a single global uniqueness domain, so two unrelated callers both
-- sending "retry-1" would collide and receive a false payload-conflict error.
--
-- The constraint name below was verified against PostgreSQL (pg_constraint) as
--   idempotency_records_idempotency_key_key
-- but it is discovered dynamically rather than hard-coded, so the migration is
-- still correct in any environment where the auto-generated name differs.
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    existing_constraint text;
BEGIN
    FOR existing_constraint IN
        SELECT con.conname
        FROM pg_constraint con
                 JOIN pg_class rel ON rel.oid = con.conrelid
                 JOIN pg_namespace ns ON ns.oid = rel.relnamespace
        WHERE ns.nspname = current_schema()
          AND rel.relname = 'idempotency_records'
          AND con.contype = 'u'
          -- exactly the uniqueness domain (idempotency_key) and nothing wider
          -- attname is of type name; cast to text so the comparison is text[] = text[]
          AND (SELECT array_agg(att.attname::text ORDER BY att.attname::text)
               FROM unnest(con.conkey) AS key_attnum
                        JOIN pg_attribute att
                             ON att.attrelid = con.conrelid
                                 AND att.attnum = key_attnum) = ARRAY ['idempotency_key']::text[]
        LOOP
            EXECUTE format('ALTER TABLE idempotency_records DROP CONSTRAINT %I', existing_constraint);
        END LOOP;
END
$$;

ALTER TABLE idempotency_records
    ADD COLUMN scope VARCHAR(100) NOT NULL DEFAULT 'default';

ALTER TABLE idempotency_records
    ADD CONSTRAINT uq_idempotency_scope_key UNIQUE (scope, idempotency_key);

ALTER TABLE idempotency_records
    ADD CONSTRAINT chk_idempotency_scope_not_blank
        CHECK (length(btrim(scope)) > 0);

-- ---------------------------------------------------------------------------
-- 2) Payment invariants.
--
-- Both tables were verified empty before this migration was authored, so the
-- NOT NULL changes need no backfill. If this migration is ever applied to a
-- populated database it must be preceded by a data migration instead.
-- ---------------------------------------------------------------------------
ALTER TABLE payment_operations ALTER COLUMN amount SET NOT NULL;
ALTER TABLE payment_operations ALTER COLUMN currency SET NOT NULL;

ALTER TABLE payment_operations
    ADD CONSTRAINT chk_payment_amount_positive CHECK (amount > 0);

ALTER TABLE payment_operations
    ADD CONSTRAINT chk_payment_currency_format CHECK (currency ~ '^[A-Z]{3}$');

ALTER TABLE payment_operations
    ADD CONSTRAINT chk_payment_protocol_not_blank CHECK (length(btrim(protocol)) > 0);

-- ---------------------------------------------------------------------------
-- 3) State needed by the reliability engine.
-- ---------------------------------------------------------------------------
ALTER TABLE payment_operations ADD COLUMN failure_category VARCHAR(40);
ALTER TABLE payment_operations ADD COLUMN retry_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE payment_operations ADD COLUMN next_attempt_at TIMESTAMPTZ;
ALTER TABLE payment_operations ADD COLUMN last_attempt_at TIMESTAMPTZ;
ALTER TABLE payment_operations ADD COLUMN provider_idempotency_key VARCHAR(255);
-- Optimistic locking: prevents lost updates between concurrent transitions.
ALTER TABLE payment_operations ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE payment_operations
    ADD CONSTRAINT chk_payment_retry_count_non_negative CHECK (retry_count >= 0);

-- ---------------------------------------------------------------------------
-- 4) Attempt history: one row per provider call.
--
-- outcome is nullable on purpose: an attempt is inserted when the call starts
-- and completed later, so a crash mid-call leaves a durable, visible record of
-- an in-flight attempt instead of silently losing it.
-- ---------------------------------------------------------------------------
CREATE TABLE payment_operation_attempts (
    id UUID PRIMARY KEY,
    operation_id UUID NOT NULL
        REFERENCES payment_operations (id) ON DELETE CASCADE,
    attempt_number INTEGER NOT NULL,
    outcome VARCHAR(30),
    failure_category VARCHAR(40),
    provider_reference VARCHAR(255),
    latency_ms INTEGER,
    injected_fault VARCHAR(40),
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ,

    CONSTRAINT uq_attempt_number UNIQUE (operation_id, attempt_number),
    CONSTRAINT chk_attempt_number_positive CHECK (attempt_number > 0),
    CONSTRAINT chk_attempt_latency_non_negative CHECK (latency_ms IS NULL OR latency_ms >= 0)
);

-- ---------------------------------------------------------------------------
-- 5) Immutable state-transition log.
--
-- The current status on payment_operations says where an operation is; this
-- table says how it got there and who moved it.
-- ---------------------------------------------------------------------------
CREATE TABLE payment_operation_events (
    id BIGSERIAL PRIMARY KEY,
    operation_id UUID NOT NULL
        REFERENCES payment_operations (id) ON DELETE CASCADE,
    from_status VARCHAR(30),
    to_status VARCHAR(30) NOT NULL,
    actor VARCHAR(20) NOT NULL,
    reason_code VARCHAR(60),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------------------------------------------------------------------------
-- 6) Indexes for the reliability engine's access patterns.
-- ---------------------------------------------------------------------------
CREATE INDEX idx_ops_next_attempt
    ON payment_operations (next_attempt_at)
    WHERE status IN ('PENDING', 'PROCESSING');

CREATE INDEX idx_ops_reconciliation_queue
    ON payment_operations (created_at)
    WHERE status IN ('UNKNOWN', 'REQUIRES_RECONCILIATION');

CREATE INDEX idx_attempts_operation
    ON payment_operation_attempts (operation_id, attempt_number);

CREATE INDEX idx_events_operation
    ON payment_operation_events (operation_id, occurred_at);
