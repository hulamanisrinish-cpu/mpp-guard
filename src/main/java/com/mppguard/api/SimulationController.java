package com.mppguard.api;

import com.mppguard.config.MppGuardProperties;
import com.mppguard.simulation.SimulationScenario;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Read-only catalogue of simulated provider faults.
 *
 * <p>Scenarios are triggered by the {@code X-Simulation-Scenario} header on
 * operation creation. Nothing here can move money: the simulated adapter has no
 * network access and no credentials.
 */
@RestController
@RequestMapping("/api/v1/simulation")
@Tag(name = "Simulation", description = "Failure simulation catalogue (no real payments)")
public class SimulationController {

    private final MppGuardProperties properties;

    public SimulationController(MppGuardProperties properties) {
        this.properties = properties;
    }

    public record ScenarioResponse(String name, String description) {
    }

    public record CatalogueResponse(boolean enabled, boolean simulated, List<ScenarioResponse> scenarios) {
    }

    @GetMapping("/scenarios")
    @Operation(summary = "List supported simulated provider scenarios",
            description = "Simulations never move real money. Trigger one by sending the scenario name "
                    + "in the X-Simulation-Scenario header when creating a payment operation.")
    public CatalogueResponse scenarios() {
        return new CatalogueResponse(
                properties.simulation().enabled(),
                true,
                SimulationScenario.catalogue().stream()
                        .map(scenario -> new ScenarioResponse(scenario.name(), scenario.description()))
                        .toList());
    }
}
