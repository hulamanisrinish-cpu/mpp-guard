package com.mppguard.api;

import com.mppguard.AbstractIntegrationTest;
import com.mppguard.api.dto.OperationAttemptResponse;
import com.mppguard.api.dto.OperationEventResponse;
import com.mppguard.api.dto.PageResponse;
import com.mppguard.api.dto.PaymentOperationResponse;
import com.mppguard.api.error.ApiErrorResponse;
import com.mppguard.api.error.ErrorCode;
import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.TransitionActor;
import com.mppguard.support.TestProviderAdapters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentOperationApiIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";

    @Test
    @DisplayName("A valid request creates an operation, executes it, and returns 201")
    void createReturns201() {
        ResponseEntity<PaymentOperationResponse> response = create("key-create-1", "simulated", 1250, "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).isNotNull();
        assertThat(response.getHeaders().getFirst("Idempotency-Replayed")).isEqualTo("false");

        PaymentOperationResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.id()).isNotNull();
        assertThat(body.reference()).startsWith("MPP-");
        assertThat(body.status()).isEqualTo(OperationStatus.SUCCEEDED);
        assertThat(body.amount()).isEqualTo(1250);
        assertThat(body.currency()).isEqualTo("USD");
        assertThat(body.providerReference()).startsWith("sim_");
        assertThat(body.replayed()).isFalse();
        assertThat(body.retryCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("The same key and payload replays the original operation without re-executing it")
    void replayReturnsOriginalOperation() {
        PaymentOperationResponse first = create("key-replay-1", "simulated", 1250, "USD").getBody();
        ResponseEntity<PaymentOperationResponse> second = create("key-replay-1", "simulated", 1250, "USD");

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getHeaders().getFirst("Idempotency-Replayed")).isEqualTo("true");
        assertThat(second.getBody()).isNotNull();
        assertThat(second.getBody().id()).isEqualTo(first.id());
        assertThat(second.getBody().replayed()).isTrue();

        // The decisive assertion: a replay must not reach the provider again.
        assertThat(countOperations()).isEqualTo(1);
        assertThat(countAttempts()).isEqualTo(1);
        assertThat(countIdempotencyRecords("key-replay-1")).isEqualTo(1);
    }

    @Test
    @DisplayName("The same key with a different payload is rejected with 422")
    void reusedKeyWithDifferentPayloadIsRejected() {
        create("key-conflict-1", "simulated", 1250, "USD");

        ResponseEntity<ApiErrorResponse> conflict = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("simulated", 9999, "USD"), jsonHeaders("key-conflict-1")),
                ApiErrorResponse.class);

        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(conflict.getBody()).isNotNull();
        assertThat(conflict.getBody().code()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertThat(countOperations()).isEqualTo(1);
    }

    @Test
    @DisplayName("A missing Idempotency-Key is rejected with 400, not silently allowed")
    void missingKeyIsRejected() {
        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("simulated", 1250, "USD"), jsonHeaders(null)),
                ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.MISSING_IDEMPOTENCY_KEY);
        assertThat(countOperations()).isZero();
    }

    @Test
    @DisplayName("A malformed Idempotency-Key is rejected with 400")
    void invalidKeyIsRejected() {
        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("simulated", 1250, "USD"), jsonHeaders("not a valid key")),
                ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.INVALID_IDEMPOTENCY_KEY);
        assertThat(countOperations()).isZero();
    }

    @Test
    @DisplayName("A zero amount fails validation and names the offending field")
    void zeroAmountIsRejected() {
        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("simulated", 0, "USD"), jsonHeaders("key-invalid-amount")),
                ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(response.getBody().details())
                .anySatisfy(detail -> assertThat(detail.field()).isEqualTo("amount"));
        assertThat(countOperations()).isZero();
    }

    @Test
    @DisplayName("A lowercase currency is rejected")
    void lowercaseCurrencyIsRejected() {
        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("simulated", 1250, "usd"), jsonHeaders("key-invalid-currency")),
                ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(response.getBody().details())
                .anySatisfy(detail -> assertThat(detail.field()).isEqualTo("currency"));
    }

    @Test
    @DisplayName("An unknown protocol is rejected before an operation is created")
    void unknownProtocolIsRejected() {
        ResponseEntity<ApiErrorResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("does-not-exist", 1250, "USD"), jsonHeaders("key-unknown-protocol")),
                ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.UNSUPPORTED_PROTOCOL);
        assertThat(countOperations()).isZero();
        assertThat(countIdempotencyRecords("key-unknown-protocol")).isZero();
    }

    @Test
    @DisplayName("Two callers may use the same key because keys are scoped")
    void sameKeyInDifferentScopesCreatesSeparateOperations() {
        ResponseEntity<PaymentOperationResponse> alpha = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("simulated", 1250, "USD"), jsonHeaders("shared-key", "client-alpha")),
                PaymentOperationResponse.class);
        ResponseEntity<PaymentOperationResponse> beta = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body("simulated", 1250, "USD"), jsonHeaders("shared-key", "client-beta")),
                PaymentOperationResponse.class);

        assertThat(alpha.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(beta.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(alpha.getBody().id()).isNotEqualTo(beta.getBody().id());
        assertThat(countOperations()).isEqualTo(2);
    }

    @Test
    @DisplayName("An operation can be retrieved, and an unknown id returns 404")
    void retrieveOperation() {
        PaymentOperationResponse created = create("key-get-1", "simulated", 700, "EUR").getBody();

        ResponseEntity<PaymentOperationResponse> found = restTemplate.getForEntity(
                BASE + "/" + created.id(), PaymentOperationResponse.class);
        assertThat(found.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(found.getBody().id()).isEqualTo(created.id());

        ResponseEntity<ApiErrorResponse> missing = restTemplate.getForEntity(
                BASE + "/" + UUID.randomUUID(), ApiErrorResponse.class);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getBody().code()).isEqualTo(ErrorCode.OPERATION_NOT_FOUND);
    }

    @Test
    @DisplayName("Listing filters by status and paginates")
    void listFiltersAndPaginates() {
        create("key-list-1", "simulated", 100, "USD");
        create("key-list-2", "simulated", 200, "USD");
        create("key-list-3", TestProviderAdapters.DECLINED, 300, "USD");

        ResponseEntity<PageResponse<PaymentOperationResponse>> page = restTemplate.exchange(
                BASE + "?status=SUCCEEDED&page=0&size=1",
                HttpMethod.GET,
                HttpEntity.EMPTY,
                new ParameterizedTypeReference<>() {
                });

        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).isNotNull();
        assertThat(page.getBody().totalElements()).isEqualTo(2);
        assertThat(page.getBody().content()).hasSize(1);
        assertThat(page.getBody().totalPages()).isEqualTo(2);
        assertThat(page.getBody().first()).isTrue();
        assertThat(page.getBody().last()).isFalse();
    }

    @Test
    @DisplayName("A declined payment is FAILED with a deterministic, non-retryable category")
    void declineIsRecorded() {
        ResponseEntity<PaymentOperationResponse> response =
                create("key-declined-1", TestProviderAdapters.DECLINED, 1250, "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().status()).isEqualTo(OperationStatus.FAILED);
        assertThat(response.getBody().failureCategory()).isEqualTo(FailureCategory.DETERMINISTIC_DECLINE);
        assertThat(response.getBody().failureReason()).isEqualTo("The card was declined");
    }

    @Test
    @DisplayName("The transition history and attempt history are durable and ordered")
    void historyIsRecorded() {
        PaymentOperationResponse created = create("key-history-1", "simulated", 1250, "USD").getBody();

        ResponseEntity<OperationEventResponse[]> events = restTemplate.getForEntity(
                BASE + "/" + created.id() + "/events", OperationEventResponse[].class);

        assertThat(events.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<OperationEventResponse> eventList = List.of(events.getBody());
        assertThat(eventList).hasSize(3);
        assertThat(eventList.get(0).fromStatus()).isNull();
        assertThat(eventList.get(0).toStatus()).isEqualTo(OperationStatus.PENDING);
        assertThat(eventList.get(0).actor()).isEqualTo(TransitionActor.CLIENT);
        assertThat(eventList.get(1).fromStatus()).isEqualTo(OperationStatus.PENDING);
        assertThat(eventList.get(1).toStatus()).isEqualTo(OperationStatus.PROCESSING);
        assertThat(eventList.get(2).fromStatus()).isEqualTo(OperationStatus.PROCESSING);
        assertThat(eventList.get(2).toStatus()).isEqualTo(OperationStatus.SUCCEEDED);
        assertThat(eventList.get(2).reasonCode()).isEqualTo("PROVIDER_APPROVED");

        ResponseEntity<OperationAttemptResponse[]> attempts = restTemplate.getForEntity(
                BASE + "/" + created.id() + "/attempts", OperationAttemptResponse[].class);

        assertThat(attempts.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<OperationAttemptResponse> attemptList = List.of(attempts.getBody());
        assertThat(attemptList).hasSize(1);
        assertThat(attemptList.get(0).attemptNumber()).isEqualTo(1);
        assertThat(attemptList.get(0).outcome()).isEqualTo(AttemptOutcome.APPROVED);
        assertThat(attemptList.get(0).startedAt()).isNotNull();
        assertThat(attemptList.get(0).finishedAt()).isNotNull();
        assertThat(attemptList.get(0).latencyMs()).isNotNull();
    }

    @Test
    @DisplayName("The OpenAPI document is generated and describes the payment operations API")
    void openApiDocumentIsServed() {
        ResponseEntity<String> response = restTemplate.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("MPP Guard API")
                .contains("/api/v1/payment-operations");
    }

    private ResponseEntity<PaymentOperationResponse> create(String key, String protocol, long amount, String currency) {
        return restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(body(protocol, amount, currency), jsonHeaders(key)),
                PaymentOperationResponse.class);
    }

    private Map<String, Object> body(String protocol, long amount, String currency) {
        return Map.of("amount", amount, "currency", currency, "protocol", protocol);
    }
}
