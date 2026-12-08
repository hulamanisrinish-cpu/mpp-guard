package com.mppguard.api.dto;

import com.mppguard.domain.FailureCategory;
import com.mppguard.domain.OperationStatus;
import com.mppguard.persistence.entity.PaymentOperationEntity;

import java.time.Instant;
import java.util.UUID;

public record PaymentOperationResponse(
        UUID id,
        String reference,
        String protocol,
        OperationStatus status,
        long amount,
        String currency,
        String providerReference,
        FailureCategory failureCategory,
        String failureReason,
        int retryCount,
        Instant createdAt,
        Instant updatedAt,
        boolean replayed) {

    public static PaymentOperationResponse from(PaymentOperationEntity operation, boolean replayed) {
        return new PaymentOperationResponse(
                operation.getId(),
                operation.getOperationReference(),
                operation.getProtocol(),
                operation.getStatus(),
                operation.getAmount(),
                operation.getCurrency(),
                operation.getProviderReference(),
                operation.getFailureCategory(),
                operation.getFailureReason(),
                operation.getRetryCount(),
                operation.getCreatedAt(),
                operation.getUpdatedAt(),
                replayed);
    }
}
