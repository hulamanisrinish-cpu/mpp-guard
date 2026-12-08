package com.mppguard.application;

import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.port.ProviderResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderOutcomeMapperTest {

    @Test
    @DisplayName("An approval is the only path to SUCCEEDED")
    void approvedSucceeds() {
        ResolvedOutcome outcome = ProviderOutcomeMapper.resolve(new ProviderResult.Approved("sim_123"));

        assertThat(outcome.status()).isEqualTo(OperationStatus.SUCCEEDED);
        assertThat(outcome.failureCategory()).isNull();
        assertThat(outcome.attemptOutcome()).isEqualTo(AttemptOutcome.APPROVED);
        assertThat(outcome.providerReference()).isEqualTo("sim_123");
    }

    @Test
    @DisplayName("A decline is terminal and non-retryable")
    void declinedFails() {
        ResolvedOutcome outcome = ProviderOutcomeMapper.resolve(
                new ProviderResult.Declined("card_declined", "The card was declined"));

        assertThat(outcome.status()).isEqualTo(OperationStatus.FAILED);
        assertThat(outcome.failureCategory()).isEqualTo(FailureCategory.DETERMINISTIC_DECLINE);
        assertThat(outcome.attemptOutcome()).isEqualTo(AttemptOutcome.DECLINED);
    }

    @Test
    @DisplayName("A pre-send transport failure is recorded as retryable")
    void transientFails() {
        ResolvedOutcome outcome = ProviderOutcomeMapper.resolve(
                new ProviderResult.Transient("connection_reset", "reset before send"));

        assertThat(outcome.status()).isEqualTo(OperationStatus.FAILED);
        assertThat(outcome.failureCategory()).isEqualTo(FailureCategory.TRANSIENT_PRE_SEND);
        assertThat(outcome.failureCategory().isRetryable()).isTrue();
    }

    @Test
    @DisplayName("A timeout becomes UNKNOWN and never FAILED")
    void uncertainBecomesUnknown() {
        ResolvedOutcome outcome = ProviderOutcomeMapper.resolve(
                new ProviderResult.Uncertain("read timeout after request was sent"));

        assertThat(outcome.status()).isEqualTo(OperationStatus.UNKNOWN);
        assertThat(outcome.status()).isNotEqualTo(OperationStatus.FAILED);
        assertThat(outcome.status().isTerminal()).isFalse();
        assertThat(outcome.failureCategory()).isEqualTo(FailureCategory.AMBIGUOUS);
        assertThat(outcome.failureCategory().isRetryable()).isFalse();
        assertThat(outcome.attemptOutcome()).isEqualTo(AttemptOutcome.UNCERTAIN);
        assertThat(outcome.providerReference()).isNull();
    }

    @Test
    @DisplayName("No provider result can produce a SUCCEEDED status without an approval")
    void onlyApprovalSucceeds() {
        assertThat(ProviderOutcomeMapper.resolve(new ProviderResult.Declined("x", "y")).status())
                .isNotEqualTo(OperationStatus.SUCCEEDED);
        assertThat(ProviderOutcomeMapper.resolve(new ProviderResult.Transient("x", "y")).status())
                .isNotEqualTo(OperationStatus.SUCCEEDED);
        assertThat(ProviderOutcomeMapper.resolve(new ProviderResult.Uncertain("x")).status())
                .isNotEqualTo(OperationStatus.SUCCEEDED);
    }
}
