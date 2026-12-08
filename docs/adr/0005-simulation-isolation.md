# ADR 0005 — Failure injection stays behind the provider port

**Status:** Accepted · **Date:** 2026-12-08 · **Phase:** 5

## Context

The toolkit must demonstrate declines, transport failures, timeouts, ambiguity,
rate limiting and slow responses. Where should that behaviour live?

1. A switch in `OperationExecutionService` (for example
   `if (scenario == TIMEOUT) ...`).
2. A separate simulation service that manipulates operations directly.
3. A provider adapter that returns different `ProviderResult` cases.

## Decision

**Option 3.** Faults are selected per request, carried on `ProviderRequest`, and
implemented by `SimulatedProviderAdapter`. The scenario is persisted on the
operation so retries and reconciliation replay the same fault.

The engine remains scenario-agnostic: it sees only the sealed `ProviderResult`
hierarchy and applies the same retry and reconciliation rules it would apply to a
real provider.

## Why

- **Safety.** Production code has no switch that can make a payment ambiguous.
  The only such switch is in the adapter that cannot move money.
- **Testability.** Each scenario maps to exactly one result case, so tests assert
  the classification and the lifecycle consequence independently.
- **Durability.** Persisting the scenario prevents a retried
  `TRANSIENT_PRE_SEND` from silently succeeding after a restart, which would make
  retry behaviour untestable and misleading.
- **Replaceability.** A real adapter implements the same port and ignores the
  simulation field.

## Consequences

- Adding a scenario is a change in `simulation` plus the adapter, not in the
  engine.
- The simulation field is not part of the request fingerprint: it changes what
  the provider does, not what the request is. Replaying a key with another
  scenario returns the original operation.
- The simulated adapter advertises reconciliation support so the full
  reconciliation flow is demonstrable; its verdict is configuration, not a guess
  in the engine.

## Alternatives rejected

- **Engine switch** — mixes test concerns into the money path and makes it
  possible to ship a fault injection by accident.
- **Directly mutating operations** — bypasses the state machine and would let
  tests pass against behaviour no real adapter could produce.
