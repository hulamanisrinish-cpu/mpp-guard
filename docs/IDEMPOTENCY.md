# Idempotency

Idempotency is the property that makes retrying a payment safe. It is enforced
by PostgreSQL, not by application memory: a process restart cannot lose a
duplicate-request guarantee.

## The contract

| Request | Response |
|---|---|
| Key absent | `400 MISSING_IDEMPOTENCY_KEY` |
| Key malformed (not 1–255 printable characters) | `400 INVALID_IDEMPOTENCY_KEY` |
| Key unseen | `201 Created` |
| Same key, same fingerprint, operation terminal | `200 OK` + `Idempotency-Replayed: true` |
| Same key, same fingerprint, operation still running | `409 IDEMPOTENCY_REQUEST_IN_PROGRESS` + `Retry-After: 1` |
| Same key, **different** fingerprint | `422 IDEMPOTENCY_KEY_REUSED` |

The fingerprint is SHA-256 over a canonical projection of the semantically
meaningful request (currently `amount`, `currency`, `protocol`), prefixed with a
version marker. Key order and formatting cannot change the hash. **Changing the
set of fingerprinted fields is a breaking change** and requires an ADR, because
keys issued under the old projection would stop matching.

## How uniqueness is guaranteed

The database is the arbiter, never a read-then-insert check:

1. One transaction inserts the `PENDING` operation **and** the idempotency
   record with `UNIQUE (scope, idempotency_key)`.
2. If two requests race, PostgreSQL rejects the loser with a unique violation.
3. The loser's transaction is aborted, so the recovery read runs in a **new
   transaction**. Reusing the aborted one fails with
   `25P02 current transaction is aborted`.
4. The recovery read compares fingerprints and produces replay, conflict, or
   in-progress.

Application-level `exists()` checks are unnecessary and unsafe: they widen the
race window and cannot hold under concurrency.

## Retention

Protection lasts `mppguard.idempotency.retention` (default `24h`, configurable
via `MPPGUARD_IDEMPOTENCY_RETENTION`). After `expires_at` passes, the retention
job may delete the record.

**A record is only ever deleted when its operation is in a terminal state**
(`SUCCEEDED` or `FAILED`). This is not an optimisation — it is a safety rule:

> If protection expired for an `UNKNOWN` or `REQUIRES_RECONCILIATION`
> operation, a client retrying after the retained window would create a second
> payment operation for a payment that may already have settled. The window
> would expire exactly when reconciliation is most needed.

Once the operation reaches a terminal state, the record becomes eligible on the
next purge run.

### Documented limitations

- **Retention is not a TTL cache.** Deleting a terminal record means a late
  retry is treated as a new request. Choose the window to exceed client retry
  behaviour.
- **The purge window is bounded per run** (`purge-batch-size`, 500). On a large
  backlog, expiry lags by whole runs rather than stalling.
- **Clocks are host clocks.** Expiry compares timestamps written by the
  application; a badly skewed host shifts the effective window.
- **Scoping is only as strong as the scope identifier.** It is supplied by the
  caller (`X-Client-Id`, default `default`). An authentication layer that
  derives scope from an authenticated principal is required before this can be
  trusted across untrusted callers; that layer is not part of the current scope.
- **No response caching.** A replay reconstructs the response from the stored
  operation, so it always reflects current state rather than a stale snapshot.
  The trade-off is that a replayed body can differ from the original if the
  operation advanced in between — which is the more truthful behaviour.
