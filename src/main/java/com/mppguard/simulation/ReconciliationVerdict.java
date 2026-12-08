package com.mppguard.simulation;

/**
 * What the simulated provider reports when asked to reconcile.
 *
 * <p>Configurable so the reconciliation flow can be demonstrated in all three
 * of its real outcomes without pretending the provider is omniscient.
 */
public enum ReconciliationVerdict {
    CONFIRMED_SUCCESS,
    CONFIRMED_FAILURE,
    STILL_UNKNOWN
}
