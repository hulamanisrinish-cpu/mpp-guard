package com.mppguard.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class RetryPolicyTest {

    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");

    private final RetryPolicy policy = new RetryPolicy(
            true, 4, Duration.ofSeconds(2), Duration.ofSeconds(10), 0.2, Duration.ofMinutes(30));

    @Test
    @DisplayName("Only retryable categories may be retried")
    void retryabilityIsGatedByCategory() {
        Instant now = CREATED.plusSeconds(1);

        assertThat(policy.canRetry(1, FailureCategory.TRANSIENT_PRE_SEND, CREATED, now)).isTrue();
        assertThat(policy.canRetry(1, FailureCategory.RATE_LIMITED, CREATED, now)).isTrue();
        assertThat(policy.canRetry(1, FailureCategory.AMBIGUOUS, CREATED, now)).isFalse();
        assertThat(policy.canRetry(1, FailureCategory.DETERMINISTIC_DECLINE, CREATED, now)).isFalse();
        assertThat(policy.canRetry(1, null, CREATED, now)).isFalse();
    }

    @Test
    @DisplayName("The attempt budget is a hard stop")
    void stopsAtMaxAttempts() {
        Instant now = CREATED.plusSeconds(1);

        assertThat(policy.canRetry(3, FailureCategory.TRANSIENT_PRE_SEND, CREATED, now)).isTrue();
        assertThat(policy.canRetry(4, FailureCategory.TRANSIENT_PRE_SEND, CREATED, now)).isFalse();
        assertThat(policy.canRetry(9, FailureCategory.TRANSIENT_PRE_SEND, CREATED, now)).isFalse();
    }

    @Test
    @DisplayName("The operation deadline is a hard stop independent of attempts")
    void stopsAtDeadline() {
        Instant afterDeadline = CREATED.plus(Duration.ofMinutes(31));
        assertThat(policy.canRetry(1, FailureCategory.TRANSIENT_PRE_SEND, CREATED, afterDeadline)).isFalse();
        assertThat(policy.deadlineExceeded(CREATED, afterDeadline)).isTrue();
    }

    @Test
    @DisplayName("A disabled policy never retries")
    void disabledPolicyNeverRetries() {
        RetryPolicy disabled = new RetryPolicy(
                false, 4, Duration.ofSeconds(2), Duration.ofSeconds(10), 0.2, Duration.ofMinutes(30));
        assertThat(disabled.canRetry(1, FailureCategory.TRANSIENT_PRE_SEND, CREATED, CREATED)).isFalse();
    }

    @Test
    @DisplayName("Backoff grows exponentially and is capped by maxDelay")
    void backoffIsExponentialAndCapped() {
        // randomUnit 0.5 is the neutral midpoint: no jitter offset.
        assertThat(policy.delayFor(1, 0.5)).isEqualTo(Duration.ofSeconds(2));
        assertThat(policy.delayFor(2, 0.5)).isEqualTo(Duration.ofSeconds(4));
        assertThat(policy.delayFor(3, 0.5)).isEqualTo(Duration.ofSeconds(8));
        assertThat(policy.delayFor(4, 0.5)).isEqualTo(Duration.ofSeconds(10));
        assertThat(policy.delayFor(20, 0.5)).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("Jitter stays within the configured band")
    void jitterStaysWithinBand() {
        Duration low = policy.delayFor(1, 0.0);
        Duration high = policy.delayFor(1, 0.999);

        assertThat(low).isEqualTo(Duration.ofMillis(1600));
        assertThat(high).isBetween(Duration.ofMillis(2399), Duration.ofMillis(2400));
    }

    @Test
    @DisplayName("Invalid configuration is rejected at construction")
    void invalidConfigurationIsRejected() {
        assertThat(org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new RetryPolicy(true, 0, Duration.ofSeconds(1), Duration.ofSeconds(2), 0.1,
                        Duration.ofMinutes(1)))).hasMessageContaining("maxAttempts");
    }
}
