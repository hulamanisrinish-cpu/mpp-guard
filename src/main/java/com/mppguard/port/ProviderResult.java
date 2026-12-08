package com.mppguard.port;

/**
 * The result of one provider call.
 *
 * <p>This is a sealed hierarchy on purpose. Modelling "we do not know" as its
 * own case makes it impossible to accidentally treat a timeout as a failure:
 * there is no boolean to misread, and every consumer must handle
 * {@link Uncertain} explicitly.
 */
public sealed interface ProviderResult
        permits ProviderResult.Approved, ProviderResult.Declined, ProviderResult.RateLimited,
        ProviderResult.Transient, ProviderResult.Uncertain {

    /** The provider accepted and applied the payment. */
    record Approved(String providerReference) implements ProviderResult {
    }

    /** The provider definitively refused. Never retry this request unchanged. */
    record Declined(String code, String message) implements ProviderResult {
    }

    /**
     * The provider refused to process the request right now but nothing was
     * applied. Retryable after at least {@code retryAfterSeconds}.
     */
    record RateLimited(int retryAfterSeconds, String message) implements ProviderResult {
    }

    /** A retryable failure that provably produced no payment side effect. */
    record Transient(String code, String message) implements ProviderResult {
    }

    /**
     * The outcome is unknown: timeout, connection reset mid-response, unreadable
     * reply. The money may or may not have moved. Never treat this as a failure
     * and never retry it blindly — reconcile first.
     */
    record Uncertain(String reason) implements ProviderResult {
    }
}
