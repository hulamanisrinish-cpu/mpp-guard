package com.mppguard.domain;

/**
 * Why an attempt failed, and — critically — whether retrying is safe.
 *
 * <p>{@link #isRetryable()} is the safety gate the reliability engine consults
 * before issuing any second call to a provider. Only failures that are known
 * <em>not</em> to have produced a payment side effect are retryable.
 */
public enum FailureCategory {

    /** Provider definitively refused the payment (for example a declined card). */
    DETERMINISTIC_DECLINE(false),

    /** Provider rejected a malformed request. Retrying the same body cannot help. */
    VALIDATION_REJECTED(false),

    /** Credentials or configuration are wrong. Requires a human. */
    AUTH_OR_CONFIG(false),

    /** Provider signalled back-pressure. Safe to retry after the indicated delay. */
    RATE_LIMITED(true),

    /** Transport failed before the request could reach the provider. No side effect. */
    TRANSIENT_PRE_SEND(true),

    /**
     * The outcome cannot be determined: a read timeout, a connection dropped
     * mid-response, an unreadable provider error. Never retried blindly —
     * reconciliation decides first.
     */
    AMBIGUOUS(false),

    /**
     * Reconciliation proved the payment was never settled. Terminal and not
     * retryable by the engine: a human decides whether to submit a new payment.
     */
    CONFIRMED_NOT_SETTLED(false);

    private final boolean retryable;

    FailureCategory(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public boolean isAmbiguous() {
        return this == AMBIGUOUS;
    }
}
