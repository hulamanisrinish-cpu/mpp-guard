# Security policy

## Reporting a vulnerability

Do not open a public issue for a security problem. Use GitHub's private
vulnerability reporting on this repository (**Security → Report a
vulnerability**). If that is unavailable, contact the maintainer privately
through the GitHub profile linked from the repository. Include:

- affected version or commit,
- a description of the issue and its impact,
- reproduction steps or a proof of concept,
- any suggested fix.

You will receive an acknowledgement and a remediation plan. Please allow time
for a fix before public disclosure.

## Supported versions

The project is pre-1.0. Security fixes target the current `main` branch; there
are no maintained backport branches yet.

## Security model (read this before deploying)

MPP Guard is a **local development and testing tool**. It is not hardened for
exposure to untrusted networks.

- **No authentication or authorization.** All API endpoints, including
  simulation and reconciliation, are open.
- **Client scope is caller-controlled.** `X-Client-Id` partitions idempotency
  keys but is not an identity. An untrusted caller can choose any scope.
- **No real payment credentials.** The only provider adapter is in-process and
  simulated; the MPP adapter is a stub that refuses to start.
- **Actuator exposure is limited** to `health`, `info`, `metrics` and
  `prometheus`. Do not add `env`, `heapdump` or `threaddump` without an
  authentication boundary.
- **Dashboard data is aggregate operations data.** It intentionally does not show
  connection strings, host names or credentials.

If you deploy this beyond localhost, add an authentication/authorization layer
(for example Spring Security or an authenticating reverse proxy) and derive
idempotency scope from the authenticated principal rather than a header.

## Secrets

- No credentials belong in the repository or in `application.yml`.
- Use `.env` (ignored) or environment variables for local values.
- `.env.example` contains **local development placeholders only** and must never
  be reused elsewhere.
- Logs never include request bodies, credentials or idempotency keys. Correlation
  ids are sanitised to a short alphanumeric format before being echoed or logged.

## Dependency hygiene

CI includes a dependency review job on pull requests (`fail-on-severity: high`).
Dependabot is not enabled by default; review and bump dependencies deliberately,
and run the full verification suite after any upgrade.

## Known non-issues

- The simulated provider cannot move money, so its failure scenarios are not
  financial risks.
- `GET /actuator/prometheus` exposes counters and timers only; no operation ids
  or keys are used as metric labels.
