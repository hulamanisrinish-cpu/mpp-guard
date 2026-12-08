package com.mppguard.domain;

import com.mppguard.domain.exception.InvalidIdempotencyKeyException;
import com.mppguard.domain.exception.MissingIdempotencyKeyException;

import java.util.Objects;

/**
 * A validated idempotency key.
 *
 * <p>Validation lives here so that every entry point — HTTP today, a CLI or a
 * queue consumer later — enforces exactly the same rules.
 *
 * <p>The limit mirrors the {@code idempotency_records.idempotency_key}
 * {@code VARCHAR(255)} column: a longer key would fail at the database instead
 * of returning a clear 400.
 */
public record IdempotencyKey(String value) {

    public static final int MAX_LENGTH = 255;

    public IdempotencyKey {
        Objects.requireNonNull(value, "idempotency key value");
    }

    public static IdempotencyKey parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new MissingIdempotencyKeyException();
        }
        String candidate = raw.strip();
        if (candidate.length() > MAX_LENGTH) {
            throw new InvalidIdempotencyKeyException("must be at most " + MAX_LENGTH + " characters");
        }
        for (int index = 0; index < candidate.length(); index++) {
            char character = candidate.charAt(index);
            if (character < 0x21 || character > 0x7E) {
                throw new InvalidIdempotencyKeyException(
                        "must contain only printable ASCII characters and no whitespace");
            }
        }
        return new IdempotencyKey(candidate);
    }

    @Override
    public String toString() {
        return value;
    }
}
