# ADR 0004 — Uncertainty is a state, and reconciliation is the only exit

**Status:** Accepted · **Date:** 2026-12-08 · **Phase:** 4

## Context

A provider call can fail in a way that proves nothing: read timeout, connection
reset mid-response, unparseable 5xx, process death after sending. The payment may
or may not exist.

The tempting simplifications are:

1. Treat a timeout as failure and retry.
2. Treat a timeout as failure and tell the client.
3. Add a boolean `maybeFailed` and hope callers check it.

Options 1 and 2 can double-charge or lie to the customer. Option 3 is a boolean
that will eventually be misread.

## Decision

**Uncertainty is a first-class lifecycle state, `UNKNOWN`, with its own
category (`AMBIGUOUS`), and it is never retried automatically.**

- `ProviderResult` is sealed: `Approved`, `Declined`, `RateLimited`, `Transient`,
  `Uncertain`. There is no boolean to misread; every consumer must handle
  `Uncertain`.
- `ProviderOutcomeMapper` can produce `UNKNOWN` only from `Uncertain`, and can
  produce `SUCCEEDED` only from `Approved`.
- `FailureCategory.AMBIGUOUS.isRetryable()` is `false`, so the retry policy
  refuses it even if a caller asks.
- The only way out is `ReconciliationService`, which asks the provider and
  applies one of three honest answers: confirmed success, confirmed failure, or
  still unknown.
- A lookup budget turns persistent ignorance into `REQUIRES_RECONCILIATION`, a
  visible state for a human, instead of an infinite loop.

Crash recovery follows the same rule: an expired `PROCESSING` lease becomes
`UNKNOWN`, never a re-dispatch.

## Consequences

- Ambiguity is visible in the API, dashboard, metrics and database.
- Idempotency protection is never expired for `UNKNOWN`, because a late retry
  would create a second payment for money that may already have moved.
- A provider without lookup support cannot resolve ambiguity; the operation
  escalates rather than being guessed.
- More states and code than a boolean, which is the point.

## Alternatives rejected

- **Boolean `maybeFailed`** — cannot express "reconciliation in progress" or
  "needs a human", and invites unsafe branching.
- **Automatic retry with a provider idempotency key** — safe only if the provider
  is proven to deduplicate; the engine cannot assume that for arbitrary
  protocols, and the brief forbids blind retries.
- **Marking the client request failed and relying on support** — hides the
  problem and can produce a second charge when the customer retries.

## Revisit when

A provider offers a strongly consistent, synchronous settlement API that makes
lookups unnecessary; even then, the lookup would replace reconciliation rather
than remove the `UNKNOWN` state.
