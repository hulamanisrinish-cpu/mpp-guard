package com.mppguard.api.error;

import org.springframework.http.HttpStatus;

/** Stable machine-readable error codes. Clients branch on these, not on messages. */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST),
    MISSING_IDEMPOTENCY_KEY(HttpStatus.BAD_REQUEST),
    INVALID_IDEMPOTENCY_KEY(HttpStatus.BAD_REQUEST),
    INVALID_CLIENT_SCOPE(HttpStatus.BAD_REQUEST),
    UNSUPPORTED_PROTOCOL(HttpStatus.BAD_REQUEST),
    INVALID_SIMULATION_SCENARIO(HttpStatus.BAD_REQUEST),
    OPERATION_NOT_FOUND(HttpStatus.NOT_FOUND),
    IDEMPOTENCY_REQUEST_IN_PROGRESS(HttpStatus.CONFLICT),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT),
    RECONCILIATION_NOT_ALLOWED(HttpStatus.CONFLICT),
    RECONCILIATION_UNSUPPORTED(HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_ENTITY),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
