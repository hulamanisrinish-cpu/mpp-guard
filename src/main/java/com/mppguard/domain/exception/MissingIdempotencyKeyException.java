package com.mppguard.domain.exception;

/** No {@code Idempotency-Key} header was supplied on a request that requires one. */
public class MissingIdempotencyKeyException extends RuntimeException {

    public MissingIdempotencyKeyException() {
        super("The Idempotency-Key header is required for this request.");
    }
}
