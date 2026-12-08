# Failure simulation

MPP Guard ships one provider adapter, `simulated`. It lives in-process, has no
network client and no credentials, and cannot move real money.

## Selecting a scenario

Three equivalent entry points:

```bash
# HTTP header on create
curl -X POST http://localhost:8080/api/v1/payment-operations \
  -H 'Idempotency-Key: sim-1' \
  -H 'X-Simulation-Scenario: AMBIGUOUS_OUTCOME' \
  -H 'Content-Type: application/json' \
  -d '{"amount": 1000, "currency": "USD", "protocol": "simulated"}'
```

```bash
# Discover the catalogue
curl http://localhost:8080/api/v1/simulation/scenarios
```

The dashboard's **Failure simulation** tab offers a form and the same catalogue.

Names are case-insensitive and `-`/`_` are interchangeable. An unknown name is
rejected with `400 INVALID_SIMULATION_SCENARIO` **before** the operation is
created, so a typo does not burn an idempotency key.

The chosen scenario is persisted on `payment_operations.simulation_scenario`, so
a retry replays the same fault across restarts. Without that, a retried
`TRANSIENT_PRE_SEND` would silently succeed and the failure path would be
untestable.

## Scenarios

| Scenario | Provider result | Operation | Retried? |
|---|---|---|---|
| `SUCCESS` | `Approved` | `SUCCEEDED` | — |
| `DECLINE` | `Declined(card-like code)` | `FAILED`, `DETERMINISTIC_DECLINE` | No |
| `TRANSIENT_PRE_SEND` | `Transient` | `RETRY_SCHEDULED`, `TRANSIENT_PRE_SEND` | Yes, bounded |
| `TIMEOUT_BEFORE_EXECUTION` | `Transient` (connect timeout) | `RETRY_SCHEDULED`, `TRANSIENT_PRE_SEND` | Yes, bounded |
| `AMBIGUOUS_OUTCOME` | `Uncertain` (read timeout after acceptance) | `UNKNOWN`, `AMBIGUOUS` | **Never** |
| `RATE_LIMITED` | `RateLimited` | `RETRY_SCHEDULED`, `RATE_LIMITED` | Yes, bounded |
| `SLOW_RESPONSE` | sleeps, then `Approved` | `SUCCEEDED` | — |
| `PROVIDER_ERROR` | throws an unreadable server error | `UNKNOWN`, `AMBIGUOUS` | **Never** |

The distinction between `TIMEOUT_BEFORE_EXECUTION` and `AMBIGUOUS_OUTCOME` is the
point of the whole project:

- A connect timeout means the request never reached the provider → safe to retry.
- A read timeout means the provider received it → the payment may exist →
  reconcile before doing anything else.

`PROVIDER_ERROR` models an unparseable 5xx. Since the body cannot be trusted, the
engine cannot distinguish "declined" from "settled", so it reports unknown.

## Reconciliation behaviour

The simulated provider's lookup answer is configured once:

```yaml
mppguard:
  simulation:
    reconciliation-verdict: CONFIRMED_SUCCESS   # or CONFIRMED_FAILURE / STILL_UNKNOWN
```

All three outcomes are reachable, so the full reconciliation workflow — success,
failure, and escalation after the lookup budget — can be demonstrated without a
real provider.

## Timing

`SLOW_RESPONSE` sleeps for `mppguard.simulation.slow-response-delay` (default
500ms; 10ms in tests). The sleep runs outside any database transaction, so it
never holds a connection or a row lock.

## Safety boundaries

- The simulated adapter is the **only** production adapter. The MPP adapter is a
  disabled stub.
- `mppguard.simulation.enabled=false` rejects non-success scenarios with `400`.
- Scenarios are not part of the request fingerprint: a simulated fault changes
  what the provider does, not what the request *is*. Replaying the same key with
  a different scenario therefore returns the original operation rather than
  creating a second one.
- Simulation endpoints require no authentication, consistent with the rest of
  this local-first tool. Do not expose an instance running with real credentials
  (it has none) or untrusted clients.

## Adding a scenario

1. Add the enum constant and description in `SimulationScenario`.
2. Map it to exactly one `ProviderResult` case in `SimulatedProviderAdapter`.
3. Add an integration test asserting the resulting lifecycle state and
   retryability — especially that an ambiguous mapping never reaches `FAILED`.
4. Update this table.
