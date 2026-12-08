package com.mppguard.domain;

import com.mppguard.domain.exception.InvalidIdempotencyKeyException;
import com.mppguard.domain.exception.MissingIdempotencyKeyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyKeyTest {

    @Test
    @DisplayName("A plain key is accepted and surrounding whitespace removed")
    void acceptsValidKey() {
        assertThat(IdempotencyKey.parse("  retry-1  ").value()).isEqualTo("retry-1");
    }

    @Test
    @DisplayName("A null key is reported as missing, not invalid")
    void nullIsMissing() {
        assertThatThrownBy(() -> IdempotencyKey.parse(null))
                .isInstanceOf(MissingIdempotencyKeyException.class);
    }

    @Test
    @DisplayName("A blank key is reported as missing")
    void blankIsMissing() {
        assertThatThrownBy(() -> IdempotencyKey.parse("   "))
                .isInstanceOf(MissingIdempotencyKeyException.class);
    }

    @Test
    @DisplayName("A key longer than the database column is rejected before it reaches the database")
    void rejectsOverlongKey() {
        String tooLong = "k".repeat(IdempotencyKey.MAX_LENGTH + 1);
        assertThatThrownBy(() -> IdempotencyKey.parse(tooLong))
                .isInstanceOf(InvalidIdempotencyKeyException.class)
                .hasMessageContaining("at most");
    }

    @Test
    @DisplayName("A key of exactly the maximum length is accepted")
    void acceptsMaximumLength() {
        String atLimit = "k".repeat(IdempotencyKey.MAX_LENGTH);
        assertThat(IdempotencyKey.parse(atLimit).value()).hasSize(IdempotencyKey.MAX_LENGTH);
    }

    @Test
    @DisplayName("Internal whitespace is rejected")
    void rejectsInternalWhitespace() {
        assertThatThrownBy(() -> IdempotencyKey.parse("retry 1"))
                .isInstanceOf(InvalidIdempotencyKeyException.class);
    }

    @Test
    @DisplayName("Control characters are rejected")
    void rejectsControlCharacters() {
        assertThatThrownBy(() -> IdempotencyKey.parse("retry\n1"))
                .isInstanceOf(InvalidIdempotencyKeyException.class);
    }

    @Test
    @DisplayName("Non-ASCII characters are rejected")
    void rejectsNonAscii() {
        assertThatThrownBy(() -> IdempotencyKey.parse("réessai-1"))
                .isInstanceOf(InvalidIdempotencyKeyException.class);
    }
}
