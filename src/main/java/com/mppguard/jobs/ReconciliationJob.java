package com.mppguard.jobs;

import com.mppguard.application.ReconciliationService;
import com.mppguard.observability.OperationMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** Polls for ambiguous operations that are due another provider lookup. */
@Component
@ConditionalOnProperty(prefix = "mppguard.reconciliation.worker", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class ReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

    private final ReconciliationService reconciliationService;
    private final OperationMetrics metrics;
    private final Clock clock;

    public ReconciliationJob(
            ReconciliationService reconciliationService, OperationMetrics metrics, Clock clock) {
        this.reconciliationService = reconciliationService;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${mppguard.reconciliation.worker.poll-interval:PT15S}")
    public void reconcile() {
        try {
            reconciliationService.reconcileDue(clock.instant());
        } catch (RuntimeException failure) {
            metrics.workerFailure("reconciliation-tick");
            log.error("Reconciliation sweep failed", failure);
        }
    }
}
