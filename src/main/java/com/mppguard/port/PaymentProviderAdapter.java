package com.mppguard.port;

/**
 * Protocol-specific payment behaviour, isolated from the reliability engine.
 *
 * <p>Everything MPP-, x402- or rail-specific lives behind this interface. The
 * core engine sees only amounts, idempotency keys and the
 * {@link ProviderResult} cases, so adding a protocol never changes retry or
 * reconciliation logic.
 *
 * <p>An adapter is responsible for classifying transport- and protocol-level
 * failures honestly. Reporting an ambiguous outcome as {@link ProviderResult.Declined}
 * is a safety defect, not a style issue.
 */
public interface PaymentProviderAdapter {

    /** Stable identifier persisted on the operation, for example {@code simulated}. */
    String protocolId();

    ProviderCapabilities capabilities();

    ProviderResult authorize(ProviderRequest request);

    /**
     * Asks the provider what happened to an earlier attempt.
     *
     * <p>The default is deliberately the safe answer: an adapter that has not
     * implemented lookups cannot resolve ambiguity, so the operation stays
     * unknown and eventually needs an operator. Returning a guess here would be
     * worse than admitting ignorance.
     */
    default ProviderReconciliation reconcile(ProviderRequest request) {
        return new ProviderReconciliation.StillUnknown(
                "Protocol '" + protocolId() + "' has no reconciliation lookup");
    }
}
