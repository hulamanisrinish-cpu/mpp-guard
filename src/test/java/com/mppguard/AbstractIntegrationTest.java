package com.mppguard;

import com.mppguard.support.TestProviderAdapters;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base class for tests that need a real PostgreSQL.
 *
 * <p>Not H2: the behaviour under test — unique-constraint races, transaction
 * aborts after a constraint violation, optimistic locking, {@code CHECK}
 * constraints — is PostgreSQL behaviour. An in-memory substitute would let
 * broken code pass.
 *
 * <p>The container is started once per JVM and shared, so the context (and the
 * schema Flyway builds from V1 → V2) is created once. It is never pointed at the
 * developer's {@code mpp-guard-postgres} container or its volume.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestProviderAdapters.class)
public abstract class AbstractIntegrationTest {

    protected static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17").withDatabaseName("mppguard_test");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void registerDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    protected TestRestTemplate restTemplate;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetDatabase() {
        jdbcTemplate.execute("""
                TRUNCATE TABLE payment_operation_events,
                               payment_operation_reconciliations,
                               payment_operation_attempts,
                               idempotency_records,
                               payment_operations
                RESTART IDENTITY
                """);
    }

    protected HttpHeaders jsonHeaders(String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return headers;
    }

    protected HttpHeaders jsonHeaders(String idempotencyKey, String clientId) {
        HttpHeaders headers = jsonHeaders(idempotencyKey);
        if (clientId != null) {
            headers.set("X-Client-Id", clientId);
        }
        return headers;
    }

    protected long countOperations() {
        Long count = jdbcTemplate.queryForObject("SELECT count(*) FROM payment_operations", Long.class);
        return count == null ? 0 : count;
    }

    protected long countAttempts() {
        Long count = jdbcTemplate.queryForObject("SELECT count(*) FROM payment_operation_attempts", Long.class);
        return count == null ? 0 : count;
    }

    protected long countIdempotencyRecords(String idempotencyKey) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM idempotency_records WHERE idempotency_key = ?", Long.class, idempotencyKey);
        return count == null ? 0 : count;
    }
}
