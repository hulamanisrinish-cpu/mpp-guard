package com.mppguard.api;

import com.mppguard.AbstractIntegrationTest;
import com.mppguard.api.dto.PaymentOperationResponse;
import com.mppguard.api.error.ApiErrorResponse;
import com.mppguard.api.error.ErrorCode;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.simulation.SimulationScenario;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FailureSimulationIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";

    @Test
    @DisplayName("The default simulated provider approves the payment")
    void successScenarioApproves() {
        PaymentOperationResponse operation = create(SimulationScenario.SUCCESS, "scenario-success-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.SUCCEEDED);
        assertThat(operation.failureCategory()).isNull();
        assertThat(operation.providerReference()).startsWith("sim_");
        assertThat(countAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("A deterministic decline is terminal and never retried")
    void declineIsTerminal() {
        PaymentOperationResponse operation = create(SimulationScenario.DECLINE, "scenario-decline-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.FAILED);
        assertThat(operation.failureCategory()).isEqualTo(FailureCategory.DETERMINISTIC_DECLINE);
        assertThat(operation.retryCount()).isEqualTo(1);
        assertThat(countAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("A pre-send transport failure is retryable")
    void transientPreSendIsRetryable() {
        PaymentOperationResponse operation = create(SimulationScenario.TRANSIENT_PRE_SEND, "scenario-transient-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.RETRY_SCHEDULED);
        assertThat(operation.failureCategory()).isEqualTo(FailureCategory.TRANSIENT_PRE_SEND);
        assertThat(operation.nextAttemptAt()).isNotNull();
    }

    @Test
    @DisplayName("A timeout before execution is retryable, unlike a timeout after acceptance")
    void timeoutBeforeExecutionIsRetryable() {
        PaymentOperationResponse operation = create(
                SimulationScenario.TIMEOUT_BEFORE_EXECUTION, "scenario-timeout-pre-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.RETRY_SCHEDULED);
        assertThat(operation.failureCategory()).isEqualTo(FailureCategory.TRANSIENT_PRE_SEND);
    }

    @Test
    @DisplayName("An ambiguous outcome after execution becomes UNKNOWN and is never retried")
    void ambiguousOutcomeStaysUnknown() {
        PaymentOperationResponse operation = create(SimulationScenario.AMBIGUOUS_OUTCOME, "scenario-ambiguous-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.UNKNOWN);
        assertThat(operation.status()).isNotEqualTo(OperationStatus.FAILED);
        assertThat(operation.failureCategory()).isEqualTo(FailureCategory.AMBIGUOUS);
        assertThat(operation.nextAttemptAt()).isNull();
        assertThat(countAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("Rate limiting is classified as retryable back-pressure")
    void rateLimitIsRetryable() {
        PaymentOperationResponse operation = create(SimulationScenario.RATE_LIMITED, "scenario-rate-limit-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.RETRY_SCHEDULED);
        assertThat(operation.failureCategory()).isEqualTo(FailureCategory.RATE_LIMITED);
    }

    @Test
    @DisplayName("A slow provider still resolves successfully")
    void slowResponseSucceeds() {
        PaymentOperationResponse operation = create(SimulationScenario.SLOW_RESPONSE, "scenario-slow-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.SUCCEEDED);
    }

    @Test
    @DisplayName("An unreadable provider error is treated as unknown, not failed")
    void providerErrorIsUnknown() {
        PaymentOperationResponse operation = create(SimulationScenario.PROVIDER_ERROR, "scenario-error-1");

        assertThat(operation.status()).isEqualTo(OperationStatus.UNKNOWN);
        assertThat(operation.failureCategory()).isEqualTo(FailureCategory.AMBIGUOUS);
        assertThat(operation.failureReason()).contains("provider_call_exception");
    }

    @Test
    @DisplayName("An unknown scenario name is rejected before any operation is created")
    void unknownScenarioIsRejected() {
        HttpHeaders headers = jsonHeaders("scenario-invalid-1");
        headers.set("X-Simulation-Scenario", "EXPLODE_THE_DATABASE");

        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 1000, "currency", "USD", "protocol", "simulated"),
                        headers),
                ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.INVALID_SIMULATION_SCENARIO);
        assertThat(countOperations()).isZero();
    }

    @Test
    @DisplayName("The scenario catalogue is exposed and marked as simulated")
    void catalogueIsExposed() {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/v1/simulation/scenarios", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("AMBIGUOUS_OUTCOME");
        assertThat(response.getBody()).contains("\"simulated\":true");
    }

    private PaymentOperationResponse create(SimulationScenario scenario, String idempotencyKey) {
        HttpHeaders headers = jsonHeaders(idempotencyKey);
        headers.set("X-Simulation-Scenario", scenario.name());

        ResponseEntity<PaymentOperationResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 1500, "currency", "USD", "protocol", "simulated"),
                        headers),
                PaymentOperationResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().simulationScenario()).isEqualTo(scenario.name());
        return response.getBody();
    }
}
