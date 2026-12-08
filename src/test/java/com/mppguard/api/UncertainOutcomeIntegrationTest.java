package com.mppguard.api;

import com.mppguard.AbstractIntegrationTest;
import com.mppguard.api.dto.OperationAttemptResponse;
import com.mppguard.api.dto.OperationEventResponse;
import com.mppguard.api.dto.PaymentOperationResponse;
import com.mppguard.api.error.ApiErrorResponse;
import com.mppguard.api.error.ErrorCode;
import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.support.TestProviderAdapters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The safety rule this project exists for: a timeout is not a failure.
 */
class UncertainOutcomeIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";

    @Test
    @DisplayName("A read timeout leaves the operation UNKNOWN, never FAILED, and is not retried")
    void timeoutLeavesOperationUnknown() {
        ResponseEntity<PaymentOperationResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 5000, "currency", "USD", "protocol", TestProviderAdapters.UNCERTAIN),
                        jsonHeaders("uncertain-timeout-1")),
                PaymentOperationResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        PaymentOperationResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(OperationStatus.UNKNOWN);
        assertThat(body.status()).isNotEqualTo(OperationStatus.FAILED);
        assertThat(body.failureCategory()).isEqualTo(FailureCategory.AMBIGUOUS);
        assertThat(body.failureReason()).contains("timeout");
        assertThat(body.providerReference()).isNull();

        // Unsafe retry protection: exactly one provider attempt happened.
        assertThat(countAttempts()).isEqualTo(1);

        List<String> persistedStatuses = jdbcTemplate.queryForList(
                "SELECT status FROM payment_operations", String.class);
        assertThat(persistedStatuses).containsExactly("UNKNOWN");
    }

    @Test
    @DisplayName("The history records PROCESSING -> UNKNOWN with the ambiguous reason code")
    void unknownOutcomeIsVisibleInHistory() {
        PaymentOperationResponse created = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 750, "currency", "USD", "protocol", TestProviderAdapters.UNCERTAIN),
                        jsonHeaders("uncertain-timeout-2")),
                PaymentOperationResponse.class).getBody();

        assertThat(created).isNotNull();

        ResponseEntity<OperationEventResponse[]> events = restTemplate.getForEntity(
                BASE + "/" + created.id() + "/events", OperationEventResponse[].class);
        List<OperationEventResponse> history = List.of(events.getBody());

        assertThat(history).hasSize(3);
        assertThat(history.get(2).fromStatus()).isEqualTo(OperationStatus.PROCESSING);
        assertThat(history.get(2).toStatus()).isEqualTo(OperationStatus.UNKNOWN);
        assertThat(history.get(2).reasonCode()).isEqualTo("PROVIDER_OUTCOME_UNKNOWN");

        ResponseEntity<OperationAttemptResponse[]> attempts = restTemplate.getForEntity(
                BASE + "/" + created.id() + "/attempts", OperationAttemptResponse[].class);
        List<OperationAttemptResponse> attemptHistory = List.of(attempts.getBody());

        assertThat(attemptHistory).hasSize(1);
        assertThat(attemptHistory.get(0).outcome()).isEqualTo(AttemptOutcome.UNCERTAIN);
        assertThat(attemptHistory.get(0).failureCategory()).isEqualTo(FailureCategory.AMBIGUOUS);
    }

    @Test
    @DisplayName("An UNKNOWN operation keeps its idempotency protection: a retry is not a new payment")
    void unknownOperationIsStillProtectedAgainstDuplicates() {
        restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 900, "currency", "USD", "protocol", TestProviderAdapters.UNCERTAIN),
                        jsonHeaders("uncertain-duplicate-1")),
                PaymentOperationResponse.class);

        ResponseEntity<ApiErrorResponse> retry = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 900, "currency", "USD", "protocol", TestProviderAdapters.UNCERTAIN),
                        jsonHeaders("uncertain-duplicate-1")),
                ApiErrorResponse.class);

        // The original has not resolved, so it is refused as still-in-progress
        // rather than creating a second operation for money that may have moved.
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(retry.getBody().code()).isEqualTo(ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS);
        assertThat(retry.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(countOperations()).isEqualTo(1);
        assertThat(countAttempts()).isEqualTo(1);
    }
}
