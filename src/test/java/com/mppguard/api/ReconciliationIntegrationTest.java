package com.mppguard.api;

import com.mppguard.AbstractIntegrationTest;
import com.mppguard.api.dto.PaymentOperationResponse;
import com.mppguard.api.dto.ReconciliationResponse;
import com.mppguard.api.error.ApiErrorResponse;
import com.mppguard.api.error.ErrorCode;
import com.mppguard.application.ReconciliationService;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.ReconciliationOutcome;
import com.mppguard.support.TestProviderAdapters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReconciliationIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";

    @Autowired
    private ReconciliationService reconciliationService;

    @Test
    @DisplayName("A confirmed success resolves UNKNOWN to SUCCEEDED and records the lookup")
    void confirmedSuccessResolvesOperation() {
        PaymentOperationResponse unknown = create(TestProviderAdapters.UNCERTAIN_RECOVERABLE, "recon-success-1");
        assertThat(unknown.status()).isEqualTo(OperationStatus.UNKNOWN);

        ResponseEntity<PaymentOperationResponse> response = restTemplate.postForEntity(
                BASE + "/" + unknown.id() + "/reconcile", new HttpEntity<>(null), PaymentOperationResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        PaymentOperationResponse resolved = response.getBody();
        assertThat(resolved).isNotNull();
        assertThat(resolved.status()).isEqualTo(OperationStatus.SUCCEEDED);
        assertThat(resolved.providerReference()).startsWith("rec_");
        assertThat(resolved.failureCategory()).isNull();

        List<ReconciliationResponse> history = reconciliations(unknown.id());
        assertThat(history).hasSize(1);
        assertThat(history.get(0).outcome()).isEqualTo(ReconciliationOutcome.CONFIRMED_SUCCESS);
        assertThat(history.get(0).source()).isEqualTo(com.mppguard.domain.ReconciliationTrigger.MANUAL);

        // Reconciliation must never dispatch another payment.
        assertThat(countAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("A confirmed failure resolves UNKNOWN to FAILED with a non-retryable category")
    void confirmedFailureResolvesOperation() {
        PaymentOperationResponse unknown = create(TestProviderAdapters.UNCERTAIN_LOST, "recon-failure-1");

        PaymentOperationResponse resolved = restTemplate.postForObject(
                BASE + "/" + unknown.id() + "/reconcile", new HttpEntity<>(null), PaymentOperationResponse.class);

        assertThat(resolved.status()).isEqualTo(OperationStatus.FAILED);
        assertThat(resolved.failureCategory()).isEqualTo(FailureCategory.CONFIRMED_NOT_SETTLED);
        assertThat(countAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("Repeated still-unknown lookups escalate to REQUIRES_RECONCILIATION after the budget")
    void stillUnknownEscalatesAfterBudget() {
        PaymentOperationResponse unknown = create(TestProviderAdapters.UNCERTAIN_PENDING, "recon-unknown-1");
        assertThat(unknown.status()).isEqualTo(OperationStatus.UNKNOWN);

        // The test profile allows three automated lookups.
        reconciliationService.reconcileDue(Instant.now());
        assertThat(fetch(unknown.id()).status()).isEqualTo(OperationStatus.UNKNOWN);

        reconciliationService.reconcileDue(Instant.now());
        assertThat(fetch(unknown.id()).status()).isEqualTo(OperationStatus.UNKNOWN);

        reconciliationService.reconcileDue(Instant.now());
        assertThat(fetch(unknown.id()).status()).isEqualTo(OperationStatus.REQUIRES_RECONCILIATION);

        // The budget is spent: the worker does not keep asking forever.
        assertThat(reconciliationService.reconcileDue(Instant.now())).isZero();

        List<ReconciliationResponse> history = reconciliations(unknown.id());
        assertThat(history).hasSize(3);
        assertThat(history).allSatisfy(entry ->
                assertThat(entry.outcome()).isEqualTo(ReconciliationOutcome.STILL_UNKNOWN));
        assertThat(countAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("A resolved operation cannot be reconciled again")
    void terminalOperationCannotBeReconciled() {
        PaymentOperationResponse succeeded = create("simulated", "recon-terminal-1");
        assertThat(succeeded.status()).isEqualTo(OperationStatus.SUCCEEDED);

        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE + "/" + succeeded.id() + "/reconcile", new HttpEntity<>(null), ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.RECONCILIATION_NOT_ALLOWED);
    }

    @Test
    @DisplayName("A protocol without lookup support refuses reconciliation instead of guessing")
    void unsupportedProtocolIsRejected() {
        PaymentOperationResponse unknown = create(TestProviderAdapters.UNCERTAIN, "recon-unsupported-1");

        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE + "/" + unknown.id() + "/reconcile", new HttpEntity<>(null), ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.RECONCILIATION_UNSUPPORTED);
        assertThat(fetch(unknown.id()).status()).isEqualTo(OperationStatus.UNKNOWN);
    }

    private PaymentOperationResponse create(String protocol, String idempotencyKey) {
        ResponseEntity<PaymentOperationResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 4200, "currency", "USD", "protocol", protocol),
                        jsonHeaders(idempotencyKey)),
                PaymentOperationResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    private PaymentOperationResponse fetch(java.util.UUID id) {
        return restTemplate.getForObject(BASE + "/" + id, PaymentOperationResponse.class);
    }

    private List<ReconciliationResponse> reconciliations(java.util.UUID id) {
        return List.of(restTemplate.getForObject(
                BASE + "/" + id + "/reconciliations", ReconciliationResponse[].class));
    }
}
