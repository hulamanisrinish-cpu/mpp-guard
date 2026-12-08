package com.mppguard.application;

import com.mppguard.AbstractIntegrationTest;
import com.mppguard.api.dto.PaymentOperationResponse;
import com.mppguard.support.TestProviderAdapters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyRetentionIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";

    @Autowired
    private IdempotencyRetentionService retentionService;

    @Test
    @DisplayName("Expired protection for a terminal operation is removed")
    void expiresTerminalRecords() {
        create("retention-terminal", "simulated", 1200, "USD");
        expireKey("retention-terminal");

        int purged = retentionService.purgeExpired();

        assertThat(purged).isEqualTo(1);
        assertThat(countIdempotencyRecords("retention-terminal")).isZero();
        // The operation itself is history and is never removed by retention.
        assertThat(countOperations()).isEqualTo(1);
    }

    @Test
    @DisplayName("Expired protection for an UNKNOWN operation is never removed")
    void neverExpiresProtectionForNonTerminalOperations() {
        create("retention-unknown", TestProviderAdapters.UNCERTAIN, 1200, "USD");
        expireKey("retention-unknown");

        int purged = retentionService.purgeExpired();

        assertThat(purged).isZero();
        assertThat(countIdempotencyRecords("retention-unknown"))
                .as("an unresolved payment must stay protected against duplicate execution")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("A mixed batch removes only the terminal records")
    void purgesOnlyEligibleRecordsInAMixedBatch() {
        create("retention-mixed-terminal", "simulated", 100, "USD");
        create("retention-mixed-unknown", TestProviderAdapters.UNCERTAIN, 200, "USD");
        expireKey("retention-mixed-terminal");
        expireKey("retention-mixed-unknown");

        int purged = retentionService.purgeExpired();

        assertThat(purged).isEqualTo(1);
        assertThat(countIdempotencyRecords("retention-mixed-terminal")).isZero();
        assertThat(countIdempotencyRecords("retention-mixed-unknown")).isEqualTo(1);
    }

    @Test
    @DisplayName("Nothing is purged while protection has not expired")
    void keepsUnexpiredRecords() {
        create("retention-fresh", "simulated", 300, "USD");

        int purged = retentionService.purgeExpired();

        assertThat(purged).isZero();
        assertThat(countIdempotencyRecords("retention-fresh")).isEqualTo(1);
    }

    private void create(String key, String protocol, long amount, String currency) {
        ResponseEntity<PaymentOperationResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", amount, "currency", currency, "protocol", protocol),
                        jsonHeaders(key)),
                PaymentOperationResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    private void expireKey(String key) {
        int updated = jdbcTemplate.update(
                "UPDATE idempotency_records SET expires_at = now() - interval '1 hour' WHERE idempotency_key = ?",
                key);
        assertThat(updated).isEqualTo(1);
    }
}
