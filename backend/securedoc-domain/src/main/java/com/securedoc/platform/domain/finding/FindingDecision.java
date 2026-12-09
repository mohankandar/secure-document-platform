package com.securedoc.platform.domain.finding;

import java.time.Instant;
import java.util.Objects;

/**
 * Task 0294 (R7): the last decision on a finding, kept for the redaction record. {@code decidedBy} is
 * {@code AUTO:<rule>} for an automatic decision or the deciding person's actor id; {@code heldReason} is why the finding
 * was held for a person at the time (null when it was never held). Never a value.
 */
public record FindingDecision(String decidedBy, Instant decidedAt, String heldReason) {

    public static final String AUTO_PREFIX = "AUTO:";

    public FindingDecision {
        Objects.requireNonNull(decidedBy, "decidedBy must not be null");
        Objects.requireNonNull(decidedAt, "decidedAt must not be null");
    }

    public boolean automatic() {
        return decidedBy.startsWith(AUTO_PREFIX);
    }

    /** The rule of an automatic decision ({@code CONFIDENCE_POLICY}); null for a person's. */
    public String rule() {
        return automatic() ? decidedBy.substring(AUTO_PREFIX.length()) : null;
    }
}
