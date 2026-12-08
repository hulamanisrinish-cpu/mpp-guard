package com.mppguard.jobs;

import com.mppguard.application.RetryDispatchService;
import com.mppguard.observability.OperationMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** Polls for due retries. */
@Component
@ConditionalOnProperty(prefix = "mppguard.retry.worker", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class RetryJob {

    private static final Logger log = LoggerFactory.getLogger(RetryJob.class);

    private final RetryDispatchService dispatchService;
    private final OperationMetrics metrics;
    private final Clock clock;

    public RetryJob(RetryDispatchService dispatchService, OperationMetrics metrics, Clock clock) {
        this.dispatchService = dispatchService;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${mppguard.retry.worker.poll-interval:PT2S}")
    public void dispatch() {
        try {
            dispatchService.dispatchDue(clock.instant());
        } catch (RuntimeException failure) {
            // A scheduler task that throws is silently cancelled by Spring, so
            // every tick is isolated here.
            metrics.workerFailure("retry-tick");
            log.error("Retry sweep failed", failure);
        }
    }
}
