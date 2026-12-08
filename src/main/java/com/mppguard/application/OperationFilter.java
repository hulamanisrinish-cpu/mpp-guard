package com.mppguard.application;

import com.mppguard.domain.OperationStatus;

import java.time.Instant;

/**
 * Filter for the operation listing endpoint. Every field is optional; a null
 * field places no restriction.
 */
public record OperationFilter(
        OperationStatus status,
        String protocol,
        Instant createdFrom,
        Instant createdTo) {
}
