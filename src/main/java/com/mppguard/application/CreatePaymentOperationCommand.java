package com.mppguard.application;

import com.mppguard.domain.IdempotencyKey;

/**
 * A validated request to create a payment operation.
 *
 * <p>Distinct from the HTTP DTO so that non-HTTP entry points can reuse the same
 * use case without depending on Jackson or Spring MVC.
 */
public record CreatePaymentOperationCommand(
        long amount,
        String currency,
        String protocol,
        IdempotencyKey idempotencyKey,
        String clientScope) {
}
