package com.securedoc.platform.domain.lifecycle;

import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Objects;

/**
 * Tenant-owned lifecycle policy for temporary internal artifacts and final-delivery approval.
 * Customer-delivered redacted output is durable at the configured destination; internal artifacts are temporary.
 * The records about the work (cases, audit, intake; never document content) are kept for {@code recordRetentionYears}
 * after a case ends, then erased.
 */
public record TenantLifecyclePolicy(
        TenantId tenantId,
        int originalRetentionHours,
        int redactedCacheHours,
        int neverExportedHoldHours,
        boolean finalApprovalRequired,
        Instant updatedAt,
        int recordRetentionYears
) {
    /** The records about the work are kept this many years by default, and at least one and at most thirty. */
    public static final int DEFAULT_RECORD_RETENTION_YEARS = 7;
    public static final int MIN_RECORD_RETENTION_YEARS = 1;
    public static final int MAX_RECORD_RETENTION_YEARS = 30;

    public static final int DEFAULT_ORIGINAL_RETENTION_HOURS = 24;
    public static final int DEFAULT_REDACTED_CACHE_HOURS = 24;
    public static final int MIN_NEVER_EXPORTED_HOLD_HOURS = 72;
    public static final int DEFAULT_NEVER_EXPORTED_HOLD_HOURS = 7 * 24;
    /** Task 0115 (owner rule 2026-11-27): no file is kept longer than 7 days, delivered or not, hosted or not. */
    public static final int MAX_KEEP_HOURS = 7 * 24;
    /** Task 0141 (owner Q17): after export both copies follow the Business Admin's keep time, at most 7 days for either. */
    public static final int MAX_REDACTED_CACHE_HOURS = MAX_KEEP_HOURS;
    public static final int MAX_NEVER_EXPORTED_HOLD_HOURS = MAX_KEEP_HOURS;
    public static final int MAX_SUCCESSFUL_EXPORT_CYCLES = 3;

    public TenantLifecyclePolicy {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        if (originalRetentionHours < 1 || originalRetentionHours > MAX_KEEP_HOURS) {
            throw new IllegalArgumentException("originalRetentionHours must be between 1 and " + MAX_KEEP_HOURS);
        }
        if (redactedCacheHours < 1 || redactedCacheHours > MAX_REDACTED_CACHE_HOURS) {
            throw new IllegalArgumentException("redactedCacheHours must be between 1 and " + MAX_REDACTED_CACHE_HOURS);
        }
        if (neverExportedHoldHours < MIN_NEVER_EXPORTED_HOLD_HOURS
                || neverExportedHoldHours > MAX_NEVER_EXPORTED_HOLD_HOURS) {
            throw new IllegalArgumentException("neverExportedHoldHours must be between "
                    + MIN_NEVER_EXPORTED_HOLD_HOURS + " and " + MAX_NEVER_EXPORTED_HOLD_HOURS);
        }
        if (recordRetentionYears < MIN_RECORD_RETENTION_YEARS || recordRetentionYears > MAX_RECORD_RETENTION_YEARS) {
            throw new IllegalArgumentException("Records about the work are kept " + MIN_RECORD_RETENTION_YEARS + " to "
                    + MAX_RECORD_RETENTION_YEARS + " years");
        }
    }

    /** A policy with the default years for the records about the work. */
    public TenantLifecyclePolicy(TenantId tenantId, int originalRetentionHours, int redactedCacheHours,
                                 int neverExportedHoldHours, boolean finalApprovalRequired, Instant updatedAt) {
        this(tenantId, originalRetentionHours, redactedCacheHours, neverExportedHoldHours, finalApprovalRequired,
                updatedAt, DEFAULT_RECORD_RETENTION_YEARS);
    }

    /** The same policy with other years for the records about the work. */
    public TenantLifecyclePolicy withRecordRetentionYears(int years, Instant changedAt) {
        return new TenantLifecyclePolicy(tenantId, originalRetentionHours, redactedCacheHours, neverExportedHoldHours,
                finalApprovalRequired, changedAt, years);
    }

    /**
     * Task 0115: a policy as it was stored, possibly before the 7-day rule (originals had no maximum, a stopped case up to
     * 30 days). A stored value above a maximum counts as that maximum, so files are never kept longer than the rule
     * allows; a value below a minimum counts as the minimum. A new save is still refused out of range.
     */
    public static TenantLifecyclePolicy fromStored(TenantId tenantId, int originalRetentionHours, int redactedCacheHours,
                                                   int neverExportedHoldHours, boolean finalApprovalRequired, Instant updatedAt) {
        return fromStored(tenantId, originalRetentionHours, redactedCacheHours, neverExportedHoldHours,
                finalApprovalRequired, updatedAt, DEFAULT_RECORD_RETENTION_YEARS);
    }

    /** As stored, with the years for the records about the work (the database keeps them in range; read within it). */
    public static TenantLifecyclePolicy fromStored(TenantId tenantId, int originalRetentionHours, int redactedCacheHours,
                                                   int neverExportedHoldHours, boolean finalApprovalRequired,
                                                   Instant updatedAt, int recordRetentionYears) {
        return new TenantLifecyclePolicy(tenantId, within(originalRetentionHours, 1, MAX_KEEP_HOURS),
                within(redactedCacheHours, 1, MAX_REDACTED_CACHE_HOURS),
                within(neverExportedHoldHours, MIN_NEVER_EXPORTED_HOLD_HOURS, MAX_NEVER_EXPORTED_HOLD_HOURS),
                finalApprovalRequired, updatedAt,
                within(recordRetentionYears, MIN_RECORD_RETENTION_YEARS, MAX_RECORD_RETENTION_YEARS));
    }

    private static int within(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static TenantLifecyclePolicy defaults(TenantId tenantId) {
        return new TenantLifecyclePolicy(
                tenantId,
                DEFAULT_ORIGINAL_RETENTION_HOURS,
                DEFAULT_REDACTED_CACHE_HOURS,
                DEFAULT_NEVER_EXPORTED_HOLD_HOURS,
                false,
                Instant.now());
    }
}
