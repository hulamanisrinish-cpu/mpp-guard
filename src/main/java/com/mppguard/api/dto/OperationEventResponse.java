package com.mppguard.api.dto;

import com.mppguard.domain.OperationStatus;
import com.mppguard.domain.TransitionActor;
import com.mppguard.persistence.entity.PaymentOperationEventEntity;

import java.time.Instant;

public record OperationEventResponse(
        Long id,
        OperationStatus fromStatus,
        OperationStatus toStatus,
        TransitionActor actor,
        String reasonCode,
        Instant occurredAt) {

    public static OperationEventResponse from(PaymentOperationEventEntity event) {
        return new OperationEventResponse(
                event.getId(),
                event.getFromStatus(),
                event.getToStatus(),
                event.getActor(),
                event.getReasonCode(),
                event.getOccurredAt());
    }
}
