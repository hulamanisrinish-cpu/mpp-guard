package com.mppguard.simulation;

import com.mppguard.domain.exception.InvalidSimulationScenarioException;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Faults the simulated provider can inject.
 *
 * <p>Every scenario maps to exactly one {@code ProviderResult} case, which is
 * what makes the safety tests meaningful: the test asks for a timeout and
 * asserts that the engine produced {@code UNKNOWN}, not {@code FAILED}.
 *
 * <p>These names are accepted case-insensitively in the
 * {@code X-Simulation-Scenario} header and are stored on the operation so a
 * retry replays the same fault.
 */
public enum SimulationScenario {

    /** Normal approval. The default when no scenario is requested. */
    SUCCESS("The provider approves the payment."),

    /** Deterministic decline: terminal, never retried. */
    DECLINE("The provider declines the payment deterministically."),

    /** Transport failure before the request reached the provider: safe to retry. */
    TRANSIENT_PRE_SEND("The connection resets before the request is sent."),

    /** Connect timeout before the request was sent: retryable, not ambiguous. */
    TIMEOUT_BEFORE_EXECUTION("The connection times out before the request is sent."),

    /** Read timeout after the provider accepted the request: ambiguous, never retried. */
    AMBIGUOUS_OUTCOME("The provider accepts the request, then the response times out."),

    /** Back-pressure with a suggested retry delay: safe to retry. */
    RATE_LIMITED("The provider rate-limits the request without applying it."),

    /** A slow but successful provider response. */
    SLOW_RESPONSE("The provider responds successfully after an artificial delay."),

    /** The provider throws an unreadable error: the engine must treat it as unknown. */
    PROVIDER_ERROR("The provider throws an unreadable server error.");

    private final String description;

    SimulationScenario(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    public static List<SimulationScenario> catalogue() {
        return List.of(values());
    }

    /** @throws InvalidSimulationScenarioException for an unknown name */
    public static SimulationScenario parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return SUCCESS;
        }
        String candidate = raw.strip().toUpperCase(Locale.ROOT).replace('-', '_');
        return Arrays.stream(values())
                .filter(scenario -> scenario.name().equals(candidate))
                .findFirst()
                .orElseThrow(() -> new InvalidSimulationScenarioException(
                        "Unknown simulation scenario '" + raw + "'. Supported: " + names()));
    }

    public static String names() {
        return Arrays.stream(values()).map(Enum::name).reduce((a, b) -> a + ", " + b).orElse("");
    }
}
