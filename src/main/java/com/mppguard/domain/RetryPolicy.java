package com.mppguard.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Decides whether another provider attempt is allowed, and when it should run.
 *
 * <p>Pure domain code: no Spring, no database, no clock. That makes the two
 * rules that matter testable in isolation:
 *
 * <ul>
 *   <li><strong>Safety first.</strong> A category is retryable only when it
 *       provably produced no payment side effect. {@link FailureCategory#AMBIGUOUS}
 *       is never retryable, so a timeout can never be re-sent blindly.</li>
 *   <li><strong>Bounded effort.</strong> Retries stop at {@code maxAttempts} or at
 *       the operation deadline, whichever comes first.</li>
 * </ul>
 *
 * <p>Backoff is exponential with symmetric jitter: without jitter, every client
 * that failed at the same moment retries at the same moment. Jitter spreads the
 * herd. The delay is capped by {@code maxDelay} so a long retry chain cannot
 * schedule an attempt days away.
 */
public record RetryPolicy(
        boolean enabled,
        int maxAttempts,
        Duration initialDelay,
        Duration maxDelay,
        double jitterFactor,
        Duration deadline) {

    public RetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        if (initialDelay == null || initialDelay.isNegative()) {
            throw new IllegalArgumentException("initialDelay must not be negative");
        }
        if (maxDelay == null || maxDelay.compareTo(initialDelay) < 0) {
            throw new IllegalArgumentException("maxDelay must be greater than or equal to initialDelay");
        }
        if (jitterFactor < 0 || jitterFactor > 1) {
            throw new IllegalArgumentException("jitterFactor must be between 0 and 1");
        }
        if (deadline == null || deadline.isNegative() || deadline.isZero()) {
            throw new IllegalArgumentException("deadline must be a positive duration");
        }
    }

    public static RetryPolicy defaults() {
        return new RetryPolicy(true, 5, Duration.ofSeconds(2), Duration.ofMinutes(5), 0.2, Duration.ofMinutes(30));
    }

    /**
     * @param attemptsMade attempts already recorded, including the one that just failed
     * @param category     why the last attempt failed; null means "no failure"
     */
    public boolean canRetry(int attemptsMade, FailureCategory category, Instant createdAt, Instant now) {
        if (!enabled || category == null || !category.isRetryable()) {
            return false;
        }
        if (attemptsMade < 1 || attemptsMade >= maxAttempts) {
            return false;
        }
        return !deadlineExceeded(createdAt, now);
    }

    public boolean deadlineExceeded(Instant createdAt, Instant now) {
        return !now.isBefore(createdAt.plus(deadline));
    }

    /** Delay before the next attempt, using production jitter. */
    public Duration delayFor(int attemptsMade) {
        return delayFor(attemptsMade, ThreadLocalRandom.current().nextDouble());
    }

    /**
     * Deterministic variant for tests.
     *
     * @param randomUnit a value in {@code [0, 1)} used as the jitter source
     */
    public Duration delayFor(int attemptsMade, double randomUnit) {
        int exponent = Math.max(0, attemptsMade - 1);
        double baseMillis = initialDelay.toMillis() * Math.pow(2, exponent);
        double capped = Math.min(baseMillis, maxDelay.toMillis());
        double jitter = 1.0 + jitterFactor * ((randomUnit * 2.0) - 1.0);
        long millis = Math.max(0L, Math.round(capped * jitter));
        return Duration.ofMillis(millis);
    }
}
