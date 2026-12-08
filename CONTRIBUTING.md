# Contributing

Thanks for taking an interest in MPP Guard. This is a reliability toolkit, so the
bar for changes is correctness and evidence, not feature count.

## Before you start

- Read `docs/ARCHITECTURE.md`, `docs/RELIABILITY.md` and the ADRs.
- Check open issues; for anything larger than a bug fix, open an issue first so
  the design can be discussed before code is written.

## Environment

- JDK 21 and Docker are required.
- Use the Maven Wrapper (`./mvnw`), not a global Maven.
- On Windows, run build commands inside WSL if that is where JDK 21 and Docker
  live:

```bash
wsl.exe -e bash -lc 'cd ~/projects/mpp-guard && ./mvnw -B verify'
```

## Required checks

```bash
./mvnw -B verify
```

A build with zero executed tests is a failure by configuration. Do not disable or
weaken a test to make the build pass; fix the behaviour or explain, in the pull
request, why the expected behaviour changed.

## Rules that are not negotiable

1. **`V1__initial_schema.sql` and `V2__idempotency_scope_and_operation_history.sql`
   are immutable.** Add a new forward migration.
2. **Never delete data or reset a database volume** to make development easier.
3. **Never commit credentials, tokens or real provider keys.** The project has no
   real payment integration and does not need any.
4. **Never retry an ambiguous outcome automatically.** A timeout is not a
   failure. If a change touches `FailureCategory`, `ProviderOutcomeMapper`,
   `RetryPolicy` or `OperationStatus`, say explicitly what happens to
   `UNKNOWN`.
5. **Never claim MPP compatibility.** The adapter is a documented stub.
6. **No fabricated test, benchmark or screenshot results.** Run it and report it,
   or state that it was not run.

## Code style

- Java 21; follow the existing package structure and naming.
- Keep `com.mppguard.domain` free of Spring and JPA.
- Prefer explicit transaction boundaries for anything that can abort.
- Bind SQL parameters; never interpolate request data.
- Add a comment only where the *why* is not obvious from the code; this codebase
  documents safety decisions, not syntax.
- Keep metrics labels bounded; never tag with ids or keys.
- New API fields and status codes must be reflected in OpenAPI annotations and
  `docs/API.md`.

## Tests

- Unit-test pure rules; integration-test anything that depends on PostgreSQL
  behaviour (constraints, locks, transactions).
- Concurrency changes need a concurrent test, not only sequential assertions.
- New simulation scenarios need a test asserting both the resulting state and
  whether the engine retries.

## Commits and pull requests

- Make focused commits with a clear reason.
- Do not push to a shared branch, publish releases or open pull requests on
  behalf of the maintainers without approval.
- Describe the behaviour change, the safety impact and the commands you ran.

## Reporting security issues

Do not open a public issue. See [SECURITY.md](SECURITY.md).
