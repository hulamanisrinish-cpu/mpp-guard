package com.mppguard.application;

import com.mppguard.port.PaymentProviderAdapter;

import java.util.UUID;

/** Everything an in-flight attempt needs after its dispatch transaction commits. */
public record AttemptStart(
        UUID operationId,
        UUID attemptId,
        int attemptNumber,
        String protocol,
        long amount,
        String currency,
        String providerIdempotencyKey,
        String simulationScenario,
        PaymentProviderAdapter adapter) {
}
