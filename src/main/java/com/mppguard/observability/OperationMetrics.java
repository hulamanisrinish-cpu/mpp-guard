package com.mppguard.observability;

import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.ReconciliationOutcome;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Operational metrics for payment behaviour.
 *
 * <p>Deliberately low-cardinality: status, failure category, protocol and
 * outcome are bounded vocabularies. Operation ids, keys and references are never
 * used as tags, because unbounded tags destroy a metrics backend.
 */
@Component
public class OperationMetrics {

    public static final String IDEMPOTENCY_REQUESTS = "mppguard.idempotency.requests";
    public static final String PROVIDER_ATTEMPTS = "mppguard.provider.attempts";
    public static final String PROVIDER_LATENCY = "mppguard.provider.attempt.duration";
    public static final String RECONCILIATIONS = "mppguard.reconciliation.attempts";
    public static final String WORKER_FAILURES = "mppguard.worker.failures";

    private final MeterRegistry registry;

    public OperationMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void operationCreated(String protocol) {
        registry.counter("mppguard.operations.created", "protocol", protocol).increment();
    }

    public void operationResolved(OperationStatus status, FailureCategory failureCategory) {
        String category = failureCategory == null ? "none" : failureCategory.name();
        registry.counter("mppguard.operations.outcome",
                "status", status.name(),
                "failure_category", category).increment();
    }

    public void idempotencyRequest(String result) {
        Counter.builder(IDEMPOTENCY_REQUESTS)
                .tag("result", result)
                .register(registry)
                .increment();
    }

    public void attemptCompleted(String protocol, OperationStatus status, int latencyMs) {
        registry.counter(PROVIDER_ATTEMPTS,
                "protocol", protocol,
                "status", status.name()).increment();
        Timer.builder(PROVIDER_LATENCY)
                .tag("protocol", protocol)
                .tag("status", status.name())
                .register(registry)
                .record(Duration.ofMillis(Math.max(0, latencyMs)));
    }

    public void retryScheduled(FailureCategory category) {
        registry.counter("mppguard.retries.scheduled",
                "category", category == null ? "none" : category.name()).increment();
    }

    public void retryExhausted(FailureCategory category, boolean deadlineExceeded) {
        registry.counter("mppguard.retries.exhausted",
                "category", category == null ? "none" : category.name(),
                "reason", deadlineExceeded ? "deadline" : "attempts").increment();
    }

    public void reconciliation(ReconciliationOutcome outcome) {
        registry.counter(RECONCILIATIONS, "outcome", outcome.name()).increment();
    }

    public void workerFailure(String worker) {
        registry.counter(WORKER_FAILURES, "worker", worker).increment();
    }
}
