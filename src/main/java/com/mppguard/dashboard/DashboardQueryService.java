package com.mppguard.dashboard;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.observability.WorkerStatus;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Read-only dashboard aggregation.
 *
 * <p>Every figure comes from a SQL aggregate. The browser never downloads the
 * operation table to compute a count, and adding history does not make the
 * overview slower.
 */
@Service
public class DashboardQueryService {

    private final JdbcTemplate jdbcTemplate;
    private final WorkerStatus workerStatus;
    private final MeterRegistry meterRegistry;
    private final MppGuardProperties properties;
    private final Clock clock;

    public DashboardQueryService(
            JdbcTemplate jdbcTemplate,
            WorkerStatus workerStatus,
            MeterRegistry meterRegistry,
            MppGuardProperties properties,
            Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.workerStatus = workerStatus;
        this.meterRegistry = meterRegistry;
        this.properties = properties;
        this.clock = clock;
    }

    public DashboardOverview overview() {
        Map<String, Long> byStatus = statusCounts();
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();

        long succeeded = byStatus.getOrDefault("SUCCEEDED", 0L);
        long failed = byStatus.getOrDefault("FAILED", 0L);

        long totalAttempts = count("SELECT count(*) FROM payment_operation_attempts");
        long retriedOperations = count("SELECT count(*) FROM payment_operations WHERE retry_count > 1");

        return new DashboardOverview(
                total,
                byStatus.getOrDefault("PENDING", 0L),
                byStatus.getOrDefault("PROCESSING", 0L),
                byStatus.getOrDefault("RETRY_SCHEDULED", 0L),
                succeeded,
                failed,
                byStatus.getOrDefault("UNKNOWN", 0L),
                byStatus.getOrDefault("REQUIRES_RECONCILIATION", 0L),
                ratio(succeeded, total),
                ratio(failed, total),
                ratio(succeeded, succeeded + failed),
                totalAttempts,
                retriedOperations);
    }

    public DashboardAnalytics analytics(int days) {
        int window = Math.clamp(days, 1, 90);

        List<DashboardAnalytics.CategoryCount> categories = jdbcTemplate.query("""
                        SELECT coalesce(failure_category, 'NONE') AS category, count(*) AS total
                        FROM payment_operations
                        GROUP BY 1
                        ORDER BY total DESC, category
                        """,
                (rs, rowNum) -> new DashboardAnalytics.CategoryCount(
                        rs.getString("category"), rs.getLong("total")));

        List<DashboardAnalytics.RetryBucket> retries = jdbcTemplate.query("""
                        SELECT retry_count AS attempts, count(*) AS total
                        FROM payment_operations
                        GROUP BY retry_count
                        ORDER BY retry_count
                        """,
                (rs, rowNum) -> new DashboardAnalytics.RetryBucket(
                        rs.getInt("attempts"), rs.getLong("total")));

        Map<String, Long> outcomes = new LinkedHashMap<>();
        jdbcTemplate.query("""
                        SELECT coalesce(outcome, 'IN_FLIGHT') AS outcome, count(*) AS total
                        FROM payment_operation_attempts
                        GROUP BY 1
                        ORDER BY total DESC, outcome
                        """,
                rs -> {
                    outcomes.put(rs.getString("outcome"), rs.getLong("total"));
                });

        return new DashboardAnalytics(
                statusCounts(),
                categories,
                retries,
                outcomes,
                trends(window),
                latency());
    }

    public DashboardHealth health() {
        String database = "UP";
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
        } catch (DataAccessException failure) {
            database = "DOWN";
        }

        Map<String, DashboardHealth.WorkerHealth> workers = new LinkedHashMap<>();
        Map<String, WorkerStatus.Snapshot> snapshots = workerStatus.snapshot();

        workers.put("retry", workerHealth(
                snapshots.get("retry"), properties.retry().worker().pollInterval()));
        workers.put("reconciliation", workerHealth(
                snapshots.get("reconciliation"), properties.reconciliation().worker().pollInterval()));
        workers.put("recovery", workerHealth(
                snapshots.get("recovery"), properties.recovery().interval()));

        boolean metricsAvailable = meterRegistry != null;
        return new DashboardHealth(
                "UP".equals(database) ? "UP" : "DEGRADED",
                database,
                "UP",
                metricsAvailable ? "UP" : "UNAVAILABLE",
                workers,
                clock.instant());
    }

    private Map<String, Long> statusCounts() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        jdbcTemplate.query("""
                        SELECT status, count(*) AS total
                        FROM payment_operations
                        GROUP BY status
                        ORDER BY status
                        """,
                rs -> {
                    byStatus.put(rs.getString("status"), rs.getLong("total"));
                });
        return byStatus;
    }

    private List<DashboardAnalytics.TrendPoint> trends(int days) {
        LocalDate today = LocalDate.now(clock);
        LocalDate first = today.minusDays(days - 1L);
        Instant from = first.atStartOfDay(ZoneOffset.UTC).toInstant();
        // JDBC has no Instant mapping; PostgreSQL needs a Timestamp parameter.
        java.sql.Timestamp fromTimestamp = java.sql.Timestamp.from(from);

        Map<LocalDate, DashboardAnalytics.TrendPoint> byDay = new TreeMap<>();
        jdbcTemplate.query("""
                        SELECT date_trunc('day', created_at AT TIME ZONE 'UTC')::date AS day,
                               count(*) AS total,
                               count(*) FILTER (WHERE status = 'SUCCEEDED') AS succeeded,
                               count(*) FILTER (WHERE status = 'FAILED') AS failed,
                               count(*) FILTER (WHERE status IN ('UNKNOWN', 'REQUIRES_RECONCILIATION')) AS ambiguous
                        FROM payment_operations
                        WHERE created_at >= ?
                        GROUP BY day
                        ORDER BY day
                        """,
                rs -> {
                    LocalDate day = rs.getDate("day").toLocalDate();
                    byDay.put(day, new DashboardAnalytics.TrendPoint(
                            day.toString(),
                            rs.getLong("total"),
                            rs.getLong("succeeded"),
                            rs.getLong("failed"),
                            rs.getLong("ambiguous")));
                },
                fromTimestamp);

        return first.datesUntil(today.plusDays(1))
                .map(day -> byDay.getOrDefault(day,
                        new DashboardAnalytics.TrendPoint(day.toString(), 0, 0, 0, 0)))
                .toList();
    }

    private DashboardAnalytics.LatencyStats latency() {
        return jdbcTemplate.query("""
                        SELECT count(*) AS samples,
                               coalesce(avg(latency_ms), 0) AS average_ms,
                               coalesce(percentile_cont(0.5) WITHIN GROUP (ORDER BY latency_ms), 0) AS p50,
                               coalesce(percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms), 0) AS p95,
                               coalesce(percentile_cont(0.99) WITHIN GROUP (ORDER BY latency_ms), 0) AS p99
                        FROM payment_operation_attempts
                        WHERE latency_ms IS NOT NULL
                        """,
                rs -> {
                    if (!rs.next()) {
                        return new DashboardAnalytics.LatencyStats(0, 0, 0, 0, 0);
                    }
                    return new DashboardAnalytics.LatencyStats(
                            rs.getLong("samples"),
                            round(rs.getDouble("average_ms")),
                            round(rs.getDouble("p50")),
                            round(rs.getDouble("p95")),
                            round(rs.getDouble("p99")));
                });
    }

    private DashboardHealth.WorkerHealth workerHealth(WorkerStatus.Snapshot snapshot, Duration expectedInterval) {
        if (snapshot == null || snapshot.lastRunAt() == null) {
            return new DashboardHealth.WorkerHealth("NOT_STARTED", null, 0, null);
        }
        String state;
        if (snapshot.lastFailureAt() != null && snapshot.lastFailureAt().isAfter(snapshot.lastRunAt())) {
            state = "FAILING";
        } else if (snapshot.lastRunAt().isBefore(clock.instant().minus(expectedInterval.multipliedBy(5)))) {
            state = "STALE";
        } else {
            state = "UP";
        }
        return new DashboardHealth.WorkerHealth(
                state, snapshot.lastRunAt(), snapshot.lastBatchSize(), snapshot.lastFailureAt());
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private double ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return round(numerator / (double) denominator);
    }

    private double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
