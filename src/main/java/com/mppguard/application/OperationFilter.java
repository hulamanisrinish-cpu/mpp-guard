package com.mppguard.application;

import com.mppguard.domain.OperationStatus;

import java.time.Instant;

/**
 * Filter for the operation listing endpoint. Every field is optional; a null
 * field places no restriction.
 *
 * @param query matches the operation reference, provider reference or id prefix
 */
public record OperationFilter(
        OperationStatus status,
        String protocol,
        String query,
        Instant createdFrom,
        Instant createdTo) {
}
