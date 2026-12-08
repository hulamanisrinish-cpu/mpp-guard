package com.mppguard.domain;

/** Who caused a state transition. Recorded on every transition event. */
public enum TransitionActor {
    CLIENT,
    ENGINE,
    RECONCILER,
    OPERATOR
}
