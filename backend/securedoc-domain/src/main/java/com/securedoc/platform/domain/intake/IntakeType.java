package com.securedoc.platform.domain.intake;

/**
 * Task 0307 (R12): what kind of work an intake source brings. LIVE is today's work; MIGRATION is documents
 * from the old system, already delivered years ago, which must not be routed again under a live rule.
 * A source and a case without a recorded type are LIVE (today's behaviour exactly).
 */
public enum IntakeType {
    LIVE, MIGRATION;

    /** Reads a stored value; a missing value is LIVE, an unknown one is refused (fail closed). */
    public static IntakeType fromStored(String value) {
        if (value == null || value.isBlank()) return LIVE;
        return IntakeType.valueOf(value.trim());
    }
}
