package com.mppguard.port;

/**
 * What a provider adapter is capable of.
 *
 * <p>The reliability engine must not assume capabilities a protocol does not
 * have. In particular, replaying a request is only safe when the provider
 * itself deduplicates on an idempotency key; otherwise a replay can create a
 * second payment.
 *
 * @param idempotentReplay   the provider honours a caller-supplied idempotency
 *                           key, so a replayed request cannot double-charge
 * @param reconciliationLookup the provider can be asked "what happened to this
 *                           reference?", which is what resolves UNKNOWN
 */
public record ProviderCapabilities(boolean idempotentReplay, boolean reconciliationLookup) {
}
