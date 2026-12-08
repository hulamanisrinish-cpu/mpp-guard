package com.mppguard.port;

/**
 * Protocol-specific payment behaviour, isolated from the reliability engine.
 *
 * <p>Everything MPP-, x402- or rail-specific lives behind this interface. The
 * core engine sees only amounts, idempotency keys and the four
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
}
