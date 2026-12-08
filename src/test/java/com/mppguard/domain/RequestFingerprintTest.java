package com.mppguard.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestFingerprintTest {

    @Test
    @DisplayName("The same request always produces the same fingerprint")
    void stableForIdenticalRequests() {
        RequestFingerprint first = RequestFingerprint.compute(1250, "USD", "simulated");
        RequestFingerprint second = RequestFingerprint.compute(1250, "USD", "simulated");
        assertThat(first).isEqualTo(second);
    }

    @Test
    @DisplayName("A different amount changes the fingerprint")
    void amountIsPartOfIdentity() {
        assertThat(RequestFingerprint.compute(1250, "USD", "simulated"))
                .isNotEqualTo(RequestFingerprint.compute(1251, "USD", "simulated"));
    }

    @Test
    @DisplayName("A different currency changes the fingerprint")
    void currencyIsPartOfIdentity() {
        assertThat(RequestFingerprint.compute(1250, "USD", "simulated"))
                .isNotEqualTo(RequestFingerprint.compute(1250, "EUR", "simulated"));
    }

    @Test
    @DisplayName("A different protocol changes the fingerprint")
    void protocolIsPartOfIdentity() {
        assertThat(RequestFingerprint.compute(1250, "USD", "simulated"))
                .isNotEqualTo(RequestFingerprint.compute(1250, "USD", "mpp"));
    }

    @Test
    @DisplayName("The digest is lowercase hex and fits the 128-character column")
    void digestShape() {
        String value = RequestFingerprint.compute(1250, "USD", "simulated").value();
        assertThat(value).hasSize(64).matches("^[0-9a-f]{64}$");
    }

    @Test
    @DisplayName("The projection is explicitly versioned")
    void versioned() {
        assertThat(RequestFingerprint.VERSION).isEqualTo("v1");
    }
}
