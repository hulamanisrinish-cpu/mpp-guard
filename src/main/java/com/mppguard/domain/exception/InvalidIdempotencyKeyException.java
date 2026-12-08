package com.mppguard.domain.exception;

/** A supplied {@code Idempotency-Key} header is structurally invalid. */
public class InvalidIdempotencyKeyException extends RuntimeException {

    public InvalidIdempotencyKeyException(String reason) {
        super("Invalid Idempotency-Key: " + reason);
    }
}
