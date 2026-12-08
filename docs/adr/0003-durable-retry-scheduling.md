# ADR 0003 — Durable retry scheduling in PostgreSQL

**Status:** Accepted · **Date:** 2026-12-08 · **Phase:** 4

## Context

Retries must survive restarts and must not double-charge when several application
instances run. Options:

1. An in-memory scheduler (`ScheduledExecutorService`, timer wheel).
2. A message broker with delayed delivery.
3. Database rows as the queue, claimed with row locks.

## Decision

**Option 3.** A retry is a row state:

- `status = RETRY_SCHEDULED`
- `next_attempt_at` written in the same transaction that records the failure
- a partial index on `(next_attempt_at) WHERE status = 'RETRY_SCHEDULED'`
- workers select due rows with `FOR UPDATE SKIP LOCKED`

The state is distinct from `PENDING` (never attempted) and `PROCESSING` (a call
may be in flight), so "waiting" is never confused with "stuck".

## Why not the alternatives

- **In-memory scheduler** — loses every pending retry on restart and duplicates
  work across instances. The project brief explicitly requires durable
  scheduling.
- **Message broker** — adds an operational dependency and a second consistency
  domain for a queue that PostgreSQL already provides atomically with the state
  change. Delivery would also have to be idempotent anyway.

## Consequences

- Claiming is serialised by the database; concurrent workers take disjoint
  batches and degrade gracefully to smaller batches under contention.
- Locks are held only for the selection transaction; provider calls never run
  inside it.
- The status guard and `@Version` optimistic locking are the final defence
  against duplicate dispatch, because `SKIP LOCKED` locks are released at commit.
- An operation that crashes a worker stays scheduled; one broken row cannot
  starve the batch.

## Revisit when

Throughput outgrows a single database's polling capacity, or retries must be
scheduled across regions with different databases.
