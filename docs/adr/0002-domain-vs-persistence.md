# ADR 0002 — Domain rules stay pure; the aggregate is a JPA entity

**Status:** Accepted · **Date:** 2026-12-08 · **Phase:** 1

## Context

The Phase 0 plan described a strict boundary: `api → application → domain`, with
persistence implementing repository ports and JPA entities distinct from domain
objects.

Taken literally, that means a second object graph plus mappers in both
directions, for an aggregate with sixteen fields.

## Decision

Split the boundary by what actually needs protection:

- **`com.mppguard.domain` is pure.** `OperationStatus` (the transition graph),
  `FailureCategory` (retry safety), `IdempotencyKey`, `RequestFingerprint` and
  `OperationReference` have no Spring or JPA dependency and are unit-tested with
  no database. These hold the rules where a bug is a money bug.
- **`PaymentOperationEntity` is the persistence aggregate.** It holds identity,
  optimistic locking and column mappings, and delegates every legality question
  to `OperationStatus.requireTransitionTo`.
- **`application` works with entities and repositories directly.** No repository
  port interfaces until a second implementation is actually needed.

The dependency direction is `api → application → persistence → domain`, and
`domain` depends on nothing.

## Why

The expensive mistake is untested business rules. The cheap mistake is a
theoretical purity violation in the data layer. Putting the state machine and the
failure taxonomy in a dependency-free package buys the important test coverage;
a mapper layer would buy nothing measurable and would be one more place for a
status to be silently mistranslated.

## Consequences

- `api` entities appear in controller mapping code (`PaymentOperationResponse.from`).
  Acceptable in a modular monolith; revisit if a second presentation surface
  (gRPC, queue consumer) starts reusing persistence types directly.
- Adding a port interface later is a mechanical refactor because no caller
  depends on repository internals beyond `JpaRepository`.
- Guarded by review now; an ArchUnit rule in Phase 9 will enforce
  "`domain` must not depend on `org.springframework` or `jakarta.persistence`".

## Revisit when

A second persistence implementation appears, or the entity must serve two
different bounded contexts.
