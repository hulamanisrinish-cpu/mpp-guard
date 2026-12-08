# ADR 0006 — The MPP adapter is a boundary, not an implementation

**Status:** Accepted · **Date:** 2026-12-08 · **Phase:** 7

## Context

MPP Guard is named after the problem space of machine payments. A tempting
shortcut is to expose an adapter named `mpp` that returns approved payments and
describe the project as MPP-compatible.

The Machine Payments Protocol involves an HTTP `402` challenge, a retried request
carrying a payment `Credential`, and a response with a `Receipt`. Implementing it
faithfully requires the protocol specification and a reference implementation or
sandbox to test against. Neither is part of this repository, and protocol details
can change.

A half-implemented payment adapter that silently returns a value is worse than no
adapter: it invites a caller to treat a simulation as protocol conformance.

## Decision

`MppPaymentAdapter` exists as a **documented seam** and refuses to be used:

- It is disabled by default (`mppguard.mpp.enabled=false`).
- Its constructor throws when the property is enabled, so startup fails rather
  than pretending.
- Its methods throw `UnsupportedOperationException`.
- Every document states that MPP compatibility is unverified and unimplemented.

The provider port (`PaymentProviderAdapter`) and the sealed result types are the
actual deliverable: a real protocol adapter can implement them without changing
retry, reconciliation, persistence or the dashboard.

## Consequences

- No MPP feature can be claimed or demonstrated; the project is honest about it.
- The port shape has been exercised by one adapter and by test adapters, so the
  seam is real rather than hypothetical.
- Enabling the property is a deliberate, loud failure — there is no configuration
  that produces fake compatibility.

## What implementing it would require

1. The authoritative protocol specification and version.
2. A sandbox or reference implementation for contract tests.
3. Capability declarations (idempotent replay, reconciliation lookup) verified
   against that implementation.
4. Tests proving unsafe retries are still refused, including ambiguous
   challenges.
5. Documentation that distinguishes "tested against the sandbox" from "protocol
   compatible".

Until then, the stub remains.
