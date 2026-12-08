package com.mppguard.domain.exception;

/** Thrown when a protocol cannot answer "what happened to this payment?". */
public class UnsupportedReconciliationException extends RuntimeException {

    public UnsupportedReconciliationException(String protocol) {
        super("Protocol '" + protocol + "' does not support reconciliation lookups");
    }
}
