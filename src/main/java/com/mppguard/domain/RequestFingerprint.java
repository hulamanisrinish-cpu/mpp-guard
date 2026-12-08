package com.mppguard.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * SHA-256 fingerprint of the semantically meaningful parts of a payment request.
 *
 * <p>Two requests are "the same request" for idempotency purposes when their
 * fingerprints match. The canonical form is versioned and order-independent by
 * construction: it is built from named fields, never from map iteration or raw
 * JSON, so formatting differences cannot change the hash.
 *
 * <p><strong>Changing the fingerprinted fields is a breaking change.</strong>
 * Keys issued under an older projection would stop matching and previously
 * idempotent retries would create new operations. Such a change requires a new
 * version prefix and an ADR.
 *
 * <p>The hex digest is 64 characters, fitting the {@code VARCHAR(128)} columns.
 */
public record RequestFingerprint(String value) {

    /** Bump only with an accompanying migration story for in-flight keys. */
    public static final String VERSION = "v1";

    public RequestFingerprint {
        Objects.requireNonNull(value, "fingerprint value");
    }

    public static RequestFingerprint compute(long amount, String currency, String protocol) {
        String canonical = VERSION
                + "|amount=" + amount
                + "|currency=" + currency
                + "|protocol=" + protocol;
        return new RequestFingerprint(sha256Hex(canonical));
    }

    static String sha256Hex(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            // SHA-256 is mandatory on every Java platform; this cannot happen.
            throw new IllegalStateException("SHA-256 is unavailable in this JVM", exception);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
