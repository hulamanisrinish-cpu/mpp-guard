package com.mppguard.port;

import java.util.UUID;

/**
 * A single attempt to move money.
 *
 * @param providerIdempotencyKey stable per operation, so that any replay is
 *                               deduplicated by a provider that supports it
 * @param operationId            MPP Guard's own identifier, useful for tracing
 */
public record ProviderRequest(
        String providerIdempotencyKey,
        UUID operationId,
        long amount,
        String currency,
        String protocol) {
}
