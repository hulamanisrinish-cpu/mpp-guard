package com.mppguard.application;

import com.mppguard.port.PaymentProviderAdapter;

import java.util.UUID;

/** Snapshot taken when an attempt begins, carried across the provider call. */
public record AttemptStart(
        UUID operationId,
        UUID attemptId,
        String protocol,
        long amount,
        String currency,
        String providerIdempotencyKey,
        PaymentProviderAdapter adapter) {
}
