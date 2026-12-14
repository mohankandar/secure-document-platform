package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Optional;

/**
 * Task 0154 (owner 30 Nov 2026): scans in ATTENTION_REQUIRED that never became a case wait for IT like an undelivered
 * case; they are counted in the daily "Stuck cases" summary and the report's "Waiting for IT" line. Empty when the count
 * is not known (the scanner's own service is not reachable, or not connected yet): never shown as 0.
 */
@FunctionalInterface
public interface ScanAttentionPort {

    Optional<Waiting> waiting(TenantId entity);

    /**
     * Task 0203 (owner 1 Dec 2026 10:00, design chat 0154 question 2): whether the entity has any scanner source (a Scan
     * Bridge set up to send here, enabled or not). With none, the report leaves its scan part out instead of "scans not
     * known". When this can't be told: true (the report says "not known", as before).
     */
    default boolean anyScanner(TenantId entity) {
        return true;
    }

    /** How many scans wait for IT and since when the oldest waits (null when none). */
    record Waiting(long count, Instant oldest) {
        public Waiting {
            if (count < 0) throw new IllegalArgumentException("count");
        }
    }

    ScanAttentionPort NOT_KNOWN = entity -> Optional.empty();
}
