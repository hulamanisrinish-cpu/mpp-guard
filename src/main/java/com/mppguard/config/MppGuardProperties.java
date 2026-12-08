package com.mppguard.config;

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
        @DefaultValue Mpp mpp) {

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
}
