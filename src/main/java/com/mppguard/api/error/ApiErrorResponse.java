package com.mppguard.api.error;

import java.time.Instant;
import java.util.List;

/**
 * Consistent error envelope for every failed request.
 *
 * @param code machine-readable; safe to branch on
 * @param message human-readable, never contains credentials or stack traces
 * @param details per-field validation problems, empty when not applicable
 */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        ErrorCode code,
        String message,
        String path,
        List<FieldDetail> details) {

    public record FieldDetail(String field, String message) {
    }
}
