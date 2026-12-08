# Architecture Decision Records

Decisions that shaped MPP Guard, with the alternatives that were rejected and
the trade-offs accepted. One file per decision, immutable once accepted;
superseding a decision means adding a new ADR that names it.

| ADR | Title | Status |
|---|---|---|
| [0001](0001-database-backed-idempotency.md) | Database-backed, scoped idempotency | Accepted |
| [0002](0002-domain-vs-persistence.md) | Domain rules stay pure; the aggregate is a JPA entity | Accepted |

## Planned

- 0003 — Retry safety and the failure taxonomy (Phase 4)
- 0004 — Uncertain outcomes and reconciliation workflow (Phase 4)
- 0005 — Failure injection isolation (Phase 5)
- 0006 — MPP adapter boundary and why compatibility is unverified (Phase 5+)
