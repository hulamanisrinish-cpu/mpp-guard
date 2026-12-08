package com.mppguard.domain.exception;

import java.util.UUID;

/** The original request with this key is still executing. */
public class IdempotencyRequestInProgressException extends RuntimeException {

    private final UUID operationId;

    public IdempotencyRequestInProgressException(UUID operationId) {
        super("A request with this Idempotency-Key is still in progress (operation "
                + operationId + "). Retry after the indicated delay.");
        this.operationId = operationId;
    }

    public UUID getOperationId() {
        return operationId;
    }
}
