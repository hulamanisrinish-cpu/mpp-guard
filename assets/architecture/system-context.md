# System context

```mermaid
flowchart LR
    subgraph Clients
        PayClient["Payment client / benchmark"]
        Browser["Operations dashboard"]
    end

    subgraph App["MPP Guard (Spring Boot)"]
        API["REST API /api/v1"]
        Ops["Operation orchestration"]
        Exec["Attempt execution"]
        Retry["Retry worker"]
        Recover["Lease recovery"]
        Recon["Reconciliation worker"]
        Registry["Provider adapter registry"]
        Sim["Simulated provider"]
        Stub["MPP adapter (disabled)"]
        Dash["Dashboard queries"]
        Metrics["Micrometer"]
    end

    DB[("PostgreSQL 17")]
    Prom["Prometheus scrape"]

    PayClient --> API
    Browser --> Dash
    API --> Ops
    Ops --> Exec
    Exec --> Registry
    Registry --> Sim
    Registry -.-> Stub
    Retry --> Exec
    Recover --> Ops
    Recon --> Registry
    Ops --> DB
    Exec --> DB
    Retry --> DB
    Recover --> DB
    Recon --> DB
    Dash --> DB
    Metrics -.-> Prom
    Ops -.-> Metrics
    Exec -.-> Metrics
    Recon -.-> Metrics
```

The MPP adapter is drawn with a dashed edge because it is a documented boundary
that refuses to start when enabled. No MPP compatibility is implemented.
