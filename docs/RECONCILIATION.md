# Reconciliation

Reconciliation answers a single question for an ambiguous operation:

> **What did the provider actually do with this payment reference?**

It never moves money, never re-dispatches a payment, and never guesses.

## When an operation is eligible

Only `UNKNOWN` and `REQUIRES_RECONCILIATION` operations can be reconciled.
Anything else is rejected with HTTP `409 RECONCILIATION_NOT_ALLOWED`, because
`SUCCEEDED`/`FAILED` are terminal and re-opening them would violate the
lifecycle.

A protocol must declare `capabilities().reconciliationLookup() == true`. If it
does not, the request fails with `409 RECONCILIATION_UNSUPPORTED` instead of
returning a fabricated answer. The adapter port's default implementation returns
`StillUnknown` for exactly this reason.

## Triggers

| Trigger | Source | Timing |
|---|---|---|
| Automated worker | `AUTOMATED` | Polls every 15s; each operation at most once per `interval` (default 1m) |
| Operator endpoint | `MANUAL` | `POST /api/v1/payment-operations/{id}/reconcile`, immediately |

Both paths run the same code and persist the same history. The only difference is
the `source` column and the actor recorded on the event.

## Outcomes

| Provider answer | Operation becomes | Category | Notes |
|---|---|---|---|
| `ConfirmedSuccess(reference)` | `SUCCEEDED` | cleared | Provider reference stored |
| `ConfirmedFailure(reason)` | `FAILED` | `CONFIRMED_NOT_SETTLED` | Not retryable; a human decides whether to submit a new payment |
| `StillUnknown(reason)` | `UNKNOWN` | unchanged | After the budget: `REQUIRES_RECONCILIATION` |

A lookup that throws is converted to `StillUnknown`. A network error during the
lookup tells us nothing, so staying unknown is correct.

## Budget and escalation

`mppguard.reconciliation.max-attempts` (default 3) bounds automated lookups per
operation. When the last permitted lookup still returns unknown:

```
UNKNOWN → REQUIRES_RECONCILIATION   (event: RECONCILIATION_BUDGET_EXHAUSTED)
```

The operation stays protected by its idempotency key and leaves the automated
queue. An operator can keep reconciling manually; manual attempts do not reset the
automated budget, so a provider outage cannot cause an infinite request loop.

## Persisted history

Every lookup inserts a row **before** the provider call and completes it after:

| Column | Meaning |
|---|---|
| `reconciliation_number` | 1-based sequence, unique per operation |
| `outcome` | Defaults to `STILL_UNKNOWN` until the lookup returns |
| `source` | `AUTOMATED` or `MANUAL` |
| `provider_reference` | Present only for a confirmed success |
| `detail` | Provider reason or lookup failure, safe for operators |
| `started_at`, `finished_at` | Timing, including interrupted lookups |

`GET /payment-operations/{id}/reconciliations` returns the history. An empty list
means "never reconciled", which is different from "reconciled and still unknown".

## Event trail

| Reason code | Meaning |
|---|---|
| `RECONCILIATION_CONFIRMED_SUCCESS` | Provider confirmed settlement |
| `RECONCILIATION_CONFIRMED_FAILURE` | Provider confirmed nothing settled |
| `RECONCILIATION_STILL_UNKNOWN` | Lookup learned nothing; operation unchanged |
| `RECONCILIATION_BUDGET_EXHAUSTED` | Escalated for human intervention |

`RECONCILIATION_STILL_UNKNOWN` records a `UNKNOWN → UNKNOWN` event. No lifecycle
transition occurs; the event documents the lookup.

## Concurrency

Automated lookups claim candidates with `FOR UPDATE SKIP LOCKED`, so two workers
do not look up the same operation simultaneously. Manual lookups are not locked
against each other; the unique `(operation_id, reconciliation_number)` constraint
turns a rare race into a failed lookup rather than corrupt history. A production
system with human operators should serialise manual actions per operation.

## Operator workflow

1. Open the operation in the dashboard (status `UNKNOWN` or
   `REQUIRES_RECONCILIATION`).
2. Inspect attempts, events and prior reconciliations.
3. Choose **Reconcile now** (or `POST …/reconcile`).
4. Read the result:
   - `SUCCEEDED` / `FAILED`: resolved.
   - still `UNKNOWN`/`REQUIRES_RECONCILIATION`: the provider cannot answer yet.
     Escalate to the provider with the operation reference and provider
     idempotency key. Do **not** create a new payment before establishing that
     the original did not settle.

## Limitations

- **Provider-dependent.** The simulated provider's answer is configured
  (`mppguard.simulation.reconciliation-verdict`); real adapters must implement an
  authoritative lookup.
- **No automatic settlement import.** There is no batch file or webhook
  reconciliation, only synchronous lookups.
- **Manual reconciliation is not idempotent across concurrent operators.** See
  concurrency above.
- **Escalation is not a notification.** `REQUIRES_RECONCILIATION` is a visible
  state and metric; no email/Slack integration exists.
