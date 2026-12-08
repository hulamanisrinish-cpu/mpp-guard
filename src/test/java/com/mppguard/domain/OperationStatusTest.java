package com.mppguard.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperationStatusTest {

    @Test
    @DisplayName("PENDING may start processing, fail, or become unknown")
    void pendingTransitions() {
        assertThat(OperationStatus.PENDING.allowedTransitions())
                .containsExactlyInAnyOrder(
                        OperationStatus.PROCESSING, OperationStatus.FAILED, OperationStatus.UNKNOWN);
    }

    @Test
    @DisplayName("PENDING may not jump straight to SUCCEEDED")
    void pendingCannotSucceedDirectly() {
        assertThat(OperationStatus.PENDING.canTransitionTo(OperationStatus.SUCCEEDED)).isFalse();
        assertThat(OperationStatus.PENDING.canTransitionTo(OperationStatus.REQUIRES_RECONCILIATION)).isFalse();
    }

    @Test
    @DisplayName("PROCESSING may resolve, wait to retry, become unknown, or be escalated")
    void processingTransitions() {
        assertThat(OperationStatus.PROCESSING.allowedTransitions())
                .containsExactlyInAnyOrder(
                        OperationStatus.SUCCEEDED,
                        OperationStatus.FAILED,
                        OperationStatus.UNKNOWN,
                        OperationStatus.RETRY_SCHEDULED,
                        OperationStatus.REQUIRES_RECONCILIATION);
    }

    @Test
    @DisplayName("PROCESSING may never go back to PENDING")
    void processingCannotReturnToPending() {
        assertThat(OperationStatus.PROCESSING.canTransitionTo(OperationStatus.PENDING)).isFalse();
    }

    @Test
    @DisplayName("A scheduled retry may be dispatched, fail terminally, or become unknown")
    void retryScheduledTransitions() {
        assertThat(OperationStatus.RETRY_SCHEDULED.allowedTransitions())
                .containsExactlyInAnyOrder(
                        OperationStatus.PROCESSING, OperationStatus.FAILED, OperationStatus.UNKNOWN);
        assertThat(OperationStatus.RETRY_SCHEDULED.canTransitionTo(OperationStatus.SUCCEEDED)).isFalse();
        assertThat(OperationStatus.RETRY_SCHEDULED.isTerminal()).isFalse();
    }

    @Test
    @DisplayName("UNKNOWN is reachable from success, failure and reconciliation paths only")
    void unknownTransitions() {
        assertThat(OperationStatus.UNKNOWN.allowedTransitions())
                .containsExactlyInAnyOrder(
                        OperationStatus.SUCCEEDED,
                        OperationStatus.FAILED,
                        OperationStatus.REQUIRES_RECONCILIATION,
                        OperationStatus.PROCESSING);
    }

    @Test
    @DisplayName("Terminal states are terminal and never transition anywhere")
    void terminalStatesNeverLeave() {
        assertThat(OperationStatus.SUCCEEDED.isTerminal()).isTrue();
        assertThat(OperationStatus.FAILED.isTerminal()).isTrue();
        assertThat(OperationStatus.SUCCEEDED.allowedTransitions()).isEmpty();
        assertThat(OperationStatus.FAILED.allowedTransitions()).isEmpty();

        for (OperationStatus target : OperationStatus.values()) {
            assertThat(OperationStatus.SUCCEEDED.canTransitionTo(target)).isFalse();
            assertThat(OperationStatus.FAILED.canTransitionTo(target)).isFalse();
        }
    }

    @Test
    @DisplayName("Only SUCCEEDED and FAILED are terminal")
    void onlyTwoTerminalStates() {
        Set<OperationStatus> terminal = EnumSet.noneOf(OperationStatus.class);
        for (OperationStatus status : OperationStatus.values()) {
            if (status.isTerminal()) {
                terminal.add(status);
            }
        }
        assertThat(terminal).containsExactlyInAnyOrder(OperationStatus.SUCCEEDED, OperationStatus.FAILED);
    }

    @Test
    @DisplayName("Every non-terminal state has at least one legal move")
    void noDeadEndStates() {
        for (OperationStatus status : OperationStatus.values()) {
            if (!status.isTerminal()) {
                assertThat(status.allowedTransitions())
                        .as("status %s must not be a dead end", status)
                        .isNotEmpty();
            }
        }
    }

    @Test
    @DisplayName("Illegal moves raise an exception naming both states")
    void illegalTransitionIsExplicit() {
        assertThatThrownBy(() -> OperationStatus.SUCCEEDED.requireTransitionTo(OperationStatus.FAILED))
                .isInstanceOf(InvalidOperationTransitionException.class)
                .hasMessageContaining("SUCCEEDED")
                .hasMessageContaining("FAILED");
    }

    @Test
    @DisplayName("A legal move does not raise")
    void legalTransitionIsAccepted() {
        OperationStatus.PROCESSING.requireTransitionTo(OperationStatus.UNKNOWN);
        OperationStatus.PROCESSING.requireTransitionTo(OperationStatus.RETRY_SCHEDULED);
    }

    @Test
    @DisplayName("An ambiguous failure is never retryable, a pre-send transport failure is")
    void retrySafetyByCategory() {
        assertThat(FailureCategory.AMBIGUOUS.isRetryable()).isFalse();
        assertThat(FailureCategory.AMBIGUOUS.isAmbiguous()).isTrue();
        assertThat(FailureCategory.TRANSIENT_PRE_SEND.isRetryable()).isTrue();
        assertThat(FailureCategory.RATE_LIMITED.isRetryable()).isTrue();
        assertThat(FailureCategory.DETERMINISTIC_DECLINE.isRetryable()).isFalse();
        assertThat(FailureCategory.VALIDATION_REJECTED.isRetryable()).isFalse();
        assertThat(FailureCategory.CONFIRMED_NOT_SETTLED.isRetryable()).isFalse();
    }
}
