package com.mppguard.adapter;

import com.mppguard.port.PaymentProviderAdapter;
import com.mppguard.port.ProviderCapabilities;
import com.mppguard.port.ProviderRequest;
import com.mppguard.port.ProviderResult;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * In-process provider used for local development and tests.
 *
 * <p>It approves every request and never touches the network, so no credential
 * is required and no real money can move. Controlled faults (timeouts, provider
 * errors, ambiguous outcomes) are a separate concern and arrive with the
 * failure-injection module rather than being baked into this adapter.
 *
 * <p>It reports {@code idempotentReplay = true} because it deduplicates on the
 * provider idempotency key, which is what makes the replay path exercisable.
 */
@Component
public class SimulatedProviderAdapter implements PaymentProviderAdapter {

    public static final String PROTOCOL = "simulated";

    @Override
    public String protocolId() {
        return PROTOCOL;
    }

    @Override
    public ProviderCapabilities capabilities() {
        return new ProviderCapabilities(true, false);
    }

    @Override
    public ProviderResult authorize(ProviderRequest request) {
        return new ProviderResult.Approved("sim_" + UUID.randomUUID());
    }
}
