package com.mppguard.domain;

/** Thrown when a lifecycle move is not permitted by {@link OperationStatus}. */
public class InvalidOperationTransitionException extends RuntimeException {

    private final OperationStatus from;
    private final OperationStatus to;

    public InvalidOperationTransitionException(OperationStatus from, OperationStatus to) {
        super("Illegal operation transition: " + from + " -> " + to
                + " (allowed from " + from + ": " + from.allowedTransitions() + ")");
        this.from = from;
        this.to = to;
    }

    public OperationStatus getFrom() {
        return from;
    }

    public OperationStatus getTo() {
        return to;
    }
}
