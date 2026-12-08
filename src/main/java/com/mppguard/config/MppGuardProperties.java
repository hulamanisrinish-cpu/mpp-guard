package com.mppguard.config;

import com.mppguard.domain.RetryPolicy;
import com.mppguard.simulation.ReconciliationVerdict;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Application configuration.
 *
 * <p>Defaults are safe for local development and are overridable through
 * environment variables documented in {@code .env.example}.
 */
@ConfigurationProperties(prefix = "mppguard")
public record MppGuardProperties(
        @DefaultValue Idempotency idempotency,
        @DefaultValue Mpp mpp,
        @DefaultValue Retry retry,
        @DefaultValue Reconciliation reconciliation,
        @DefaultValue Recovery recovery,
        @DefaultValue Simulation simulation) {

    /**
     * @param retention      how long a key prevents duplicate execution
     * @param purgeEnabled   whether the background retention job runs
     * @param purgeInterval  delay between retention runs (ISO-8601 duration)
     * @param purgeBatchSize maximum records examined per batch
     */
    public record Idempotency(
            @DefaultValue("24h") Duration retention,
            @DefaultValue("false") boolean purgeEnabled,
            @DefaultValue("PT10M") Duration purgeInterval,
            @DefaultValue("500") int purgeBatchSize) {

        public Idempotency {
            if (retention == null || retention.isNegative() || retention.isZero()) {
                throw new IllegalArgumentException("mppguard.idempotency.retention must be a positive duration");
            }
            if (purgeBatchSize <= 0) {
                throw new IllegalArgumentException("mppguard.idempotency.purge-batch-size must be positive");
            }
        }
    }

    /**
     * @param enabled MPP support is unverified; enabling it intentionally fails
     *                startup rather than pretending to support the protocol
     */
    public record Mpp(@DefaultValue("false") boolean enabled) {
    }

    /**
     * @param maxAttempts  total provider attempts per operation, including the first
     * @param initialDelay backoff base; attempt n waits initialDelay * 2^(n-1)
     * @param maxDelay     upper bound on any single backoff delay
     * @param jitterFactor symmetric jitter as a fraction of the delay (0.2 = ±20%)
     * @param deadline     hard wall-clock budget for the whole retry sequence
     * @param worker       background dispatch settings
     */
    public record Retry(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("5") int maxAttempts,
            @DefaultValue("2s") Duration initialDelay,
            @DefaultValue("5m") Duration maxDelay,
            @DefaultValue("0.2") double jitterFactor,
            @DefaultValue("30m") Duration deadline,
            @DefaultValue Worker worker) {

        public Retry {
            if (maxAttempts < 1) {
                throw new IllegalArgumentException("mppguard.retry.max-attempts must be at least 1");
            }
            if (jitterFactor < 0 || jitterFactor > 1) {
                throw new IllegalArgumentException("mppguard.retry.jitter-factor must be between 0 and 1");
            }
        }

        public RetryPolicy toPolicy() {
            return new RetryPolicy(enabled, maxAttempts, initialDelay, maxDelay, jitterFactor, deadline);
        }

        public record Worker(
                @DefaultValue("true") boolean enabled,
                @DefaultValue("PT2S") Duration pollInterval,
                @DefaultValue("20") int batchSize) {
        }
    }

    /**
     * @param maxAttempts   automated looks before an operation needs an operator
     * @param interval      minimum gap between automated looks at the same operation
     * @param batchSize     maximum operations examined per sweep
     * @param worker        background scheduling settings
     */
    public record Reconciliation(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("PT1M") Duration interval,
            @DefaultValue("50") int batchSize,
            @DefaultValue Worker worker) {

        public record Worker(
                @DefaultValue("true") boolean enabled,
                @DefaultValue("PT15S") Duration pollInterval) {
        }
    }

    /**
     * @param staleProcessingTimeout how long a PROCESSING operation may go
     *                               untouched before its lease is treated as lost
     */
    public record Recovery(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("PT1M") Duration interval,
            @DefaultValue("PT5M") Duration staleProcessingTimeout,
            @DefaultValue("50") int batchSize) {
    }

    /**
     * @param enabled             whether non-success scenarios may be requested
     * @param slowResponseDelay   artificial delay for {@code SLOW_RESPONSE}
     * @param reconciliationVerdict what the simulated provider answers when asked
     *                              to reconcile an unknown operation
     */
    public record Simulation(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("PT0.5S") Duration slowResponseDelay,
            @DefaultValue("CONFIRMED_SUCCESS") ReconciliationVerdict reconciliationVerdict) {
    }
}
