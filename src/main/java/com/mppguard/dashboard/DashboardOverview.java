package com.mppguard.dashboard;

/**
 * Headline counters for the overview screen.
 *
 * <p>All rates are fractions in {@code [0, 1]} computed from persisted
 * operations; nothing is estimated.
 *
 * @param successRate         succeeded / all operations
 * @param failureRate         failed / all operations
 * @param resolvedSuccessRate succeeded / (succeeded + failed); ignores operations
 *                            still awaiting automation, so it is not diluted by work in flight
 */
public record DashboardOverview(
        long totalOperations,
        long pending,
        long processing,
        long retryScheduled,
        long succeeded,
        long failed,
        long unknown,
        long requiresReconciliation,
        double successRate,
        double failureRate,
        double resolvedSuccessRate,
        long totalAttempts,
        long retriedOperations) {
}
