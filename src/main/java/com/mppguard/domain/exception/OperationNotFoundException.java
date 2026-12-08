package com.mppguard.domain.exception;

import java.util.UUID;

/** No operation exists with the requested identifier. */
public class OperationNotFoundException extends RuntimeException {

    public OperationNotFoundException(UUID operationId) {
        super("Payment operation " + operationId + " was not found.");
    }
}
