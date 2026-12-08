package com.mppguard.application;

import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;

/** The lifecycle consequences of a single provider result. */
public record ResolvedOutcome(
        OperationStatus status,
        FailureCategory failureCategory,
        String reason,
        AttemptOutcome attemptOutcome,
        String providerReference) {
}
