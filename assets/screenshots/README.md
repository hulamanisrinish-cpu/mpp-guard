# Screenshots

Captured from the running application on 2026-12-08 UTC (desktop viewport 1440×1000),
against the local PostgreSQL 17 container with simulated operations seeded through
the public API. No mock data, no edited images, and no real payment data.

| File | Screen |
|---|---|
| `dashboard-overview.png` | Overview: totals, success/failure/resolved rates, unknown and reconciliation-required work, retry activity, recent operations |
| `dashboard-operations.png` | Operations explorer with status badges, retry-scheduled and failed operations, pagination |
| `dashboard-analytics.png` | Status distribution, failure categories, attempts per operation, provider outcomes, 14-day trend, latency percentiles |
| `dashboard-simulation.png` | Failure simulation form, explicit simulation notice and full scenario catalogue |
| `operation-detail.png` | Operation drawer: status `REQUIRES_RECONCILIATION`, failure detail, transition timeline, attempts, reconciliation action |
| `dashboard-health.png` | System health: API, database, metrics, three workers reporting `UP` |

The screenshots use `MPPGUARD_SIMULATION_RECONCILIATION_VERDICT=STILL_UNKNOWN`
so the ambiguity and escalation states remain visible long enough to inspect.
The default verdict is `CONFIRMED_SUCCESS`; both are valid configurations.

To reproduce:

```bash
docker compose up -d
./mvnw spring-boot:run
./scripts/seed-demo.sh
# open http://localhost:8080/
```
