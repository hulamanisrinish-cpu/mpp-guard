package com.mppguard.domain.exception;

import com.mppguard.domain.OperationStatus;

import java.util.UUID;

/** Thrown when reconciliation is requested for an operation that is not ambiguous. */
public class InvalidReconciliationStateException extends RuntimeException {

    public InvalidReconciliationStateException(UUID operationId, OperationStatus status) {
        super("Operation " + operationId + " is " + status
                + " and cannot be reconciled; only UNKNOWN or REQUIRES_RECONCILIATION operations can");
    }
}
