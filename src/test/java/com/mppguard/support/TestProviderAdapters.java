package com.mppguard.support;

import com.mppguard.port.PaymentProviderAdapter;
import com.mppguard.port.ProviderCapabilities;
import com.mppguard.port.ProviderRequest;
import com.mppguard.port.ProviderResult;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.function.Function;

/**
 * Test-only adapters that return outcomes the production simulated adapter never
 * produces.
 *
 * <p>They live in test sources on purpose: production code must not contain a
 * switch that can make a payment ambiguous, and the failure-injection module is
 * the approved place for that later.
 */
@TestConfiguration
public class TestProviderAdapters {

    public static final String DECLINED = "sim-declined";
    public static final String UNCERTAIN = "sim-uncertain";
    public static final String TRANSIENT = "sim-transient";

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
    PaymentProviderAdapter transientAdapter() {
        return adapter(TRANSIENT, request ->
                new ProviderResult.Transient("connection_reset", "Connection reset before the request was sent"));
    }

    private static PaymentProviderAdapter adapter(String protocol, Function<ProviderRequest, ProviderResult> behaviour) {
        return new PaymentProviderAdapter() {
            @Override
            public String protocolId() {
                return protocol;
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities(false, false);
            }

            @Override
            public ProviderResult authorize(ProviderRequest request) {
                return behaviour.apply(request);
            }
        };
    }
}
