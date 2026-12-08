package com.mppguard.application;

import com.mppguard.persistence.entity.PaymentOperationEntity;

/**
 * Result of a create request.
 *
 * @param replayed true when this response is a replay of an earlier request
 *                 with the same idempotency key, rather than a new operation
 */
public record CreateOperationResult(PaymentOperationEntity operation, boolean replayed) {
}
