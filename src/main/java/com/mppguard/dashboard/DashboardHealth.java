package com.mppguard.dashboard;

import java.time.Instant;
import java.util.Map;

/**
 * Coarse system health for the dashboard.
 *
 * <p>Deliberately non-sensitive: component statuses and worker timestamps only.
 * Connection strings, credentials, database versions and internal hostnames are
 * not exposed here.
 */
public record DashboardHealth(
        String status,
        String database,
        String api,
        String metrics,
        Map<String, WorkerHealth> workers,
        Instant checkedAt) {

    public record WorkerHealth(
            String status,
            Instant lastRunAt,
            int lastBatchSize,
            Instant lastFailureAt) {
    }
}
