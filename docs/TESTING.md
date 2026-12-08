# Testing

```bash
./mvnw -B test      # unit + integration
./mvnw -B verify    # full build; failIfNoTests=true
```

A green build with zero executed tests is **not** a passing build: the Surefire
configuration sets `failIfNoTests` and `failIfNoSpecifiedTests`.

## Why Testcontainers, not H2

The behaviour under test is PostgreSQL behaviour:

- unique-constraint arbitration between concurrent claims
- a transaction left aborted by a constraint violation (`25P02`)
- `FOR UPDATE SKIP LOCKED` claiming
- optimistic locking (`@Version`)
- `CHECK` constraints on status, amount, currency and scenario
- `percentile_cont` in dashboard latency queries

An in-memory substitute would let broken code pass. `AbstractIntegrationTest`
starts one shared `postgres:17` container per JVM and truncates the tables before
each test. It never points at the developer's `mpp-guard-postgres` container or
its volume.

## Test profile

`src/test/resources/application-test.yml` disables the scheduled workers and
shortens retry delays to milliseconds. Tests drive sweeps explicitly with a
future instant, so the real backoff arithmetic runs without sleeping. Worker
behaviour is covered by calling `RetryDispatchService.dispatchDue(...)`,
`StaleOperationRecoveryService.recoverAbandoned(...)` and
`ReconciliationService.reconcileDue(...)` directly.

## Counts

Verified by `./mvnw -B verify`:

| Suite | Tests |
|---|---:|
| `OperationStatusTest` | 12 |
| `IdempotencyKeyTest` | 8 |
| `RequestFingerprintTest` | 6 |
| `RetryPolicyTest` | 7 |
| `ProviderOutcomeMapperTest` | 5 |
| `PaymentOperationApiIntegrationTest` | 14 |
| `IdempotencyConcurrencyIntegrationTest` | 2 |
| `UncertainOutcomeIntegrationTest` | 3 |
| `IdempotencyRetentionIntegrationTest` | 4 |
| `RetryAndRecoveryIntegrationTest` | 7 |
| `ReconciliationIntegrationTest` | 5 |
| `FailureSimulationIntegrationTest` | 10 |
| `DashboardApiIntegrationTest` | 5 |
| **Total** | **88** |

Counts are exact for the committed suite; CI runs the same command.

## Invariants covered

| Invariant | Where |
|---|---|
| A. Same key + same payload never creates two operations | `PaymentOperationApiIntegrationTest`, `IdempotencyConcurrencyIntegrationTest` |
| B. Same key + different payload is rejected | `PaymentOperationApiIntegrationTest` |
| C. Different scopes may use the same key | `PaymentOperationApiIntegrationTest` |
| D. Ambiguous outcomes never trigger automatic retries | `UncertainOutcomeIntegrationTest`, `FailureSimulationIntegrationTest`, `RetryAndRecoveryIntegrationTest` |
| E. Worker races never dispatch an attempt twice | `RetryAndRecoveryIntegrationTest.concurrentWorkersDoNotDuplicateAttempts` |
| F. Attempt and event history stays consistent | `UncertainOutcomeIntegrationTest`, `RetryAndRecoveryIntegrationTest`, `ReconciliationIntegrationTest` |
| G. Terminal states are never silently overwritten | `OperationStatusTest`, `ReconciliationIntegrationTest.terminalOperationCannotBeReconciled` |
| H. Retention never deletes protection for non-terminal work | `IdempotencyRetentionIntegrationTest` |
| Retry budget and deadline are hard stops | `RetryPolicyTest`, `RetryAndRecoveryIntegrationTest.retriesAreBounded` |
| A successful retry clears prior failure state | `RetryAndRecoveryIntegrationTest.retryCanSucceed` |
| Lost leases become UNKNOWN, never re-dispatched | `RetryAndRecoveryIntegrationTest.abandonedLeaseBecomesUnknown` |
| Reconciliation escalation after the lookup budget | `ReconciliationIntegrationTest.stillUnknownEscalatesAfterBudget` |
| Dashboard figures come from persisted data | `DashboardApiIntegrationTest` |
| The static dashboard is served | `DashboardApiIntegrationTest.dashboardIsServed` |

## Unit tests

`domain` is Spring- and JPA-free, so the state machine, key validation,
fingerprint canonicalisation and retry arithmetic are tested in milliseconds:

- `OperationStatusTest` — transition graph, terminality, no dead ends, new
  `RETRY_SCHEDULED` state, retry safety per category.
- `RetryPolicyTest` — exponential growth, cap, jitter band, attempt and deadline
  stops, disabled policy.
- `IdempotencyKeyTest`, `RequestFingerprintTest` — canonical identity.
- `ProviderOutcomeMapperTest` — only approval reaches `SUCCEEDED`; uncertainty
  always becomes `UNKNOWN`.

## Concurrency tests

`IdempotencyConcurrencyIntegrationTest` fires simultaneous creates with identical
and differing payloads. `RetryAndRecoveryIntegrationTest` runs eight concurrent
sweeps and asserts the `(operation_id, attempt_number)` pairs are unique, the
attempt sequence is exactly `1..3`, and the operation is terminal.

## Not covered

- No load or soak test runs in CI; the benchmark driver is separate.
- No browser end-to-end test. The dashboard is verified through its APIs and by
  serving the static page; screenshots are captured from a running instance.
- No mutation testing.
- Real protocol adapters do not exist, so there is no provider contract test.
- Multi-instance behaviour is reasoned about through database locking, not tested
  across two application processes.
