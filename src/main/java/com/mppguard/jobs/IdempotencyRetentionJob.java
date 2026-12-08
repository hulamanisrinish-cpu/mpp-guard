package com.mppguard.jobs;

import com.mppguard.application.IdempotencyRetentionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic retention sweep.
 *
 * <p>Disabled in tests and overridable in local runs; the service it delegates to
 * is exercised directly by tests so the retention rule is verified without
 * waiting on a scheduler.
 */
@Component
@ConditionalOnProperty(prefix = "mppguard.idempotency", name = "purge-enabled", havingValue = "true")
public class IdempotencyRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyRetentionJob.class);

    private final IdempotencyRetentionService retentionService;

    public IdempotencyRetentionJob(IdempotencyRetentionService retentionService) {
        this.retentionService = retentionService;
    }

    @Scheduled(fixedDelayString = "${mppguard.idempotency.purge-interval:PT10M}",
            initialDelayString = "${mppguard.idempotency.purge-interval:PT10M}")
    public void purge() {
        try {
            retentionService.purgeExpired();
        } catch (RuntimeException failure) {
            // A failed sweep must never kill the scheduler; it retries next tick.
            log.error("Idempotency retention sweep failed", failure);
        }
    }
}
