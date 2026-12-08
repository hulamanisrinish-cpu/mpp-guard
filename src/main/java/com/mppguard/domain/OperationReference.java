package com.mppguard.domain;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Human-readable, unique operation reference.
 *
 * <p>Server-generated on purpose: a client-supplied identity would let two
 * callers claim the same reference, and the reference is what an operator reads
 * when reconciling. Uniqueness is additionally enforced by a database
 * constraint, so a collision (astronomically unlikely) fails loudly instead of
 * silently overwriting.
 */
public final class OperationReference {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private OperationReference() {
    }

    public static String generate(Instant now) {
        return "MPP-" + DATE.format(now) + "-" + UUID.randomUUID().toString().replace("-", "");
    }
}
