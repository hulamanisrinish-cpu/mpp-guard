# Architecture

MPP Guard is a modular monolith. One Spring Boot process serves the API, the
static dashboard, the provider adapters, and the scheduled workers; PostgreSQL is
the only durable store.

## Layers

```
api ─────────► application ─────────► persistence ─────────► domain
 │                  │                        │                   ▲
 │                  └──────────────► port ◄──┘                   │
 │                                       │                      │
 └──► dashboard (SQL only)               └──► adapter ───────────┘
```

| Layer | Rules |
|---|---|
| `domain` | No Spring, no JPA, no clock. Lifecycle graph, failure taxonomy, retry policy, key and fingerprint validation. Unit-tested without a database. |
| `application` | Use cases and explicit transaction boundaries. Orchestrates repositories, adapters, metrics. |
| `persistence` | JPA entities, Spring Data repositories and the native locking queries. |
| `port` | Provider contracts. The engine never sees protocol details. |
| `adapter` | Simulated provider and the disabled MPP stub. |
| `api` | HTTP mapping, DTOs, error envelope, OpenAPI. No business rules. |
| `dashboard` | Read-only SQL aggregation. No lifecycle decisions. |
| `jobs` | Scheduling only; each tick delegates and isolates failures. |

`domain` depends on nothing. That is deliberate: the rules where a bug costs
money are the ones testable in milliseconds without infrastructure. See
[ADR 0002](adr/0002-domain-vs-persistence.md).

## Create path: three explicit phases

```
POST /payment-operations
        │
        ▼
┌──────────────────────────────────────────────┐
│ tx1  claim                                    │
│  insert PENDING operation                     │
│  insert idempotency record (UNIQUE scope,key) │
│  insert OPERATION_CREATED event               │
└──────────────────────────────────────────────┘
        │ unique violation? ──► tx aborted ──► tx-new: read winner
        │                                      ├─ same payload, terminal → 200 replay
        │                                      ├─ same payload, running  → 409
        │                                      └─ different payload      → 422
        ▼
┌──────────────────────────────────────────────┐
│ outside any transaction                       │
│  provider call (attempt)                      │
└──────────────────────────────────────────────┘
        ▼
┌──────────────────────────────────────────────┐
│ tx2  dispatch                                 │
│  PENDING → PROCESSING, insert attempt row     │
└──────────────────────────────────────────────┘
        ▼
┌──────────────────────────────────────────────┐
│ tx3  resolve                                  │
│  complete attempt, transition, append event   │
└──────────────────────────────────────────────┘
```

Why this shape:

- **The database decides duplicates.** A read-then-insert check cannot hold under
  concurrency; a unique constraint can.
- **The losing transaction is discarded.** PostgreSQL marks it aborted, so any
  read inside it fails with `25P02`. The recovery read runs in a genuinely new
  transaction, which is why `TransactionTemplate` is used explicitly rather than
  hiding the boundary behind `@Transactional`.
- **No transaction spans a network call.** Holding a connection for the
  provider's latency turns a slow provider into database contention. The cost is
  that a crash between dispatch and resolve leaves an attempt with no outcome —
  which is exactly the evidence an operator needs.

## Execution model

`OperationExecutionService.execute(id)`:

1. **tx1** — load the operation; proceed only if `PENDING` or
   `RETRY_SCHEDULED`; transition to `PROCESSING`; insert the attempt row with a
   null outcome; append `ATTEMPT_DISPATCHED` / `RETRY_DISPATCHED`.
2. **No transaction** — call the adapter. Any thrown `RuntimeException` is
   converted to `ProviderResult.Uncertain`, because a crash during the call tells
   us nothing about whether money moved.
3. **tx2** — complete the attempt, decide the next state, append the transition
   event.

The provider idempotency key is the operation id, stable for the operation's
whole life. A provider that deduplicates on it cannot apply the same payment
twice even if an attempt is replayed.

## Retry scheduling and worker claiming

`RETRY_SCHEDULED` + `next_attempt_at` is the durable queue. There is no in-memory
timer to lose on restart.

```
RetryDispatchService.dispatchDue(now)
  tx-select:
    SELECT id FROM payment_operations
    WHERE status='RETRY_SCHEDULED' AND next_attempt_at <= now
    ORDER BY next_attempt_at LIMIT n
    FOR UPDATE SKIP LOCKED
  for each id: OperationExecutionService.execute(id)   ← separate transactions
```

- `SKIP LOCKED` gives concurrent workers disjoint batches instead of making them
  block on the same row.
- The lock is released at the end of the selection transaction, so the true
  guarantee against duplicate dispatch is the status check plus `@Version`
  optimistic locking in the execution transaction.
- One failing operation never starves the batch; it stays scheduled for the next
  sweep.

## Crash recovery

A `PROCESSING` row with an old `last_attempt_at` means the worker that dispatched
it is gone. Recovery:

1. Finds stale rows with `FOR UPDATE SKIP LOCKED`.
2. Completes every unfinished attempt as `UNCERTAIN` / `AMBIGUOUS`.
3. Transitions `PROCESSING → UNKNOWN` with `ATTEMPT_LEASE_EXPIRED`.

It deliberately does **not** re-dispatch. The provider may have applied the
payment; re-sending would be the double-charge bug. `UNKNOWN` hands the decision
to reconciliation.

## Reconciliation

`ReconciliationService` asks the adapter what happened. The lookup runs outside
the transaction, like a payment call. The three outcomes are exhaustive and
honest:

- confirmed success → `SUCCEEDED`
- confirmed failure → `FAILED` (`CONFIRMED_NOT_SETTLED`)
- still unknown → stay `UNKNOWN`; after `max-attempts` automated lookups,
  escalate to `REQUIRES_RECONCILIATION`

Each lookup is a persisted row with source (`AUTOMATED`/`MANUAL`), so an operator
can see that the provider was asked and could not answer.

## Concurrency summary

| Concern | Mechanism |
|---|---|
| Duplicate create | `UNIQUE (scope, idempotency_key)` |
| Concurrent transitions | JPA `@Version` optimistic locking |
| Worker batch claiming | `FOR UPDATE SKIP LOCKED`, partial indexes |
| Duplicate dispatch | Status guard + optimistic locking; stable provider idempotency key |
| Aborted transaction reuse | Claim recovery in a new transaction |
| Retention vs. ambiguity | Deletion only for terminal operations |

## Deployment shape

One stateless application instance (or several) plus PostgreSQL. Workers run in
the same process and are safe to run in every instance because claiming is
database-serialised. No message broker, cache or scheduler service is required.
Scheduled work is visible in `/api/v1/dashboard/health` with last-run timestamps.
