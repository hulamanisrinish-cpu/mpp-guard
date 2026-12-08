package com.mppguard.application;

import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;

/**
 * The lifecycle consequence of one provider result.
 *
 * @param status            the state the operation reaches if no retry is scheduled
 * @param failureCategory   why it failed, or null on success
 * @param reason            human-readable failure detail
 * @param attemptOutcome    what to store on the attempt row
 * @param providerReference provider-side identifier, present only on approval
 */
public record ResolvedOutcome(
        OperationStatus status,
        FailureCategory failureCategory,
        String reason,
        AttemptOutcome attemptOutcome,
        String providerReference) {

    /** True when the failure provably had no payment side effect and may be retried. */
    public boolean isRetryableFailure() {
        return status == OperationStatus.FAILED
                && failureCategory != null
                && failureCategory.isRetryable();
    }
}
