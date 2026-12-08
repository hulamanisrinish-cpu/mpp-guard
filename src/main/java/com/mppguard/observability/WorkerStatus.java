package com.mppguard.observability;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Last-run bookkeeping for background workers.
 *
 * <p>Exposed through the dashboard health endpoint as coarse status only. It is
 * intentionally not a queue: the database is the queue, and this is just enough
 * to tell an operator whether a worker is alive.
 */
@Component
public class WorkerStatus {

    public record Snapshot(Instant lastRunAt, int lastBatchSize, Instant lastFailureAt, String lastError) {
    }

    private final Map<String, Snapshot> snapshots = new ConcurrentHashMap<>();
    private final Clock clock;

    public WorkerStatus(Clock clock) {
        this.clock = clock;
    }

    public void recordRun(String worker, int batchSize) {
        snapshots.compute(worker, (name, previous) -> new Snapshot(
                clock.instant(),
                batchSize,
                previous == null ? null : previous.lastFailureAt(),
                previous == null ? null : previous.lastError()));
    }

    public void recordFailure(String worker, String error) {
        snapshots.compute(worker, (name, previous) -> new Snapshot(
                previous == null ? null : previous.lastRunAt(),
                previous == null ? 0 : previous.lastBatchSize(),
                clock.instant(),
                error));
    }

    public Map<String, Snapshot> snapshot() {
        return new LinkedHashMap<>(snapshots);
    }
}
