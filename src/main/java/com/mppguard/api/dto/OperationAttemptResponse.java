package com.mppguard.api.dto;

import com.mppguard.domain.AttemptOutcome;
import com.mppguard.domain.FailureCategory;
import com.mppguard.persistence.entity.PaymentOperationAttemptEntity;

import java.time.Instant;
import java.util.UUID;

public record OperationAttemptResponse(
        UUID id,
        int attemptNumber,
        AttemptOutcome outcome,
        FailureCategory failureCategory,
        String providerReference,
        Integer latencyMs,
        Instant startedAt,
        Instant finishedAt) {

    public static OperationAttemptResponse from(PaymentOperationAttemptEntity attempt) {
        return new OperationAttemptResponse(
                attempt.getId(),
                attempt.getAttemptNumber(),
                attempt.getOutcome(),
                attempt.getFailureCategory(),
                attempt.getProviderReference(),
                attempt.getLatencyMs(),
                attempt.getStartedAt(),
                attempt.getFinishedAt());
    }
}
