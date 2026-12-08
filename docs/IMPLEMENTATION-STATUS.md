# Implementation status

Last updated: 2026-12-08.

## Phase checklist

| Phase | Status | Notes |
|---|---|---|
| 0 — Audit and baseline | Complete | Repository, schema, Docker, git state inspected; baseline build fixed. |
| 1 — Reliability engine | Complete | Durable retries, `SKIP LOCKED` claiming, deadlines, lease recovery, reconciliation, retention safety. |
| 2 — Failure simulation | Complete | Eight scenarios, header + dashboard selection, persisted per operation. |
| 3 — Concurrency and resilience | Complete | Unique-constraint races, worker races, crash recovery, retention. Real PostgreSQL. |
| 4 — Dashboard | Complete | Static SPA, SQL aggregates, details drawer, simulation form, health. |
| 5 — Observability | Complete | Counters/timers with bounded labels, correlation ids, Prometheus exposure. |
| 6 — Benchmarking | Complete | In-repo Java driver; recorded 60.9 req/s create and 100.5 req/s replay at concurrency 16. Raw output in `docs/BENCHMARKS.md`. |
| 7 — API quality and security | Complete | Documented status codes, validation, pagination caps, no fingerprint leakage, actuator limited. |
| 8 — Testing and QA | Complete | 88 tests, Testcontainers, invariants A–H covered. |
| 9 — CI/CD and infrastructure | Complete | GitHub Actions build/test + dependency review; multi-stage Dockerfile; compose app profile. |
| 10 — Documentation | Complete | README, API, architecture, reliability, simulation, reconciliation, testing, benchmarks, ADRs. |
| 11 — Visual assets | Complete | Mermaid diagrams in `assets/architecture`; screenshots captured from the running app. |
| 12 — Final verification | Complete | `./mvnw -B verify` green; migrations, endpoints, metrics, Swagger, secrets and git state reviewed. |

## Exact commands used

```bash
wsl.exe -e bash -lc 'cd ~/projects/mpp-guard && ./mvnw -B verify'
wsl.exe -e bash -lc 'cd ~/projects/mpp-guard && ./mvnw spring-boot:run'
java benchmark/LoadDriver.java --mode=create --requests=1000 --concurrency=16
java benchmark/LoadDriver.java --mode=replay --requests=1000 --concurrency=16
```

## Database

- `V1` and `V2` immutable.
- `V3__retry_reconciliation_and_simulation.sql` adds the `RETRY_SCHEDULED`
  status value (replacing the V1 CHECK constraint), worker partial indexes,
  `payment_operation_reconciliations` and `simulation_scenario`.
- The developer volume is never deleted or reset. Flyway applies V3 on start.

## Final verification (2026-12-08)

- `./mvnw -B verify`: **BUILD SUCCESS**, 88 tests, 0 failures, 0 errors, 0 skipped.
- Benchmarks executed against the running app; both raw outputs are recorded in
  `docs/BENCHMARKS.md` with environment, configuration and error rate.
- Flyway history: versions 1, 2 and 3 applied successfully to the developer database.
- `/dashboard/index.html`, `/v3/api-docs`, `/actuator/health`,
  `/actuator/prometheus` and `/api/v1/dashboard/overview` returned HTTP 200.
- Six screenshots recaptured from the final build; every README image link resolves.
- `docker compose config` valid for the default and `app` profiles; workflow YAML parsed
  with both jobs present.
- Multi-stage Docker image built successfully and started against PostgreSQL:
  `/actuator/health` and `/dashboard/index.html` both returned HTTP 200. The
  check image and container were removed afterwards.
- Secret scan found only documented local-development defaults (`localdev`) and
  Maven Wrapper password handling. No `.env`, dump, log or build output is tracked.
- Nothing is committed or pushed.

## Remaining manual steps

1. **Review the working tree and commit.** Nothing has been committed or pushed
   without approval.
2. Optional: enable a production-like auth boundary before exposing any instance
   beyond localhost.

## Known constraints

See "Known limitations" in `README.md`. The short version: no authentication,
simulated provider only, MPP adapter deliberately unimplemented, single-host
benchmarks.
