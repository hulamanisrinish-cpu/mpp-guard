package com.mppguard.api;

import com.mppguard.AbstractIntegrationTest;
import com.mppguard.api.dto.OperationAttemptResponse;
import com.mppguard.api.dto.OperationEventResponse;
import com.mppguard.api.dto.PaymentOperationResponse;
import com.mppguard.application.RetryDispatchService;
import com.mppguard.application.StaleOperationRecoveryService;
import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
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
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Durable retry scheduling and crash recovery.
 *
 * <p>The worker is disabled by the test profile, so each sweep is driven
 * explicitly with a future instant: the backoff arithmetic is real, but tests do
 * not sleep.
 */
class RetryAndRecoveryIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";
    private static final Instant FAR_FUTURE = Instant.now().plusSeconds(3600);

    @Autowired
    private RetryDispatchService retryDispatchService;

    @Autowired
    private StaleOperationRecoveryService recoveryService;

    @Test
    @DisplayName("A retryable failure is persisted with a schedule, not marked failed")
    void retryableFailureIsScheduledDurably() {
        PaymentOperationResponse created = create(TestProviderAdapters.TRANSIENT, "retry-schedule-1");

        assertThat(created.status()).isEqualTo(OperationStatus.RETRY_SCHEDULED);
        assertThat(created.retryCount()).isEqualTo(1);
        assertThat(created.failureCategory()).isEqualTo(FailureCategory.TRANSIENT_PRE_SEND);
        assertThat(created.nextAttemptAt()).isNotNull().isAfter(Instant.now().minusSeconds(1));
        assertThat(countAttempts()).isEqualTo(1);

        // The schedule is durable state, not a timer in memory.
        java.sql.Timestamp persisted = jdbcTemplate.queryForObject(
                "SELECT next_attempt_at FROM payment_operations WHERE id = ?",
                java.sql.Timestamp.class, created.id());
        assertThat(persisted).isNotNull();
    }

    @Test
    @DisplayName("Retries stop at max-attempts and end FAILED with an explicit reason")
    void retriesAreBounded() {
        PaymentOperationResponse created = create(TestProviderAdapters.TRANSIENT, "retry-exhaust-1");

        for (int sweep = 0; sweep < 6; sweep++) {
            retryDispatchService.dispatchDue(FAR_FUTURE);
        }

        PaymentOperationResponse operation = fetch(created.id());
        assertThat(operation.status()).isEqualTo(OperationStatus.FAILED);
        assertThat(operation.retryCount()).isEqualTo(3);
        assertThat(operation.nextAttemptAt()).isNull();
        assertThat(countAttempts()).isEqualTo(3);

        List<OperationEventResponse> history = events(created.id());
        assertThat(history).anySatisfy(event ->
                assertThat(event.reasonCode()).isEqualTo("RETRY_EXHAUSTED"));
    }

    @Test
    @DisplayName("An operation that succeeds on retry clears its failure state")
    void retryCanSucceed() {
        PaymentOperationResponse created = create(TestProviderAdapters.FLAKY, "retry-success-1");
        assertThat(created.status()).isEqualTo(OperationStatus.RETRY_SCHEDULED);

        retryDispatchService.dispatchDue(FAR_FUTURE);

        PaymentOperationResponse operation = fetch(created.id());
        assertThat(operation.status()).isEqualTo(OperationStatus.SUCCEEDED);
        assertThat(operation.retryCount()).isEqualTo(2);
        assertThat(operation.failureCategory()).isNull();
        assertThat(operation.failureReason()).isNull();
        assertThat(operation.providerReference()).startsWith("flaky_");
        assertThat(countAttempts()).isEqualTo(2);
    }

    @Test
    @DisplayName("An ambiguous outcome is never picked up by the retry worker")
    void ambiguousOutcomeIsNotRetried() {
        PaymentOperationResponse created = create(TestProviderAdapters.UNCERTAIN, "retry-ambiguous-1");
        assertThat(created.status()).isEqualTo(OperationStatus.UNKNOWN);

        int dispatched = retryDispatchService.dispatchDue(FAR_FUTURE);

        assertThat(dispatched).isZero();
        assertThat(countAttempts()).isEqualTo(1);
        assertThat(fetch(created.id()).status()).isEqualTo(OperationStatus.UNKNOWN);
    }

    @Test
    @DisplayName("A retry keeps the idempotency key blocked while it is non-terminal")
    void retryScheduledStillBlocksDuplicates() {
        create(TestProviderAdapters.TRANSIENT, "retry-duplicate-1");

        ResponseEntity<String> duplicate = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 2500, "currency", "USD", "protocol", TestProviderAdapters.TRANSIENT),
                        jsonHeaders("retry-duplicate-1")),
                String.class);

        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(countOperations()).isEqualTo(1);
    }

    @Test
    @DisplayName("Concurrent workers never dispatch the same attempt twice")
    void concurrentWorkersDoNotDuplicateAttempts() throws Exception {
        PaymentOperationResponse created = create(TestProviderAdapters.TRANSIENT, "retry-concurrent-1");

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> tasks = java.util.stream.IntStream.range(0, 8)
                    .<Callable<Integer>>mapToObj(index -> () -> retryDispatchService.dispatchDue(FAR_FUTURE))
                    .toList();
            pool.invokeAll(tasks);
        } finally {
            pool.shutdown();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }

        // Concurrent sweeps deliberately skip rows another worker holds, so the
        // remaining due work is drained sequentially; the invariant under test is
        // that no attempt number was ever dispatched twice.
        for (int sweep = 0; sweep < 10 && fetch(created.id()).status() != OperationStatus.FAILED; sweep++) {
            retryDispatchService.dispatchDue(FAR_FUTURE);
        }

        Long duplicates = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM (
                    SELECT operation_id, attempt_number
                    FROM payment_operation_attempts
                    GROUP BY operation_id, attempt_number
                    HAVING count(*) > 1
                ) duplicate_attempts
                """, Long.class);

        assertThat(duplicates).isZero();
        PaymentOperationResponse operation = fetch(created.id());
        assertThat(operation.status()).isEqualTo(OperationStatus.FAILED);
        // attempt numbers must be exactly the bounded sequence 1..3
        assertThat(countAttempts()).isEqualTo(3);
        assertThat(jdbcTemplate.queryForList(
                "SELECT attempt_number FROM payment_operation_attempts ORDER BY attempt_number", Integer.class))
                .containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("An abandoned PROCESSING lease becomes UNKNOWN, never a re-dispatch")
    void abandonedLeaseBecomesUnknown() {
        PaymentOperationResponse created = create("simulated", "recovery-lease-1");
        assertThat(created.status()).isEqualTo(OperationStatus.SUCCEEDED);

        UUID operationId = created.id();
        Instant abandonedAt = Instant.now().minusSeconds(600);
        java.sql.Timestamp abandonedTimestamp = java.sql.Timestamp.from(abandonedAt);
        jdbcTemplate.update("""
                UPDATE payment_operations
                SET status = 'PROCESSING', last_attempt_at = ?, next_attempt_at = NULL
                WHERE id = ?
                """, abandonedTimestamp, operationId);
        jdbcTemplate.update("""
                INSERT INTO payment_operation_attempts
                    (id, operation_id, attempt_number, started_at)
                VALUES (?, ?, 2, ?)
                """, UUID.randomUUID(), operationId, abandonedTimestamp);

        int recovered = recoveryService.recoverAbandoned(Instant.now());

        assertThat(recovered).isEqualTo(1);
        PaymentOperationResponse operation = fetch(operationId);
        assertThat(operation.status()).isEqualTo(OperationStatus.UNKNOWN);
        assertThat(operation.failureCategory()).isEqualTo(FailureCategory.AMBIGUOUS);

        List<OperationAttemptResponse> attempts = attempts(operationId);
        assertThat(attempts).hasSize(2);
        assertThat(attempts.get(1).outcome()).isEqualTo(AttemptOutcome.UNCERTAIN);
        assertThat(attempts.get(1).finishedAt()).isNotNull();

        List<OperationEventResponse> history = events(operationId);
        assertThat(history).anySatisfy(event ->
                assertThat(event.reasonCode()).isEqualTo("ATTEMPT_LEASE_EXPIRED"));

        // Recovery must not create a retry: the payment may already have settled.
        assertThat(retryDispatchService.dispatchDue(FAR_FUTURE)).isZero();
        assertThat(countAttempts()).isEqualTo(2);
    }

    private PaymentOperationResponse create(String protocol, String idempotencyKey) {
        ResponseEntity<PaymentOperationResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(
                        Map.of("amount", 2500, "currency", "USD", "protocol", protocol),
                        jsonHeaders(idempotencyKey)),
                PaymentOperationResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private PaymentOperationResponse fetch(UUID id) {
        return restTemplate.getForObject(BASE + "/" + id, PaymentOperationResponse.class);
    }

    private List<OperationEventResponse> events(UUID id) {
        return List.of(restTemplate.getForObject(BASE + "/" + id + "/events", OperationEventResponse[].class));
    }

    private List<OperationAttemptResponse> attempts(UUID id) {
        return List.of(restTemplate.getForObject(BASE + "/" + id + "/attempts", OperationAttemptResponse[].class));
    }
}
