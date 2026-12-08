package com.mppguard.support;

import com.mppguard.port.PaymentProviderAdapter;
import com.mppguard.port.ProviderCapabilities;
import com.mppguard.port.ProviderReconciliation;
import com.mppguard.port.ProviderRequest;
import com.mppguard.port.ProviderResult;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Test-only adapters that return outcomes the production simulated adapter
 * produces only through explicit scenarios.
 *
 * <p>They live in test sources on purpose: production behaviour is selected by a
 * documented scenario header, not by a hidden switch in a service.
 */
@TestConfiguration
public class TestProviderAdapters {

    public static final String DECLINED = "sim-declined";
    public static final String UNCERTAIN = "sim-uncertain";
    public static final String UNCERTAIN_RECOVERABLE = "sim-uncertain-recoverable";
    public static final String UNCERTAIN_LOST = "sim-uncertain-lost";
    public static final String UNCERTAIN_PENDING = "sim-uncertain-pending";
    public static final String TRANSIENT = "sim-transient";
    public static final String FLAKY = "sim-flaky";

    @Bean
    PaymentProviderAdapter declinedAdapter() {
        return adapter(DECLINED, request ->
                new ProviderResult.Declined("card_declined", "The card was declined"));
    }

    @Bean
    PaymentProviderAdapter uncertainAdapter() {
        return adapter(UNCERTAIN, request ->
                new ProviderResult.Uncertain("read timeout after request was sent"));
    }

    @Bean
    PaymentProviderAdapter uncertainRecoverableAdapter() {
        return adapter(
                UNCERTAIN_RECOVERABLE,
                request -> new ProviderResult.Uncertain("read timeout after request was sent"),
                request -> new ProviderReconciliation.ConfirmedSuccess("rec_" + request.operationId()),
                true);
    }

    @Bean
    PaymentProviderAdapter uncertainLostAdapter() {
        return adapter(
                UNCERTAIN_LOST,
                request -> new ProviderResult.Uncertain("read timeout after request was sent"),
                request -> new ProviderReconciliation.ConfirmedFailure("Provider proved nothing settled"),
                true);
    }

    @Bean
    PaymentProviderAdapter uncertainPendingAdapter() {
        // Supports lookups but never learns anything: the escalation path.
        return adapter(
                UNCERTAIN_PENDING,
                request -> new ProviderResult.Uncertain("read timeout after request was sent"),
                request -> new ProviderReconciliation.StillUnknown("Provider has not settled the lookup yet"),
                true);
    }

    @Bean
    PaymentProviderAdapter transientAdapter() {
        return adapter(TRANSIENT, request ->
                new ProviderResult.Transient("connection_reset", "Connection reset before the request was sent"));
    }

    @Bean
    PaymentProviderAdapter flakyAdapter() {
        Map<UUID, AtomicInteger> calls = new ConcurrentHashMap<>();
        return adapter(FLAKY, request -> {
            int call = calls.computeIfAbsent(request.operationId(), id -> new AtomicInteger())
                    .incrementAndGet();
            return call == 1
                    ? new ProviderResult.Transient("connection_reset", "First attempt failed before send")
                    : new ProviderResult.Approved("flaky_" + request.operationId());
        });
    }

    private static PaymentProviderAdapter adapter(
            String protocol, Function<ProviderRequest, ProviderResult> behaviour) {
        return adapter(protocol, behaviour,
                request -> new ProviderReconciliation.StillUnknown("test adapter has no lookup"), false);
    }

    private static PaymentProviderAdapter adapter(
            String protocol,
            Function<ProviderRequest, ProviderResult> behaviour,
            Function<ProviderRequest, ProviderReconciliation> reconciliation,
            boolean lookupSupported) {
        return new PaymentProviderAdapter() {
            @Override
            public String protocolId() {
                return protocol;
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities(false, lookupSupported);
            }

            @Override
            public ProviderResult authorize(ProviderRequest request) {
                return behaviour.apply(request);
            }

            @Override
            public ProviderReconciliation reconcile(ProviderRequest request) {
                return reconciliation.apply(request);
            }
        };
    }
}
