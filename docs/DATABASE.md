# Database

PostgreSQL 17 is the only durable store. Every reliability guarantee MPP Guard
makes is enforced here first — in constraints, transactions and indexes — and
only then reflected in application code.

## Running PostgreSQL

```bash
docker compose up -d
docker compose ps
```

The container is `mpp-guard-postgres`, the volume is `mpp-guard_postgres_data`.
**The volume is never deleted or reset by this project.** Flyway migrations are
the only supported way to change the schema.

## Migration history

| Version | Description | Notes |
|---|---|---|
| `V1` | `initial_schema` | Immutable. Applied. Tables: `payment_operations`, `idempotency_records`. |
| `V2` | `idempotency_scope_and_operation_history` | Additive. Scopes idempotency keys, tightens payment invariants, adds attempt and transition history. |

`V1__initial_schema.sql` is never edited. Its checksum is recorded in
`flyway_schema_history`; modifying it would make every existing database fail
`flyway validate`, so all change happens in later migrations.

## V2 in detail

### 1. Idempotency keys are scoped

V1 declared `UNIQUE (idempotency_key)` globally. That means two unrelated
callers that happen to use the same key — `retry-1` is an entirely reasonable
choice — collide, and the second caller receives a false
"key reused with a different payload" error for a request it never sent.

V2 adds `scope` and replaces the constraint:

```sql
DROP CONSTRAINT <the existing UNIQUE (idempotency_key)>;   -- discovered dynamically
ALTER TABLE idempotency_records ADD COLUMN scope VARCHAR(100) NOT NULL DEFAULT 'default';
ALTER TABLE idempotency_records ADD CONSTRAINT uq_idempotency_scope_key
    UNIQUE (scope, idempotency_key);
```

The constraint is dropped via a `DO` block that queries `pg_constraint` for a
unique constraint whose key is **exactly** `(idempotency_key)`. The name was
verified against PostgreSQL as `idempotency_records_idempotency_key_key`, but
looking it up means the migration stays correct if the name differs elsewhere
(for example after a restore or a differently-initialised environment).

The default `'default'` scope preserves V1 semantics for single-caller use.

### 2. Payment invariants are real

`amount` and `currency` were nullable with no positivity check, so an operation
with no amount could be persisted. V2 makes them `NOT NULL` and adds
`amount > 0`, `currency ~ '^[A-Z]{3}$'` and a non-blank `protocol` check.

Both tables were verified empty before V2 was written, so no backfill is needed.
If V2 is ever applied to a populated database, a data migration must run first.

### 3. Attempt and transition history

| Table | Purpose |
|---|---|
| `payment_operation_attempts` | One row per provider call. `outcome` is nullable because the row is inserted when the call starts and completed when it returns — a crashed attempt stays visible instead of disappearing. |
| `payment_operation_events` | Immutable log of `from_status → to_status`, with `actor` (`CLIENT`, `ENGINE`, `RECONCILER`, `OPERATOR`) and a reason code. |

An operation is not a row that changes status. It is a sequence of attempts plus
a decision about each one; these two tables are where that sequence lives.

### 4. Optimistic locking

`payment_operations.version` backs JPA `@Version`. Two concurrent transitions on
the same operation can no longer silently overwrite each other.

## Rollback implications

Flyway Community Edition has no automatic undo. Rollback is manual and is **not**
recommended as a routine operation:

```sql
-- 1. Drop history (DATA LOSS: attempt and transition history is destroyed)
DROP TABLE payment_operation_events;
DROP TABLE payment_operation_attempts;

-- 2. Remove engine state
ALTER TABLE payment_operations
    DROP CONSTRAINT chk_payment_retry_count_non_negative,
    DROP COLUMN version,
    DROP COLUMN provider_idempotency_key,
    DROP COLUMN last_attempt_at,
    DROP COLUMN next_attempt_at,
    DROP COLUMN retry_count,
    DROP COLUMN failure_category;

-- 3. Revert payment invariants
ALTER TABLE payment_operations
    DROP CONSTRAINT chk_payment_protocol_not_blank,
    DROP CONSTRAINT chk_payment_currency_format,
    DROP CONSTRAINT chk_payment_amount_positive;
ALTER TABLE payment_operations ALTER COLUMN currency DROP NOT NULL;
ALTER TABLE payment_operations ALTER COLUMN amount DROP NOT NULL;

-- 4. Revert idempotency scoping
--    This FAILS if two scopes now legitimately share a key — which is exactly
--    what V2 permits. Resolve duplicates before restoring the global constraint.
ALTER TABLE idempotency_records DROP CONSTRAINT uq_idempotency_scope_key;
ALTER TABLE idempotency_records DROP CONSTRAINT chk_idempotency_scope_not_blank;
ALTER TABLE idempotency_records DROP COLUMN scope;
ALTER TABLE idempotency_records ADD CONSTRAINT idempotency_records_idempotency_key_key
    UNIQUE (idempotency_key);
```

After a manual rollback, `flyway_schema_history` must also have its V2 row
removed, otherwise Flyway reports a failed migration on next start.

**Why forward-only matters here:** step 4 can fail on real data. Scoping is a
correctness fix, and reverting it reintroduces the collision bug. Prefer a new
forward migration over a rollback.

## Verifying the schema

```bash
docker exec mpp-guard-postgres psql -U mppguard -d mppguard -c '\d payment_operations'
docker exec mpp-guard-postgres psql -U mppguard -d mppguard \
  -c 'SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;'
```
