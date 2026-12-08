package com.mppguard.domain;

/** Outcome of a single provider attempt, recorded on the attempt row. */
public enum AttemptOutcome {
    APPROVED,
    DECLINED,
    TRANSIENT_FAILURE,
    UNCERTAIN
}
