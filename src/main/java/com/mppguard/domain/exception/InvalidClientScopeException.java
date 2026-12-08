package com.mppguard.domain.exception;

/** The caller scope used to partition idempotency keys is malformed. */
public class InvalidClientScopeException extends RuntimeException {

    public InvalidClientScopeException(String scope) {
        super("Invalid client scope '" + scope
                + "': must be 1-100 characters of letters, digits, dot, underscore, colon or hyphen.");
    }
}
