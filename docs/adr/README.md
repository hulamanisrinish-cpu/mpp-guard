# Architecture Decision Records

Decisions that shaped MPP Guard, with the alternatives that were rejected and
the trade-offs accepted. One file per decision, immutable once accepted;
superseding a decision means adding a new ADR that names it.

| ADR | Title | Status |
|---|---|---|
| [0001](0001-database-backed-idempotency.md) | Database-backed, scoped idempotency | Accepted |
| [0002](0002-domain-vs-persistence.md) | Domain rules stay pure; the aggregate is a JPA entity | Accepted |
| [0003](0003-durable-retry-scheduling.md) | Durable retry scheduling in PostgreSQL | Accepted |
| [0004](0004-unknown-outcomes-and-reconciliation.md) | Uncertainty is a state; reconciliation is the only exit | Accepted |
| [0005](0005-simulation-isolation.md) | Failure injection stays behind the provider port | Accepted |
| [0006](0006-mpp-adapter-boundary.md) | The MPP adapter is a boundary, not an implementation | Accepted |
