# Retry and reconciliation flow

```mermaid
flowchart TD
    A["Provider attempt"] --> B{"Outcome"}
    B -->|Approved| S["SUCCEEDED"]
    B -->|Decline / validation / auth| F["FAILED (terminal)"]
    B -->|"Transient / rate limited"| C{"Retry allowed?<br/>retryable category,<br/>attempts remaining,<br/>deadline not exceeded"}
    C -->|Yes| R["RETRY_SCHEDULED<br/>next_attempt_at = now + backoff"]
    R --> W["Worker claims with<br/>FOR UPDATE SKIP LOCKED"]
    W --> A
    C -->|No| E["FAILED<br/>RETRY_EXHAUSTED /<br/>RETRY_DEADLINE_EXCEEDED"]
    B -->|"Uncertain / provider exception /<br/>lease expired"| U["UNKNOWN"]
    U --> RC{"Reconciliation lookup"}
    RC -->|Confirmed success| S
    RC -->|Confirmed failure| CF["FAILED<br/>CONFIRMED_NOT_SETTLED"]
    RC -->|"Still unknown, budget remains"| U
    RC -->|"Still unknown, budget spent"| H["REQUIRES_RECONCILIATION"]
    H --> M["Operator reconciliation"]
    M --> RC
```

An uncertain outcome never travels through the retry branch. That is the central
safety property of the engine.
