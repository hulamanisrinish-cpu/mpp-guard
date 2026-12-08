# Payment operation lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING: idempotency claimed
    PENDING --> PROCESSING: attempt dispatched
    PROCESSING --> SUCCEEDED: provider approved
    PROCESSING --> FAILED: deterministic decline
    PROCESSING --> RETRY_SCHEDULED: retryable failure, budget remains
    RETRY_SCHEDULED --> PROCESSING: worker dispatches
    RETRY_SCHEDULED --> FAILED: attempts or deadline exhausted
    PROCESSING --> UNKNOWN: ambiguous outcome
    PROCESSING --> UNKNOWN: worker lease expired
    UNKNOWN --> SUCCEEDED: reconciliation confirmed success
    UNKNOWN --> FAILED: reconciliation confirmed failure
    UNKNOWN --> REQUIRES_RECONCILIATION: lookup budget exhausted
    REQUIRES_RECONCILIATION --> SUCCEEDED: operator reconciliation
    REQUIRES_RECONCILIATION --> FAILED: operator reconciliation
    SUCCEEDED --> [*]
    FAILED --> [*]
```

`SUCCEEDED` and `FAILED` are terminal. A timeout never produces `FAILED`; it
produces `UNKNOWN` until reconciliation establishes what happened.
