# Benchmarks

The harness is a single-file Java 21 program with no dependencies:

```bash
java benchmark/LoadDriver.java --mode=create --requests=1000 --concurrency=16
java benchmark/LoadDriver.java --mode=replay --requests=1000 --concurrency=16
```

Options:

| Option | Default | Meaning |
|---|---|---|
| `--url` | `http://localhost:8080` | Running MPP Guard instance |
| `--mode` | `create` | `create` (unique key each request) or `replay` (same key each request) |
| `--requests` | `500` | Measured requests |
| `--concurrency` | `16` | Client threads |
| `--scenario` | none | Optional `X-Simulation-Scenario` |
| `--protocol` | `simulated` | Protocol id |
| `--amount` / `--currency` | `1000` / `USD` | Request body |

It performs up to 50 warm-up requests, then measures wall-clock throughput,
average and p50/p95/p99 latency, and the error rate. A non-2xx response counts as
an error.

## Methodology

- One client JVM, one application JVM, one PostgreSQL container on the same
  machine.
- Requests use unique idempotency keys in `create` mode, so each one performs a
  claim, a provider call and two commits.
- `replay` mode primes one terminal operation, then repeats its key so every
  measured request exercises the unique-violation → fresh-recovery-transaction →
  replay-read path.
- Numbers are single-host observations, not a capacity plan. Run them on your own
  hardware.

## Results

Measured on the environment above with the default simulated provider. Reproduce
with the commands shown; results vary with hardware, Docker configuration and
background load.

### Recorded run — 2026-12-08

**Create mode** (unique idempotency key per request; claim + provider call + attempt + transition + event):

```text
$ java benchmark/LoadDriver.java --mode=create --requests=1000 --concurrency=16
mode=create protocol=simulated scenario=none requests=1000 concurrency=16
duration_ms=16414.5 throughput_rps=60.9 errors=0 error_rate=0.0000
latency_ms avg=261.43 p50=241.08 p95=448.51 p99=601.80 max=765.42
```

**Replay mode** (one primed terminal operation; every request repeats its key):

```text
$ java benchmark/LoadDriver.java --mode=replay --requests=1000 --concurrency=16
mode=replay protocol=simulated scenario=none requests=1000 concurrency=16
duration_ms=9948.1 throughput_rps=100.5 errors=0 error_rate=0.0000
latency_ms avg=158.24 p50=150.19 p95=262.51 p99=329.64 max=686.70
```

| Mode | Requests | Concurrency | Duration | Throughput | Avg | p50 | p95 | p99 | Max | Errors | Error rate |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| create | 1,000 | 16 | 16.41 s | **60.9 req/s** | 261.43 ms | 241.08 ms | 448.51 ms | 601.80 ms | 765.42 ms | 0 | 0.00% |
| replay | 1,000 | 16 | 9.95 s | **100.5 req/s** | 158.24 ms | 150.19 ms | 262.51 ms | 329.64 ms | 686.70 ms | 0 | 0.00% |

Both runs include up to 50 unmeasured warm-up requests. No retries or failure
scenarios were injected, so every measured request is the happy path over the
in-process simulated provider.

#### Environment for this run

| Component | Value |
|---|---|
| CPU | Intel Core i5-8250U @ 1.60 GHz, 8 logical CPUs visible to WSL |
| Memory | 3.8 GiB total in WSL 2 |
| Host | Windows 11, WSL 2 (Ubuntu), loopback networking |
| Java | OpenJDK 21.0.13.1 (WSL) |
| Application | MPP Guard 0.1.0-SNAPSHOT, Spring Boot 3.5.7, default configuration |
| Database | PostgreSQL 17 (`postgres:17`) in Docker Engine inside WSL, same host |
| Client | Same `java` process environment, single JVM, 16 threads |
| Data | ~117 existing operations from earlier verification; no cleanup before the run |

#### Observations from this run

- Replay is **65% higher throughput** and **43% lower p50** than create: it skips
the operation/attempt/event inserts and the second commit, and resolves after one
unique violation plus an indexed read in a fresh transaction.
- Create is dominated by PostgreSQL round trips, not JSON or the in-process
provider: two commits per request, each with WAL flush latency, against a
single-node database sharing the same 8 CPUs with the client.
- Tail latency (p99 ≈ 600 ms create) reflects connection-pool and commit
contention at 16 concurrent writers on a 4-core-class CPU, not provider time;
recorded provider latency is sub-millisecond.
- Error rate is 0 in both modes; the driver counts any non-2xx response as an
error and validates neither body nor status beyond that.

These numbers are a reference point for regression tracking on comparable
hardware. They are not a capacity claim.

## Interpretation

- `create` includes durable work that `replay` does not: operation insert,
  idempotency claim, provider call, attempt insert, state transition and event.
  Throughput is therefore dominated by PostgreSQL commit latency, not by JSON.
- `replay` short-circuits after the unique violation and one indexed read, so it
  is expected to be materially faster.
- The first attempt is synchronous by design. A high p99 in `create` is expected
  when a simulated `SLOW_RESPONSE` or a retryable fault is in the mix; the
  recorded run injected no faults, so its tail is database contention only.
- Latency percentiles are computed client-side over measured requests.

## Limitations

- Single host: client, server and database share CPU and disk.
- Docker networking adds overhead not present for a native database.
- Dashboards poll in the background; close the browser tab for the cleanest run.
- No result is published that was not produced by an actual run. If a benchmark
  cannot be executed in an environment, this document reports the limitation
  instead of inventing numbers.
