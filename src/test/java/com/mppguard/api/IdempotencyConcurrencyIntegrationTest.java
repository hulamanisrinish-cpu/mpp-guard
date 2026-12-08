package com.mppguard.api;

import com.mppguard.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real concurrency against real PostgreSQL.
 *
 * <p>These tests exist because the failure mode this project is about cannot be
 * reproduced single-threaded. Several requests reach the claim at the same time;
 * PostgreSQL's unique constraint — not application logic — must pick one winner,
 * and the losers must recover from an aborted transaction rather than erroring.
 *
 * <p>Responses are read as raw strings: a losing request returns an error
 * envelope, not an operation, and the assertions here are about status codes and
 * what ended up in the database.
 */
class IdempotencyConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";

    @Test
    @DisplayName("Eight simultaneous identical requests create exactly one operation and one attempt")
    void simultaneousIdenticalRequestsCreateOneOperation() throws Exception {
        int threads = 8;
        String key = "concurrent-identical";
        Map<String, Object> body = Map.of("amount", 4200, "currency", "USD", "protocol", "simulated");

        List<ResponseEntity<String>> responses = fireConcurrently(threads, key, body);

        long created = responses.stream().filter(r -> r.getStatusCode().value() == 201).count();
        long replayed = responses.stream().filter(r -> r.getStatusCode().value() == 200).count();
        long inProgress = responses.stream().filter(r -> r.getStatusCode().value() == 409).count();
        long unexpected = responses.size() - created - replayed - inProgress;

        assertThat(created).as("exactly one request may create the operation").isEqualTo(1);
        assertThat(unexpected).as("no request may fail with 5xx or any other status").isZero();
        assertThat(replayed + inProgress).isEqualTo(threads - 1);

        // Any 409 must be actionable: the client is told when to retry.
        responses.stream()
                .filter(r -> r.getStatusCode().value() == 409)
                .forEach(r -> assertThat(r.getHeaders().getFirst("Retry-After")).isEqualTo("1"));

        assertThat(countOperations()).isEqualTo(1);
        assertThat(countIdempotencyRecords(key)).isEqualTo(1);
        assertThat(countAttempts()).as("a duplicate must never reach the provider").isEqualTo(1);
    }

    @Test
    @DisplayName("Simultaneous requests with the same key but different payloads: one wins, the other is a conflict")
    void simultaneousConflictingPayloadsRejectTheLoser() throws Exception {
        String key = "concurrent-conflict";

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);

            Future<ResponseEntity<String>> first = pool.submit(
                    request(ready, go, key, Map.of("amount", 1100, "currency", "USD", "protocol", "simulated")));
            Future<ResponseEntity<String>> second = pool.submit(
                    request(ready, go, key, Map.of("amount", 2200, "currency", "USD", "protocol", "simulated")));

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<Integer> statuses = List.of(
                    first.get(15, TimeUnit.SECONDS).getStatusCode().value(),
                    second.get(15, TimeUnit.SECONDS).getStatusCode().value());

            assertThat(statuses).containsExactlyInAnyOrder(201, 422);
            assertThat(countOperations()).isEqualTo(1);
            assertThat(countIdempotencyRecords(key)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    private List<ResponseEntity<String>> fireConcurrently(
            int threads, String key, Map<String, Object> body) throws Exception {

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch go = new CountDownLatch(1);

            List<Future<ResponseEntity<String>>> futures = new ArrayList<>();
            for (int index = 0; index < threads; index++) {
                futures.add(pool.submit(request(ready, go, key, body)));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<ResponseEntity<String>> responses = new ArrayList<>();
            for (Future<ResponseEntity<String>> future : futures) {
                responses.add(future.get(20, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    private Callable<ResponseEntity<String>> request(
            CountDownLatch ready,
            CountDownLatch go,
            String key,
            Map<String, Object> body) {
        return () -> {
            ready.countDown();
            if (!go.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("start signal was never released");
            }
            return restTemplate.postForEntity(
                    BASE, new HttpEntity<>(body, jsonHeaders(key)), String.class);
        };
    }
}
