# Reliability model

The engine answers one question before every second provider call:

> **Could the first call have moved money?**

If the answer is anything other than a provable *no*, the attempt is not retried.

## Failure taxonomy

| Category | Meaning | Retryable |
|---|---|---|
| `DETERMINISTIC_DECLINE` | Provider refused definitively | No |
| `VALIDATION_REJECTED` | Provider rejected the payload | No |
| `AUTH_OR_CONFIG` | Credentials or configuration are wrong | No |
| `RATE_LIMITED` | Back-pressure; nothing applied | Yes |
| `TRANSIENT_PRE_SEND` | Transport failed before the request reached the provider | Yes |
| `AMBIGUOUS` | Outcome cannot be determined | **No** |
| `CONFIRMED_NOT_SETTLED` | Reconciliation proved nothing settled | No |

The classification lives in `FailureCategory.isRetryable()`. A new category
defaults to nobody's risk: adding one without stating its retryability does not
compile into a retry.

## Backoff

```
delay(n) = min(initialDelay × 2^(n−1), maxDelay) × jitter
jitter    ∈ [1 − j, 1 + j]        (j = 0.2 by default)
```

- `n` is the attempt that just failed (1-based).
- Jitter is symmetric. Without it, every client that failed at the same instant
  retries at the same instant.
- Both `max-attempts` and `deadline` are hard stops. Whichever is reached first
  ends the sequence.
- `initialDelay = 25s` is a valid configuration; tests use milliseconds.

The arithmetic is unit-tested (`RetryPolicyTest`) at neutral, low and high jitter
samples, including the cap.

## Durable schedule

On a retryable failure the operation becomes `RETRY_SCHEDULED` and
`next_attempt_at` is written in the same transaction that completes the attempt.
Nothing about the schedule is in memory:

- A restart resumes it.
- A second application instance sees the same rows.
- An operator can inspect it (`GET /payment-operations/{id}`).

`RETRY_SCHEDULED` is intentionally distinct from `PENDING` (never attempted) and
`PROCESSING` (a call may be in flight), so "waiting" is never confused with
"stuck".

## Worker claiming

```sql
SELECT id FROM payment_operations
WHERE status = 'RETRY_SCHEDULED' AND next_attempt_at <= :now
ORDER BY next_attempt_at
LIMIT :batch
FOR UPDATE SKIP LOCKED
```

- `SKIP LOCKED` means two workers never wait on each other's rows; they take
  disjoint batches. Under load this degrades to smaller batches, not to stalls.
- The selection transaction is short; the provider call never runs inside it.
- Duplicate dispatch is prevented by the status guard and `@Version` optimistic
  locking in the execution transaction, plus the provider idempotency key as the
  last line of defence.

## Attempt history

A row is inserted **before** the provider call and completed **after** it:

| Phase | `outcome` | `finished_at` |
|---|---|---|
| Dispatched | `NULL` | `NULL` |
| Completed | `APPROVED` / `DECLINED` / `TRANSIENT_FAILURE` / `UNCERTAIN` | set |

An unfinished attempt is evidence, not corruption: it says "this call started and
we never heard the end of it". Recovery converts it to an uncertain outcome
rather than deleting it.

## Lease recovery

A `PROCESSING` operation untouched for `mppguard.recovery.stale-processing-timeout`
(default 5 minutes) is treated as abandoned:

1. Unfinished attempts are completed as `UNCERTAIN` / `AMBIGUOUS`.
2. The operation moves `PROCESSING → UNKNOWN`.
3. An `ATTEMPT_LEASE_EXPIRED` event is appended.

Recovery never re-dispatches. A process crash after the provider accepted a
payment leaves no proof of success; re-sending would risk a second charge. The
only safe destination is `UNKNOWN`, which reconciliation owns.

## Metrics

| Metric | Type | Labels |
|---|---|---|
| `mppguard.operations.created` | counter | `protocol` |
| `mppguard.operations.outcome` | counter | `status`, `failure_category` |
| `mppguard.provider.attempts` | counter | `protocol`, `status` |
| `mppguard.provider.attempt.duration` | timer | `protocol`, `status` |
| `mppguard.retries.scheduled` | counter | `category` |
| `mppguard.retries.exhausted` | counter | `category`, `reason` |
| `mppguard.reconciliation.attempts` | counter | `outcome` |
| `mppguard.idempotency.requests` | counter | `result` (`miss`, `replay`, `conflict`, `in_progress`) |
| `mppguard.worker.failures` | counter | `worker` |

No operation id, idempotency key or reference is ever a label: unbounded tag
values destroy a metrics backend.

Counters are created on first event, so a freshly started process exports only
the families it has exercised. Treat a missing series as zero rather than as a
failure to instrument.

## Limitations

- **No circuit breaker.** A persistently failing provider is retried up to the
  policy bound only; there is no global back-pressure state across operations.
- **No retry of reconciliation lookups by time-of-day policy.** The interval and
  attempt budget are uniform.
- **Clock-based bounds.** Deadline and lease checks use host clocks.
- **Retry delay ignores provider `Retry-After`.** `RateLimited` is classified
  correctly, but the configured backoff decides the wait; a provider-requested
  delay is not yet honoured.
- **Synchronous first attempt.** A slow provider holds the HTTP request for the
  first attempt; only retries are asynchronous.
