package com.mppguard.jobs;

import com.mppguard.application.StaleOperationRecoveryService;
import com.mppguard.observability.OperationMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** Polls for operations whose worker lease expired. */
@Component
@ConditionalOnProperty(prefix = "mppguard.recovery", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class StaleOperationRecoveryJob {

    private static final Logger log = LoggerFactory.getLogger(StaleOperationRecoveryJob.class);

    private final StaleOperationRecoveryService recoveryService;
    private final OperationMetrics metrics;
    private final Clock clock;

    public StaleOperationRecoveryJob(
            StaleOperationRecoveryService recoveryService, OperationMetrics metrics, Clock clock) {
        this.recoveryService = recoveryService;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${mppguard.recovery.interval:PT1M}")
    public void recover() {
        try {
            recoveryService.recoverAbandoned(clock.instant());
        } catch (RuntimeException failure) {
            metrics.workerFailure("recovery-tick");
            log.error("Lease recovery sweep failed", failure);
        }
    }
}
