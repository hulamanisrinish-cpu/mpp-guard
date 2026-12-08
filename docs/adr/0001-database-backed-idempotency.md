# ADR 0001 — Database-backed, scoped idempotency

**Status:** Accepted · **Date:** 2026-12-08 · **Phase:** 1

## Context

Machine payment clients retry. A retry can arrive after a timeout, after a
process crash, or concurrently with the original request. If the second request
creates a second payment, the caller is charged twice.

Three approaches were available:

1. An in-memory map of keys, keyed by `Idempotency-Key`.
2. Application-level "check then insert" against the database.
3. A database constraint that makes duplicate claims impossible.

## Decision

**Option 3.** The `idempotency_records` table holds
`UNIQUE (scope, idempotency_key)` and the claim is inserted in the same
transaction as the operation it protects.

Consequences that follow from this choice:

- A lost race surfaces as a PostgreSQL unique violation, not as a logic bug.
  The losing transaction is aborted, so the recovery read runs in a **new**
  transaction. Reusing the aborted one raises `25P02`.
- Keys are scoped. V1's global `UNIQUE (idempotency_key)` meant two unrelated
  callers using `retry-1` collided and one received a false payload conflict.
  V2 replaces it with the composite constraint.
- Retention deletes a record only when its operation is terminal. Expiring
  protection for an `UNKNOWN` payment would authorise exactly the duplicate this
  system exists to prevent.

## Alternatives rejected

- **In-memory map** — loses every guarantee on restart and cannot be shared
  between instances. Explicitly disallowed by the project brief.
- **Check-then-insert** — two requests can both pass the check before either
  inserts. It narrows the race rather than removing it.
- **Redis / external store** — adds a second system whose consistency must then
  be reasoned about, for a guarantee PostgreSQL already provides locally.

## Known limitations

- Scope is caller-supplied (`X-Client-Id`) until an authentication layer derives
  it from an authenticated principal. Documented in `docs/IDEMPOTENCY.md`.
- The fingerprint covers `amount`, `currency` and `protocol`. Adding a field is a
  breaking change for in-flight keys and needs a new fingerprint version.
