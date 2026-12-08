package com.mppguard.domain.exception;

/** Thrown when a caller asks for a failure simulation that does not exist or is disabled. */
public class InvalidSimulationScenarioException extends RuntimeException {

    public InvalidSimulationScenarioException(String message) {
        super(message);
    }
}
