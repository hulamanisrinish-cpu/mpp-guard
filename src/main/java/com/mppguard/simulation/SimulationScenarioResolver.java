package com.mppguard.simulation;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.domain.exception.InvalidSimulationScenarioException;
import org.springframework.stereotype.Component;

/** Validates the {@code X-Simulation-Scenario} header against configuration. */
@Component
public class SimulationScenarioResolver {

    private final MppGuardProperties properties;

    public SimulationScenarioResolver(MppGuardProperties properties) {
        this.properties = properties;
    }

    /**
     * @return the canonical scenario name, or null when none was requested
     * @throws InvalidSimulationScenarioException for unknown scenarios or when
     *         simulation is disabled
     */
    public String resolve(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        SimulationScenario scenario = SimulationScenario.parse(raw);
        if (!properties.simulation().enabled() && scenario != SimulationScenario.SUCCESS) {
            throw new InvalidSimulationScenarioException(
                    "Failure simulation is disabled; only SUCCESS is accepted");
        }
        return scenario.name();
    }
}
