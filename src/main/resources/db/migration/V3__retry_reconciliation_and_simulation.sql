-- ---------------------------------------------------------------------------
-- V3 — Durable retry scheduling, reconciliation history and failure simulation.
--
-- V1 and V2 are immutable and already applied. This migration is additive: it
-- adds one nullable column, indexes for the workers' access patterns and one
-- table for reconciliation attempts. No existing column, constraint or row is
-- modified or removed.
-- ---------------------------------------------------------------------------

-- ---------------------------------------------------------------------------
-- 1) Extend the lifecycle CHECK constraint with RETRY_SCHEDULED.
--
-- V1 constrained status to the original six values. V1 is immutable, so the
-- constraint is replaced here with the same name and one additional value.
-- The replacement is deliberate and verified by the migration test: without it
-- PostgreSQL refuses the first scheduled retry.
-- ---------------------------------------------------------------------------
ALTER TABLE payment_operations
    DROP CONSTRAINT IF EXISTS chk_payment_operation_status;

ALTER TABLE payment_operations
    ADD CONSTRAINT chk_payment_operation_status
        CHECK (status IN (
            'PENDING',
            'PROCESSING',
            'RETRY_SCHEDULED',
            'SUCCEEDED',
            'FAILED',
            'UNKNOWN',
            'REQUIRES_RECONCILIATION'
        ));

-- ---------------------------------------------------------------------------
-- 2) The simulation scenario that produced the operation, if any.
--
-- Persisted so that a retry worker replaying an operation reproduces the same
-- fault. Without it, a retry would silently become a real success and the
-- failure path would be untestable across restarts.
-- ---------------------------------------------------------------------------
ALTER TABLE payment_operations ADD COLUMN simulation_scenario VARCHAR(40);

ALTER TABLE payment_operations
    ADD CONSTRAINT chk_simulation_scenario_format
        CHECK (simulation_scenario IS NULL OR simulation_scenario ~ '^[A-Z0-9_]{1,40}$');

-- ---------------------------------------------------------------------------
-- 3) Worker indexes.
--
-- Both are partial: the retry worker only ever looks at RETRY_SCHEDULED rows,
-- and lease recovery only at PROCESSING rows. A partial index stays small no
-- matter how much terminal history accumulates.
-- ---------------------------------------------------------------------------
CREATE INDEX idx_ops_due_retry
    ON payment_operations (next_attempt_at)
    WHERE status = 'RETRY_SCHEDULED';

CREATE INDEX idx_ops_stale_processing
    ON payment_operations (last_attempt_at)
    WHERE status = 'PROCESSING';

-- ---------------------------------------------------------------------------
-- 4) Reconciliation history.
--
-- One row per provider lookup. "Still unknown" is stored, not inferred: an
-- operator needs to see that the provider was asked and could not answer,
-- rather than a silent gap between attempts.
-- ---------------------------------------------------------------------------
CREATE TABLE payment_operation_reconciliations (
    id UUID PRIMARY KEY,
    operation_id UUID NOT NULL
        REFERENCES payment_operations (id) ON DELETE CASCADE,
    reconciliation_number INTEGER NOT NULL,
    outcome VARCHAR(30) NOT NULL,
    source VARCHAR(20) NOT NULL,
    provider_reference VARCHAR(255),
    detail TEXT,
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ,

    CONSTRAINT uq_reconciliation_number UNIQUE (operation_id, reconciliation_number),
    CONSTRAINT chk_reconciliation_number_positive CHECK (reconciliation_number > 0)
);

CREATE INDEX idx_reconciliations_operation
    ON payment_operation_reconciliations (operation_id, reconciliation_number DESC);

CREATE INDEX idx_reconciliations_finished
    ON payment_operation_reconciliations (operation_id, finished_at);
