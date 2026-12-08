package com.mppguard.dashboard;

import java.util.List;
import java.util.Map;

/**
 * Aggregated reliability analytics, computed by the database rather than by
 * shipping the operation table to a browser.
 *
 * @param statusDistribution current operation count per lifecycle state
 * @param failureCategories  operations per failure category ({@code NONE} on success)
 * @param retryDistribution  operations per recorded attempt count
 * @param providerOutcomes   attempt count per provider outcome ({@code IN_FLIGHT} while open)
 * @param trends             per-day creation and outcome counts for the requested window
 * @param latency            provider attempt latency percentiles
 */
public record DashboardAnalytics(
        Map<String, Long> statusDistribution,
        List<CategoryCount> failureCategories,
        List<RetryBucket> retryDistribution,
        Map<String, Long> providerOutcomes,
        List<TrendPoint> trends,
        LatencyStats latency) {

    public record CategoryCount(String category, long count) {
    }

    public record RetryBucket(int attempts, long count) {
    }

    public record TrendPoint(String date, long total, long succeeded, long failed, long ambiguous) {
    }

    public record LatencyStats(long samples, double averageMs, double p50Ms, double p95Ms, double p99Ms) {
    }
}
