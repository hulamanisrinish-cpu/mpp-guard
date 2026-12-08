package com.mppguard.domain;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Lifecycle of a payment operation.
 *
 * <p>The transition graph is the single source of truth for legal movement
 * between states. It is deliberately independent of JPA and Spring so that it
 * can be reasoned about, and tested, without a database.
 *
 * <p>Two rules matter more than the rest:
 * <ul>
 *   <li>{@link #SUCCEEDED} and {@link #FAILED} are terminal and never leave.</li>
 *   <li>An ambiguous provider outcome resolves to {@link #UNKNOWN}, never to
 *       {@link #FAILED}. A timeout is not proof of failure.</li>
 * </ul>
 *
 * <p>{@link #RETRY_SCHEDULED} is the durable waiting state between attempts. It
 * is distinct from {@link #PENDING} (never attempted) and from
 * {@link #PROCESSING} (a provider call may be in flight right now). Keeping it
 * distinct is what lets the retry worker find work without guessing, and lets an
 * operator tell "waiting to retry" apart from "stuck".
 */
public enum OperationStatus {

    PENDING,
    PROCESSING,
    RETRY_SCHEDULED,
    SUCCEEDED,
    FAILED,
    UNKNOWN,
    REQUIRES_RECONCILIATION;

    private static final Map<OperationStatus, Set<OperationStatus>> ALLOWED;

    static {
        Map<OperationStatus, Set<OperationStatus>> allowed = new EnumMap<>(OperationStatus.class);
        allowed.put(PENDING, EnumSet.of(PROCESSING, FAILED, UNKNOWN));
        allowed.put(PROCESSING, EnumSet.of(
                SUCCEEDED, FAILED, UNKNOWN, RETRY_SCHEDULED, REQUIRES_RECONCILIATION));
        allowed.put(RETRY_SCHEDULED, EnumSet.of(PROCESSING, FAILED, UNKNOWN));
        allowed.put(UNKNOWN, EnumSet.of(SUCCEEDED, FAILED, REQUIRES_RECONCILIATION, PROCESSING));
        allowed.put(REQUIRES_RECONCILIATION, EnumSet.of(SUCCEEDED, FAILED, PROCESSING));
        allowed.put(SUCCEEDED, EnumSet.noneOf(OperationStatus.class));
        allowed.put(FAILED, EnumSet.noneOf(OperationStatus.class));
        ALLOWED = Collections.unmodifiableMap(allowed);
    }

    /** True for states an operation can never leave. */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED;
    }

    /** True while an automated worker may still change the state. */
    public boolean isAwaitingAutomation() {
        return this == PENDING || this == PROCESSING || this == RETRY_SCHEDULED || this == UNKNOWN;
    }

    public boolean canTransitionTo(OperationStatus target) {
        return target != null && ALLOWED.get(this).contains(target);
    }

    public Set<OperationStatus> allowedTransitions() {
        return ALLOWED.get(this);
    }

    /**
     * @throws InvalidOperationTransitionException when the move is not permitted
     */
    public void requireTransitionTo(OperationStatus target) {
        if (!canTransitionTo(target)) {
            throw new InvalidOperationTransitionException(this, target);
        }
    }
}
