# MPP Guard

**A reliability and resilience testing toolkit for machine payment workflows.**

MPP Guard is an independent, provider-agnostic reference implementation of the
parts of a payment system that are easy to get wrong: idempotency under
concurrency, retries that do not double-charge, timeouts that are not mistaken
for failures, durable recovery after a crash, reconciliation, and the
observability needed to prove all of it.

It runs entirely against a simulated provider. No credentials are required, no
network payment call is made, and no real money can move.

> **Protocol status:** MPP Guard does **not** implement the Machine Payments
> Protocol (MPP) and is **not** MPP-compatible. The `mpp` adapter is a documented
> stub that refuses to start when enabled. See
> [ADR 0006](docs/adr/0006-mpp-adapter-boundary.md).

---

## Contents

- [Why this exists](#why-this-exists)
- [What it does](#what-it-does)
- [Architecture](#architecture)
- [The payment operation lifecycle](#the-payment-operation-lifecycle)
- [Idempotency](#idempotency)
- [Retries and recovery](#retries-and-recovery)
- [Uncertain outcomes and reconciliation](#uncertain-outcomes-and-reconciliation)
- [Failure simulation](#failure-simulation)
- [Dashboard](#dashboard)
- [Database](#database)
- [Quick start](#quick-start)
- [Docker Compose](#docker-compose)
- [API examples](#api-examples)
- [Configuration](#configuration)
- [Testing](#testing)
- [Benchmarks](#benchmarks)
- [Known limitations](#known-limitations)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)

---

## Why this exists

A payment client that times out does not know whether the payment happened. It
has three options, and two of them are wrong:

1. **Retry immediately** — risks charging twice.
2. **Assume failure** — risks telling the customer the payment failed when it
   settled.
3. **Ask the provider** — correct, but only possible if the system preserved
   enough evidence to ask a meaningful question.

Most "payment reliability" demos stop at an idempotency key in a cache. That
works until the process restarts, until two requests race, or until a timeout
arrives after the provider already accepted the request.

MPP Guard models the whole problem: a durable operation, durable attempts, a
durable retry schedule, a state machine that distinguishes *unknown* from
*failed*, and a reconciliation path that resolves ambiguity without ever
re-dispatching a payment.

## What it does

| Capability | Implementation |
|---|---|
| Idempotent creation | PostgreSQL `UNIQUE (scope, idempotency_key)`, claimed in the same transaction as the operation |
| Concurrent duplicate handling | The unique constraint decides races; recovery reads run in a fresh transaction after the loser aborts |
| Durable operations and attempts | `payment_operations` + append-only `payment_operation_attempts` + immutable `payment_operation_events` |
| Bounded retries | Exponential backoff with symmetric jitter, attempt budget and wall-clock deadline |
| Durable retry scheduling | `RETRY_SCHEDULED` + `next_attempt_at`; workers claim with `FOR UPDATE SKIP LOCKED` |
| Ambiguous outcomes | Always `UNKNOWN` + `AMBIGUOUS`; never retried and never marked failed |
| Crash recovery | Expired `PROCESSING` leases become `UNKNOWN`; the dangling attempt is closed as uncertain |
| Reconciliation | Provider lookups with persisted history; confirmed success, confirmed failure, still unknown, then human escalation |
| Failure simulation | Eight configurable scenarios, selected per request and persisted so retries replay the same fault |
| Observability | Micrometer/Prometheus counters and timers with bounded labels; correlation ids in every log line |
| Operations dashboard | Static, dependency-free SPA served by Spring Boot, backed by SQL aggregates |
| Benchmarks | In-repo Java load driver with real latency percentiles and throughput |

## Architecture

```mermaid
flowchart LR
    Client["Payment client"] -->|"POST /api/v1/payment-operations"| API["REST API"]
    Browser["Dashboard (static SPA)"] --> API

    API --> Ops["PaymentOperationService<br/>idempotency + orchestration"]
    Ops --> Exec["OperationExecutionService<br/>two short transactions per attempt"]

    Exec --> Registry["ProviderAdapterRegistry"]
    Registry --> Sim["Simulated provider<br/>failure scenarios"]
    Registry --> Stub["MPP adapter<br/>disabled stub"]

    Retry["Retry worker<br/>SKIP LOCKED"] --> Exec
    Recover["Lease recovery worker"] --> Ops
    Recon["Reconciliation worker"] --> ReconSvc["ReconciliationService"]
    ReconSvc --> Registry

    Ops --> DB[("PostgreSQL 17")]
    Exec --> DB
    Recover --> DB
    ReconSvc --> DB
    DashboardSvc["DashboardQueryService"] --> DB
    API --> DashboardSvc

    Metrics["Micrometer / Prometheus"] -.-> Ops
    Metrics -.-> Exec
    Metrics -.-> ReconSvc
```

The dependency direction is `api → application → persistence → domain`, and
`domain` depends on nothing. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and
[ADR 0002](docs/adr/0002-domain-vs-persistence.md).

### Components

| Package | Responsibility |
|---|---|
| `com.mppguard.domain` | Dependency-free rules: lifecycle graph, failure taxonomy, retry policy, idempotency key and fingerprint |
| `com.mppguard.application` | Use cases and transaction boundaries: creation, execution, retry dispatch, recovery, reconciliation, retention |
| `com.mppguard.persistence` | JPA entities, repositories and the locking queries the workers depend on |
| `com.mppguard.port` | Provider contracts: `PaymentProviderAdapter`, sealed `ProviderResult`, sealed `ProviderReconciliation` |
| `com.mppguard.adapter` | The simulated provider and the deliberately disabled MPP stub |
| `com.mppguard.simulation` | Scenario catalogue and validation |
| `com.mppguard.api` | HTTP layer, DTOs, error envelope, OpenAPI annotations |
| `com.mppguard.dashboard` | SQL aggregation for the console, with no business logic |
| `com.mppguard.jobs` | Scheduled workers; each tick is isolated so one failure cannot cancel the schedule |
| `com.mppguard.observability` | Metrics and request correlation |

## The payment operation lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING: operation created (idempotency claimed)
    PENDING --> PROCESSING: attempt dispatched
    PROCESSING --> SUCCEEDED: provider approved
    PROCESSING --> FAILED: deterministic decline
    PROCESSING --> RETRY_SCHEDULED: retryable failure, budget remains
    RETRY_SCHEDULED --> PROCESSING: worker dispatches
    PROCESSING --> UNKNOWN: ambiguous outcome or lost lease
    UNKNOWN --> SUCCEEDED: reconciliation confirmed success
    UNKNOWN --> FAILED: reconciliation confirmed failure
    UNKNOWN --> REQUIRES_RECONCILIATION: lookup budget exhausted
    REQUIRES_RECONCILIATION --> SUCCEEDED: operator reconciliation
    REQUIRES_RECONCILIATION --> FAILED: operator reconciliation
    SUCCEEDED --> [*]
    FAILED --> [*]
```

Two invariants matter more than the rest:

- `SUCCEEDED` and `FAILED` are terminal and never leave.
- **A timeout is never a failure.** Only a provider approval produces
  `SUCCEEDED`, and only a definitive decline or a confirmed reconciliation
  produces `FAILED`.

`docs/ARCHITECTURE.md` explains the transaction boundaries; the state graph
itself lives in `OperationStatus` and is unit-tested without a database.

## Idempotency

Every create requires an `Idempotency-Key` header. The key is scoped by
`X-Client-Id` (default `default`), so two unrelated callers can both use
`retry-1` without colliding.

| Situation | Response |
|---|---|
| Key unseen | `201 Created` |
| Same key, same payload, terminal operation | `200 OK`, `Idempotency-Replayed: true` |
| Same key, same payload, still running | `409 Conflict`, `Retry-After: 1` |
| Same key, different payload | `422 Unprocessable Entity` |
| Key absent / malformed | `400 Bad Request` |

The winner is decided by `UNIQUE (scope, idempotency_key)`, not by a read-then-
insert check. When a request loses the race, its transaction is already aborted,
so the recovery read runs in a brand-new transaction — reading inside the aborted
one fails with PostgreSQL `25P02`.

Idempotency protection is retained for 24 hours by default and is **never
removed while the operation is non-terminal**, because expiring protection for an
`UNKNOWN` payment would authorise the duplicate the system exists to prevent.
Full semantics and limitations: [docs/IDEMPOTENCY.md](docs/IDEMPOTENCY.md).

## Retries and recovery

Retries are allowed only when the failure provably produced **no payment side
effect**:

| Failure category | Retryable | Why |
|---|---|---|
| `TRANSIENT_PRE_SEND` | Yes | The request never reached the provider |
| `RATE_LIMITED` | Yes | Back-pressure; nothing was applied |
| `DETERMINISTIC_DECLINE` | No | A second identical request cannot succeed |
| `VALIDATION_REJECTED` | No | The payload itself is wrong |
| `AUTH_OR_CONFIG` | No | Needs a human |
| `AMBIGUOUS` | **No** | The money may already have moved — reconcile first |
| `CONFIRMED_NOT_SETTLED` | No | Reconciliation proved nothing settled; a human decides what next |

Backoff is `min(initial × 2^(n−1), max)` with symmetric jitter (`±20%` by
default), bounded by both `max-attempts` and a wall-clock `deadline`. Attempts
stop the instant either bound is reached and the operation becomes `FAILED` with
`RETRY_EXHAUSTED` or `RETRY_DEADLINE_EXCEEDED`.

Scheduling survives restarts because it is a row, not a timer:
`status = RETRY_SCHEDULED` and `next_attempt_at` in PostgreSQL. Workers claim due
rows with `FOR UPDATE SKIP LOCKED`, so concurrent workers take disjoint batches
instead of blocking; optimistic locking on the operation row is the second line
of defence against duplicate dispatch.

**Crash recovery never re-dispatches.** A `PROCESSING` operation untouched for
longer than the lease timeout is closed as `UNKNOWN`; the dangling attempt row is
completed as `UNCERTAIN`. The provider may have applied the payment, so
re-sending would be the textbook double-charge bug. Details:
[docs/RELIABILITY.md](docs/RELIABILITY.md).

## Uncertain outcomes and reconciliation

`UNKNOWN` is a first-class state with its own queue. Reconciliation asks the
provider what happened and can only answer one of three things:

- **Confirmed success** → `SUCCEEDED`
- **Confirmed failure** → `FAILED` with `CONFIRMED_NOT_SETTLED`
- **Still unknown** → stays `UNKNOWN` until the automated budget is spent, then
  escalates to `REQUIRES_RECONCILIATION` for an operator

Every lookup is persisted, including the ones that learned nothing. A manual
endpoint (`POST /api/v1/payment-operations/{id}/reconcile`) lets an operator ask
again without waiting for the scheduler. Reconciliation never moves money and
never re-dispatches a payment. See
[docs/RECONCILIATION.md](docs/RECONCILIATION.md).

## Failure simulation

The simulated provider injects one configurable fault per operation:

| Scenario | Result |
|---|---|
| `SUCCESS` | Approved |
| `DECLINE` | Deterministic decline |
| `TRANSIENT_PRE_SEND` | Retryable transport failure before send |
| `TIMEOUT_BEFORE_EXECUTION` | Retryable connect timeout before send |
| `AMBIGUOUS_OUTCOME` | Read timeout after acceptance → `UNKNOWN` |
| `RATE_LIMITED` | Retryable back-pressure |
| `SLOW_RESPONSE` | Artificial delay, then approval |
| `PROVIDER_ERROR` | Unreadable provider error → `UNKNOWN` |

Select a scenario with `X-Simulation-Scenario` on create, or from the dashboard's
**Failure simulation** tab. The scenario is persisted on the operation so a retry
replays the same fault instead of silently succeeding. The simulated adapter has
no network client and no credentials. See
[docs/FAILURE-SIMULATION.md](docs/FAILURE-SIMULATION.md).

## Dashboard

A static HTML/CSS/JavaScript console is served by Spring Boot at
`http://localhost:8080/`. It uses only the public API and SQL aggregates; the
browser never downloads the operation table to compute a count.

![Overview](assets/screenshots/dashboard-overview.png)

| Operations explorer | Analytics |
|---|---|
| ![Operations](assets/screenshots/dashboard-operations.png) | ![Analytics](assets/screenshots/dashboard-analytics.png) |

| Operation detail | Failure simulation |
|---|---|
| ![Operation detail](assets/screenshots/operation-detail.png) | ![Failure simulation](assets/screenshots/dashboard-simulation.png) |

System health: ![System health](assets/screenshots/dashboard-health.png)

| Screen | What it shows |
|---|---|
| Overview | Totals, success/failure/resolved rates, unknown and reconciliation-required work, retry activity, recent operations |
| Operations | Search, status/protocol/date filters, pagination, status badges |
| Operation detail | Full metadata, failure classification, state-transition timeline, provider attempts, reconciliation history, manual reconcile action |
| Analytics | Status distribution, failure categories, attempts per operation, provider outcomes, 14-day trend, provider latency percentiles |
| Failure simulation | Trigger any scenario, with an explicit "simulation only" notice and a scenario catalogue |
| System health | Application, database, metrics and worker status with last-run timestamps |

More screenshots: [assets/screenshots](assets/screenshots).

## Database

PostgreSQL 17 is the only durable store. Indexes and constraints do the work
that in-memory state cannot survive.

| Table | Purpose |
|---|---|
| `payment_operations` | Current state of each payment operation, optimistic-locked with `version` |
| `idempotency_records` | Durable claim: `UNIQUE (scope, idempotency_key)` |
| `payment_operation_attempts` | One row per provider call, inserted before the call and completed after it |
| `payment_operation_events` | Append-only `from_status → to_status` history with actor and reason |
| `payment_operation_reconciliations` | Every provider lookup, including "still unknown" |

Migrations are forward-only: `V1` (initial schema), `V2` (scoped idempotency,
payment invariants, attempt/event history), `V3` (retry state constraint, worker
indexes, reconciliation history, simulation scenario). V1 and V2 are immutable.
Schema relationships: [assets/architecture/database-relationships.md](assets/architecture/database-relationships.md).

## Quick start

### Prerequisites

- JDK **21**
- Docker (Docker Engine inside WSL is supported)
- No global Maven required — the committed Maven Wrapper is used

### Run it

```bash
git clone https://github.com/hulamanisrinish-cpu/mpp-guard.git
cd mpp-guard

docker compose up -d                 # PostgreSQL 17
./mvnw -B verify                     # build + all tests (Testcontainers)
./mvnw spring-boot:run               # Flyway migrates, app starts on :8080
```

Open:

| URL | Purpose |
|---|---|
| `http://localhost:8080/` | Operations dashboard |
| `http://localhost:8080/swagger-ui.html` | OpenAPI UI |
| `http://localhost:8080/actuator/health` | Health |
| `http://localhost:8080/actuator/prometheus` | Metrics |

### Windows + WSL

Maven and JDK 21 live inside WSL, not necessarily in Git Bash:

```bash
wsl.exe -e bash -lc 'cd ~/projects/mpp-guard && ./mvnw -B verify'
wsl.exe -e bash -lc 'cd ~/projects/mpp-guard && ./mvnw spring-boot:run'
```

## Docker Compose

```bash
# Database only (default local workflow)
docker compose up -d postgres

# Whole stack in containers
docker compose --profile app up --build
```

The `postgres_data` volume is persistent and is never deleted by this project.
Application startup runs Flyway automatically; `spring.jpa.hibernate.ddl-auto` is
`validate`, so an entity/schema mismatch fails fast instead of silently
corrupting data.

## API examples

Create an operation:

```bash
curl -sS -X POST http://localhost:8080/api/v1/payment-operations \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-1042' \
  -H 'X-Client-Id: checkout-service' \
  -d '{"amount": 2500, "currency": "USD", "protocol": "simulated"}'
```

Replay the same request (returns `200` with `Idempotency-Replayed: true`):

```bash
curl -i -X POST http://localhost:8080/api/v1/payment-operations \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-1042' \
  -H 'X-Client-Id: checkout-service' \
  -d '{"amount": 2500, "currency": "USD", "protocol": "simulated"}'
```

Simulate an ambiguous outcome (a timeout is *not* a failure):

```bash
curl -sS -X POST http://localhost:8080/api/v1/payment-operations \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-1043' \
  -H 'X-Simulation-Scenario: AMBIGUOUS_OUTCOME' \
  -d '{"amount": 9900, "currency": "USD", "protocol": "simulated"}'
```

Reconcile it:

```bash
curl -sS -X POST http://localhost:8080/api/v1/payment-operations/<id>/reconcile
```

Inspect history:

```bash
curl -sS http://localhost:8080/api/v1/payment-operations/<id>/events
curl -sS http://localhost:8080/api/v1/payment-operations/<id>/attempts
curl -sS http://localhost:8080/api/v1/payment-operations/<id>/reconciliations
```

Amounts are integer **minor units** (`2500` = `25.00` in a two-decimal currency).
Full contract: [docs/API.md](docs/API.md).

## Configuration

Every setting has a safe local default and is documented in `.env.example`.

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/mppguard` | JDBC URL |
| `DB_USERNAME` / `DB_PASSWORD` | `mppguard` / `localdev` | Local credentials only |
| `MPPGUARD_IDEMPOTENCY_RETENTION` | `24h` | Idempotency protection window |
| `MPPGUARD_IDEMPOTENCY_PURGE_ENABLED` | `true` | Run the retention sweep |
| `MPPGUARD_RETRY_ENABLED` | `true` | Enable bounded retries |
| `MPPGUARD_RETRY_MAX_ATTEMPTS` | `5` | Attempts including the first |
| `MPPGUARD_RETRY_INITIAL_DELAY` | `2s` | Backoff base |
| `MPPGUARD_RETRY_MAX_DELAY` | `5m` | Per-delay cap |
| `MPPGUARD_RETRY_DEADLINE` | `30m` | Whole retry sequence budget |
| `MPPGUARD_RETRY_WORKER_ENABLED` | `true` | Run the retry scheduler |
| `MPPGUARD_SIMULATION_ENABLED` | `true` | Allow non-success scenarios |
| `MPPGUARD_SIMULATION_RECONCILIATION_VERDICT` | `CONFIRMED_SUCCESS` | Simulated lookup answer |

Additional non-environment settings (jitter factor, poll intervals, lease
timeout, reconciliation budget) are documented inline in
`src/main/resources/application.yml`.

Security posture: actuator exposes `health,info,metrics,prometheus` only. The
tool has **no authentication or authorisation** and is intended for local or
trusted-network development. See [SECURITY.md](SECURITY.md).

## Testing

```bash
./mvnw -B test        # unit + Testcontainers integration
./mvnw -B verify      # full build; fails if zero tests run
```

The suite uses a real PostgreSQL 17 container, never H2: unique-constraint races,
aborted transactions, `SKIP LOCKED`, optimistic locking and `CHECK` constraints
are PostgreSQL behaviour, and an in-memory substitute would let broken code pass.
Workers are disabled in the test profile and driven explicitly, so the real
backoff arithmetic runs without sleeping.

Covered invariants include: duplicate prevention, payload conflicts, scope
isolation, ambiguous outcomes never retried, bounded retries, worker races,
lease recovery, reconciliation escalation, terminal-state immutability and
retention safety. Test counts and scenarios:
[docs/TESTING.md](docs/TESTING.md).

## Benchmarks

The in-repo driver needs no build step:

```bash
java benchmark/LoadDriver.java --mode=create --requests=1000 --concurrency=16
java benchmark/LoadDriver.java --mode=replay --requests=1000 --concurrency=16
```

It reports throughput, average/p50/p95/p99 latency and error rate from real
requests.

Latest recorded run (1,000 requests, concurrency 16, simulated provider, one
8-CPU development host with PostgreSQL 17 in Docker):

| Mode | Throughput | p50 | p95 | p99 | Errors |
|---|---:|---:|---:|---:|---:|
| create | 60.9 req/s | 241.08 ms | 448.51 ms | 601.80 ms | 0 |
| idempotency replay | 100.5 req/s | 150.19 ms | 262.51 ms | 329.64 ms | 0 |

The full environment, exact commands, raw outputs and interpretation are in
[docs/BENCHMARKS.md](docs/BENCHMARKS.md). Numbers are only ever published from
actual runs; where a result could not be obtained, the limitation is documented
instead.

## Known limitations

- **Not MPP-compatible.** The MPP adapter is a documented stub that refuses to
  start. No protocol compatibility is claimed.
- **No authentication.** Client scope comes from `X-Client-Id`, which an
  untrusted caller can choose. Production use needs an authenticated principal
  as the scope source, plus authorization on read endpoints.
- **Simulation only.** There is no real provider adapter, no credentials and no
  network payment call.
- **Single-node workers.** Concurrency safety relies on PostgreSQL row locks and
  optimistic locking; the design is multi-instance safe for retries and
  reconciliation, but no distributed coordinator exists for retention.
- **Reconciliation is provider-dependent.** A provider that cannot answer
  lookups escalates to a human rather than guessing.
- **Amounts are integers in minor units.** There is no currency exponent table;
  two-decimal currencies are assumed for display.
- **The dashboard is intentionally unauthenticated** and shows only aggregate
  operations data, no infrastructure internals.
- **Retention and scheduling use host clocks.** Badly skewed hosts shift the
  effective windows.
- **Benchmarks are single-host.** They describe one development machine, not a
  production capacity plan.
- **No release/publish automation.** CI runs on GitHub Actions; deployment is
  out of scope.

## Roadmap

- Authenticated client scopes and read-side authorization.
- A real, verified protocol adapter with contract tests against a sandbox.
- Partitioned attempt/event history and archival for long-lived installations.
- OpenTelemetry traces spanning HTTP → worker → provider adapter.
- A latency and failure heatmap over time in the dashboard.
- Multi-region reconciliation with idempotent operator actions.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). In short: run `./mvnw -B verify`, keep V1
and V2 immutable, never add real credentials, and do not weaken a safety rule to
make a test pass.

## License

MIT — see [LICENSE](LICENSE).
