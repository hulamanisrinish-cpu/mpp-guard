package com.mppguard.dashboard;

import com.mppguard.AbstractIntegrationTest;
import com.mppguard.api.dto.PaymentOperationResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DashboardApiIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/payment-operations";

    @Test
    @DisplayName("Overview counts and rates come from persisted operations")
    void overviewReflectsRealData() {
        create("simulated", null, "dash-success-1");
        create("simulated", "DECLINE", "dash-decline-1");
        create("simulated", "AMBIGUOUS_OUTCOME", "dash-unknown-1");

        DashboardOverview overview = restTemplate.getForObject(
                "/api/v1/dashboard/overview", DashboardOverview.class);

        assertThat(overview).isNotNull();
        assertThat(overview.totalOperations()).isEqualTo(3);
        assertThat(overview.succeeded()).isEqualTo(1);
        assertThat(overview.failed()).isEqualTo(1);
        assertThat(overview.unknown()).isEqualTo(1);
        assertThat(overview.totalAttempts()).isEqualTo(3);
        assertThat(overview.successRate()).isEqualTo(round(1.0 / 3));
        assertThat(overview.failureRate()).isEqualTo(round(1.0 / 3));
        assertThat(overview.resolvedSuccessRate()).isEqualTo(0.5);
    }

    @Test
    @DisplayName("Analytics return status, failure, outcome, trend and latency aggregates")
    void analyticsAggregatePersistedAttempts() {
        create("simulated", null, "dash-analytics-1");
        create("simulated", "DECLINE", "dash-analytics-2");

        DashboardAnalytics analytics = restTemplate.getForObject(
                "/api/v1/dashboard/analytics?days=7", DashboardAnalytics.class);

        assertThat(analytics).isNotNull();
        assertThat(analytics.statusDistribution())
                .containsEntry("SUCCEEDED", 1L)
                .containsEntry("FAILED", 1L);
        assertThat(analytics.failureCategories())
                .anySatisfy(category -> assertThat(category.category()).isEqualTo("NONE"))
                .anySatisfy(category ->
                        assertThat(category.category()).isEqualTo("DETERMINISTIC_DECLINE"));
        assertThat(analytics.providerOutcomes()).containsEntry("APPROVED", 1L);
        assertThat(analytics.trends()).hasSize(7);
        assertThat(analytics.latency().samples()).isEqualTo(2);
        assertThat(analytics.retryDistribution()).isNotEmpty();
    }

    @Test
    @DisplayName("Health reports database, API, metrics and worker components without internals")
    void healthReportsComponents() {
        DashboardHealth health = restTemplate.getForObject(
                "/api/v1/dashboard/health", DashboardHealth.class);

        assertThat(health).isNotNull();
        assertThat(health.status()).isEqualTo("UP");
        assertThat(health.api()).isEqualTo("UP");
        assertThat(health.database()).isEqualTo("UP");
        assertThat(health.metrics()).isEqualTo("UP");
        assertThat(health.workers()).containsKeys("retry", "reconciliation", "recovery");
        assertThat(health.workers().get("retry").status()).isIn("UP", "NOT_STARTED", "STALE");
    }

    @Test
    @DisplayName("The static dashboard is served by Spring Boot")
    void dashboardIsServed() {
        ResponseEntity<String> page = restTemplate.getForEntity("/dashboard/index.html", String.class);

        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).contains("MPP Guard");
        assertThat(page.getBody()).contains("Reliability console");
    }

    @Test
    @DisplayName("Operation search filters by reference")
    void operationSearchFindsReference() {
        PaymentOperationResponse created = create("simulated", null, "dash-search-1");

        ResponseEntity<String> response = restTemplate.getForEntity(
                BASE + "?q=" + created.reference(), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains(created.reference());
    }

    private PaymentOperationResponse create(String protocol, String scenario, String key) {
        HttpHeaders headers = jsonHeaders(key);
        if (scenario != null) {
            headers.set("X-Simulation-Scenario", scenario);
        }
        ResponseEntity<PaymentOperationResponse> response = restTemplate.postForEntity(
                BASE,
                new HttpEntity<>(Map.of("amount", 1000, "currency", "USD", "protocol", protocol), headers),
                PaymentOperationResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    private double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
