# Changelog

All notable changes to MPP Guard are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
semantic versioning once it reaches 1.0.

## [Unreleased]

### Added

- Database-backed, scoped idempotency with transaction-safe concurrency handling
  (`UNIQUE (scope, idempotency_key)`).
- Immutable state-transition history and durable per-attempt history.
- Bounded retries with exponential backoff, jitter, attempt budget and wall-clock
  deadline.
- Durable retry scheduling in `RETRY_SCHEDULED` with `next_attempt_at`; workers
  claim work with `FOR UPDATE SKIP LOCKED`.
- Crash recovery for expired `PROCESSING` leases into `UNKNOWN` without
  re-dispatching.
- Reconciliation workflow with confirmed success, confirmed failure, still
  unknown and escalation to `REQUIRES_RECONCILIATION`.
- Eight configurable simulated failure scenarios, persisted per operation.
- Static operations dashboard with overview, explorer, details, analytics,
  simulation and health views, all backed by SQL aggregates.
- Micrometer metrics for outcomes, retries, reconciliation, provider latency and
  worker failures; request correlation ids in logs.
- In-repo Java benchmark driver for creation and idempotency replay.
- Multi-stage Dockerfile, Compose application profile and GitHub Actions CI.

### Changed

- `RETRY_SCHEDULED` added to the lifecycle; the V1 status CHECK constraint is
  extended by the forward-only V3 migration.
- Idempotency protection is never removed while an operation is non-terminal.

### Security

- Request correlation ids are validated before being echoed or logged.
- Actuator exposure remains limited to health, info, metrics and prometheus.

## [0.1.0-SNAPSHOT] — unreleased

- Foundation: Java 21 / Spring Boot 3.5, PostgreSQL 17, Flyway, attempt and event
  history, simulated provider, initial API and integration tests.

No version has been tagged or published yet. The first public release will be
tagged only after review; until then the working tree is the source of truth.
