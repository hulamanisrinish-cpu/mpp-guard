package com.mppguard.api.dto;

import com.mppguard.domain.ReconciliationOutcome;
import com.mppguard.domain.ReconciliationTrigger;
import com.mppguard.persistence.entity.PaymentOperationReconciliationEntity;

import java.time.Instant;
import java.util.UUID;

public record ReconciliationResponse(
        UUID id,
        int number,
        ReconciliationOutcome outcome,
        ReconciliationTrigger source,
        String providerReference,
        String detail,
        Instant startedAt,
        Instant finishedAt) {

    public static ReconciliationResponse from(PaymentOperationReconciliationEntity entity) {
        return new ReconciliationResponse(
                entity.getId(),
                entity.getReconciliationNumber(),
                entity.getOutcome(),
                entity.getSource(),
                entity.getProviderReference(),
                entity.getDetail(),
                entity.getStartedAt(),
                entity.getFinishedAt());
    }
}
