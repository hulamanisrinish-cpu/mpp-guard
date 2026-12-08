package com.mppguard.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Request body for creating a payment operation.
 *
 * <p>The idempotency key is deliberately <em>not</em> part of the body: it is a
 * transport concern carried in the {@code Idempotency-Key} header, and keeping
 * it out of the fingerprint means a key cannot accidentally influence identity.
 */
public record CreatePaymentOperationRequest(

        @NotNull(message = "is required")
        @Positive(message = "must be greater than zero")
        @Max(value = 999_999_999L, message = "must not exceed 999999999")
        Long amount,

        @NotBlank(message = "is required")
        @Pattern(regexp = "^[A-Z]{3}$", message = "must be a 3-letter uppercase ISO-4217 code")
        String currency,

        @Pattern(regexp = "^[a-z0-9][a-z0-9-]{0,49}$",
                message = "must be a lowercase protocol identifier")
        String protocol) {

    public CreatePaymentOperationRequest {
        protocol = (protocol == null || protocol.isBlank()) ? "simulated" : protocol;
    }
}
