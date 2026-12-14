package com.securedoc.platform.domain.routing;

import com.securedoc.platform.domain.intake.IntakeType;

import java.util.Objects;

/** Task 0307 (R12): which cases a split-routing rule applies to, by the case's intake type. */
public enum RuleScope {
    /** The default, and every rule made before 0307: live cases only. */
    LIVE_ONLY,
    MIGRATION_ONLY,
    BOTH;

    public boolean covers(IntakeType caseType) {
        Objects.requireNonNull(caseType, "Case intake type is required");
        return switch (this) {
            case LIVE_ONLY -> caseType == IntakeType.LIVE;
            case MIGRATION_ONLY -> caseType == IntakeType.MIGRATION;
            case BOTH -> true;
        };
    }

    /** Reads a stored value; a missing value is LIVE_ONLY, an unknown one is refused (fail closed). */
    public static RuleScope fromStored(String value) {
        if (value == null || value.isBlank()) return LIVE_ONLY;
        return RuleScope.valueOf(value.trim());
    }
}
