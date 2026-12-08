package com.mppguard.domain;

/** Who asked the provider what actually happened. */
public enum ReconciliationTrigger {
    AUTOMATED,
    MANUAL;

    public TransitionActor actor() {
        return this == AUTOMATED ? TransitionActor.RECONCILER : TransitionActor.OPERATOR;
    }
}
