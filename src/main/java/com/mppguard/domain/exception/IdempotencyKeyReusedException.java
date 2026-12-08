package com.mppguard.domain.exception;

/**
 * The key was already used with a different request fingerprint.
 *
 * <p>Carries a short prefix of the stored fingerprint only — enough to debug,
 * never enough to leak the original payment payload.
 */
public class IdempotencyKeyReusedException extends RuntimeException {

    private final String idempotencyKey;
    private final String storedFingerprintPrefix;

    public IdempotencyKeyReusedException(String idempotencyKey, String storedFingerprint) {
        super("Idempotency-Key '" + idempotencyKey
                + "' was already used with a different request payload"
                + " (stored fingerprint: " + fingerprintPrefix(storedFingerprint) + ").");
        this.idempotencyKey = idempotencyKey;
        this.storedFingerprintPrefix = fingerprintPrefix(storedFingerprint);
    }

    private static String fingerprintPrefix(String fingerprint) {
        if (fingerprint == null) {
            return "unknown";
        }
        return fingerprint.length() <= 12 ? fingerprint : fingerprint.substring(0, 12) + "...";
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getStoredFingerprintPrefix() {
        return storedFingerprintPrefix;
    }
}
