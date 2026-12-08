package com.mppguard.observability;

import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Operational counters for payment behaviour.
 *
 * <p>Deliberately low-cardinality: status, failure category and protocol are
 * bounded vocabularies. Operation ids, keys and references are never used as
 * tags, because unbounded tags destroy a metrics backend.
 */
@Component
public class OperationMetrics {

    public static final String IDEMPOTENCY_REQUESTS = "mppguard.idempotency.requests";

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
}
