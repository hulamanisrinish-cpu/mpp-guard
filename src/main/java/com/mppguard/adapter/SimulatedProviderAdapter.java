package com.mppguard.adapter;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.port.PaymentProviderAdapter;
import com.mppguard.port.ProviderCapabilities;
import com.mppguard.port.ProviderReconciliation;
import com.mppguard.port.ProviderRequest;
import com.mppguard.port.ProviderResult;
import com.mppguard.simulation.ReconciliationVerdict;
import com.mppguard.simulation.SimulationScenario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Configurable in-process provider used for local development and tests.
 *
 * <p>It never touches the network, so no credential is required and no real
 * money can move. Faults are selected per request with the
 * {@code X-Simulation-Scenario} header and persisted on the operation, so a
 * retry reproduces the same scenario instead of silently succeeding.
 *
 * <p><strong>Every branch returns an honest classification.</strong> A timeout
 * after the request was accepted is {@link ProviderResult.Uncertain}, never
 * {@link ProviderResult.Declined}; that single distinction is what stops the
 * engine from double-paying.
 */
@Component
public class SimulatedProviderAdapter implements PaymentProviderAdapter {

    private static final Logger log = LoggerFactory.getLogger(SimulatedProviderAdapter.class);

    public static final String PROTOCOL = "simulated";

    private final MppGuardProperties properties;

    public SimulatedProviderAdapter(MppGuardProperties properties) {
        this.properties = properties;
    }

    @Override
    public String protocolId() {
        return PROTOCOL;
    }

    @Override
    public ProviderCapabilities capabilities() {
        return new ProviderCapabilities(true, true);
    }

    @Override
    public ProviderResult authorize(ProviderRequest request) {
        SimulationScenario scenario = readScenario(request);

        return switch (scenario) {
            case SUCCESS -> approved(request);
            case DECLINE -> new ProviderResult.Declined("simulated_decline", "Simulated deterministic decline");
            case TRANSIENT_PRE_SEND -> new ProviderResult.Transient(
                    "simulated_connection_reset", "Simulated connection reset before the request was sent");
            case TIMEOUT_BEFORE_EXECUTION -> new ProviderResult.Transient(
                    "simulated_connect_timeout", "Simulated connect timeout before the request was sent");
            case RATE_LIMITED -> new ProviderResult.RateLimited(
                    1, "Simulated rate limit; no payment was applied");
            case AMBIGUOUS_OUTCOME -> new ProviderResult.Uncertain(
                    "Simulated read timeout after the provider accepted the request");
            case SLOW_RESPONSE -> {
                sleep(properties.simulation().slowResponseDelay().toMillis());
                yield approved(request);
            }
            case PROVIDER_ERROR -> throw new SimulatedProviderFailureException(
                    "Simulated provider 500 with an unreadable body");
        };
    }

    /**
     * The simulated provider "remembers" that an ambiguous call was sent. The
     * configured verdict decides what the lookup reports, which lets the whole
     * reconciliation flow be exercised in every outcome.
     */
    @Override
    public ProviderReconciliation reconcile(ProviderRequest request) {
        ReconciliationVerdict verdict = properties.simulation().reconciliationVerdict();
        log.debug("Simulated reconciliation for {} -> {}", request.operationId(), verdict);
        return switch (verdict) {
            case CONFIRMED_SUCCESS -> new ProviderReconciliation.ConfirmedSuccess(
                    "sim_reconciled_" + request.operationId());
            case CONFIRMED_FAILURE -> new ProviderReconciliation.ConfirmedFailure(
                    "Simulated lookup proved the payment was never settled");
            case STILL_UNKNOWN -> new ProviderReconciliation.StillUnknown(
                    "Simulated provider has not settled the lookup yet");
        };
    }

    private ProviderResult approved(ProviderRequest request) {
        // Stable per operation so a replayed attempt cannot look like a new payment.
        return new ProviderResult.Approved("sim_" + request.operationId());
    }

    private SimulationScenario readScenario(ProviderRequest request) {
        if (!properties.simulation().enabled()) {
            return SimulationScenario.SUCCESS;
        }
        SimulationScenario scenario = SimulationScenario.parse(request.simulationScenario());
        if (scenario == SimulationScenario.SUCCESS) {
            // Occasionally slow even for the happy path, to keep latency metrics non-trivial.
            if (ThreadLocalRandom.current().nextInt(100) == 0) {
                sleep(Math.min(50, properties.simulation().slowResponseDelay().toMillis()));
            }
        }
        return scenario;
    }

    private void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SimulatedProviderFailureException("Simulated provider sleep was interrupted");
        }
    }

    /** Signals an unreadable provider failure; the engine must treat it as unknown. */
    public static class SimulatedProviderFailureException extends RuntimeException {
        public SimulatedProviderFailureException(String message) {
            super(message);
        }
    }
}
