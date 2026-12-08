package com.mppguard.application;

import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.port.ProviderResult;

/**
 * Maps a provider result onto a lifecycle state and an attempt outcome.
 *
 * <p>Kept as a pure function in the application layer so the safety rule can be
 * unit-tested without Spring or a database:
 *
 * <ul>
 *   <li>{@code Uncertain} always becomes {@link OperationStatus#UNKNOWN} with an
 *       {@link FailureCategory#AMBIGUOUS} category. It can never become
 *       {@code FAILED}, because a timeout does not prove that money did not move.</li>
 *   <li>Only {@code Approved} reaches {@code SUCCEEDED}.</li>
 * </ul>
 *
 * <p>Retry scheduling is deliberately <em>not</em> decided here: the mapper says
 * "this attempt failed retryably", and the execution service applies the bounded
 * retry policy.
 */
public final class ProviderOutcomeMapper {

    private ProviderOutcomeMapper() {
    }

    public static ResolvedOutcome resolve(ProviderResult result) {
        return switch (result) {
            case ProviderResult.Approved approved -> new ResolvedOutcome(
                    OperationStatus.SUCCEEDED, null, null,
                    AttemptOutcome.APPROVED, approved.providerReference());
            case ProviderResult.Declined declined -> new ResolvedOutcome(
                    OperationStatus.FAILED, FailureCategory.DETERMINISTIC_DECLINE,
                    declined.message(), AttemptOutcome.DECLINED, null);
            case ProviderResult.RateLimited rateLimited -> new ResolvedOutcome(
                    OperationStatus.FAILED, FailureCategory.RATE_LIMITED,
                    rateLimited.message(), AttemptOutcome.TRANSIENT_FAILURE, null);
            case ProviderResult.Transient transientFailure -> new ResolvedOutcome(
                    OperationStatus.FAILED, FailureCategory.TRANSIENT_PRE_SEND,
                    transientFailure.message(), AttemptOutcome.TRANSIENT_FAILURE, null);
            case ProviderResult.Uncertain uncertain -> uncertain(uncertain.reason());
        };
    }

    /** The only supported way to build an unknown outcome. */
    public static ResolvedOutcome uncertain(String reason) {
        return new ResolvedOutcome(OperationStatus.UNKNOWN, FailureCategory.AMBIGUOUS, reason,
                AttemptOutcome.UNCERTAIN, null);
    }
}
