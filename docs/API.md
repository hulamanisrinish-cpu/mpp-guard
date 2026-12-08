# API

Base path: `/api/v1`. Interactive documentation:
`http://localhost:8080/swagger-ui.html`; machine-readable:
`http://localhost:8080/v3/api-docs`.

All amounts are integer **minor units** (`2500` = `25.00` for a two-decimal
currency). Timestamps are ISO-8601 UTC.

## Headers

| Header | Where | Required | Meaning |
|---|---|---|---|
| `Idempotency-Key` | create | **Yes** | 1–255 printable ASCII characters, no whitespace |
| `X-Client-Id` | create | No | Idempotency scope, default `default` |
| `X-Simulation-Scenario` | create | No | Simulated fault; see `/api/v1/simulation/scenarios` |
| `X-Request-Id` | any | No | Correlation id, echoed back; generated when absent |
| `Idempotency-Replayed` | create response | — | `true` on replay, `false` on creation |

## Endpoints

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/payment-operations` | Create idempotently and execute |
| `GET` | `/payment-operations` | List with filters and pagination |
| `GET` | `/payment-operations/{id}` | Retrieve one |
| `GET` | `/payment-operations/{id}/events` | State-transition history |
| `GET` | `/payment-operations/{id}/attempts` | Provider attempt history |
| `GET` | `/payment-operations/{id}/reconciliations` | Reconciliation history |
| `POST` | `/payment-operations/{id}/reconcile` | Manually reconcile an ambiguous operation |
| `GET` | `/simulation/scenarios` | Scenario catalogue (read-only) |
| `GET` | `/dashboard/overview` | Headline counters and rates |
| `GET` | `/dashboard/analytics?days=14` | Distribution, failures, retries, trends, latency |
| `GET` | `/dashboard/health` | Coarse component and worker health |

### Create

```http
POST /api/v1/payment-operations
Content-Type: application/json
Idempotency-Key: order-1042
X-Client-Id: checkout-service
X-Simulation-Scenario: AMBIGUOUS_OUTCOME   (optional)

{"amount": 2500, "currency": "USD", "protocol": "simulated"}
```

| Status | Code | Meaning |
|---|---|---|
| `201` | — | New operation; `Location` points at it |
| `200` | — | Replay of a terminal operation with the same key and payload |
| `400` | `MISSING_IDEMPOTENCY_KEY`, `INVALID_IDEMPOTENCY_KEY`, `INVALID_CLIENT_SCOPE`, `VALIDATION_FAILED`, `INVALID_SIMULATION_SCENARIO`, `UNSUPPORTED_PROTOCOL` | The request cannot be accepted |
| `409` | `IDEMPOTENCY_REQUEST_IN_PROGRESS` | Same key is still running; honour `Retry-After` |
| `422` | `IDEMPOTENCY_KEY_REUSED` | Same key, different payload |
| `500` | `INTERNAL_ERROR` | Unexpected failure; details are in server logs, never in the body |

A `201` does **not** mean the payment succeeded. It means the operation exists
and was executed once. Inspect `status`: a configured fault can leave it
`RETRY_SCHEDULED`, `UNKNOWN` or `FAILED`.

### List

`GET /payment-operations?status=UNKNOWN&protocol=simulated&q=MPP-&from=...&to=...&page=0&size=20`

| Parameter | Notes |
|---|---|
| `status` | Exact lifecycle state |
| `protocol` | Exact protocol id |
| `q` | Case-insensitive substring of operation or provider reference |
| `from`, `to` | ISO-8601 instants filtering `createdAt` |
| `page` | Zero-based; negative values are clamped to 0 |
| `size` | 1–100; clamped |

Response envelope: `content`, `page`, `size`, `totalElements`, `totalPages`,
`first`, `last`. Page size is capped so one request cannot pull the table.

### Reconcile

`POST /payment-operations/{id}/reconcile` — asks the provider what happened.

| Status | Meaning |
|---|---|
| `200` | Lookup completed; inspect the returned `status` |
| `404` | Unknown operation |
| `409` (`RECONCILIATION_NOT_ALLOWED`) | Operation is not `UNKNOWN`/`REQUIRES_RECONCILIATION` |
| `409` (`RECONCILIATION_UNSUPPORTED`) | Protocol has no lookup capability |

A `200` with `STILL_UNKNOWN` is a valid, honest answer. It is not an error.

### Simulation catalogue

```json
{
  "enabled": true,
  "simulated": true,
  "scenarios": [
    {"name": "AMBIGUOUS_OUTCOME", "description": "The provider accepts the request, then the response times out."}
  ]
}
```

Simulations never move real money.

## Operation representation

```json
{
  "id": "5f1c…",
  "reference": "MPP-20261208-…",
  "protocol": "simulated",
  "status": "UNKNOWN",
  "amount": 2500,
  "currency": "USD",
  "providerReference": null,
  "failureCategory": "AMBIGUOUS",
  "failureReason": "Simulated read timeout after the provider accepted the request",
  "retryCount": 1,
  "nextAttemptAt": null,
  "lastAttemptAt": "2026-12-08T19:20:11Z",
  "simulationScenario": "AMBIGUOUS_OUTCOME",
  "createdAt": "2026-12-08T19:20:11Z",
  "updatedAt": "2026-12-08T19:20:11Z",
  "replayed": false
}
```

The request fingerprint is deliberately not exposed: it is an internal
idempotency detail and revealing it would leak payload information.

## Error envelope

Every failure uses one shape, so clients branch on `code` rather than parsing
messages:

```json
{
  "timestamp": "2026-12-08T19:20:11Z",
  "status": 422,
  "code": "IDEMPOTENCY_KEY_REUSED",
  "message": "Idempotency key 'order-1042' was already used with a different request payload",
  "path": "/api/v1/payment-operations",
  "details": []
}
```

`details` carries per-field validation problems. Messages never contain
credentials, stack traces or SQL.

## Security notes

There is **no authentication**. Simulation and read endpoints are open, which is
acceptable for a local development tool and unacceptable for an exposed
deployment. `X-Client-Id` is caller-controlled, so scoping is not an
authorization boundary. See [SECURITY.md](../SECURITY.md).
