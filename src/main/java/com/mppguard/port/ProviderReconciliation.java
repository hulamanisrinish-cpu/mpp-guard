package com.mppguard.port;

/**
 * The answer to "what actually happened to this payment?".
 *
 * <p>Three cases, and no fourth. A provider that cannot answer must say so with
 * {@link StillUnknown}; "unknown" is a legitimate, safe answer. Reporting an
 * unknown as a failure would invite a second payment.
 */
public sealed interface ProviderReconciliation
        permits ProviderReconciliation.ConfirmedSuccess,
        ProviderReconciliation.ConfirmedFailure,
        ProviderReconciliation.StillUnknown {

    record ConfirmedSuccess(String providerReference) implements ProviderReconciliation {
    }

    record ConfirmedFailure(String reason) implements ProviderReconciliation {
    }

    record StillUnknown(String reason) implements ProviderReconciliation {
    }
}
