package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;

/**
 * Task 0115 (owner rule 2026-11-27, answer 2026-11-28): a case waiting to deliver after a failure is stopped and its files
 * deleted 7 days after that failure. This port reads the cases whose export has failed and is still open, and stops their
 * export jobs when the time has come.
 */
public interface UndeliveredExports {

    /** A case with an open export job that has failed at least once; {@code firstFailedAt} is its earliest failure. */
    record Failing(TenantId tenantId, PackageId packageId, Instant firstFailedAt) {
    }

    /**
     * Cases of every entity whose current batch is not delivered and that have an open export job (master or split) with a
     * failure, oldest failure first. A case whose files were already deleted is not listed.
     */
    List<Failing> failing(int limit);

    /**
     * Stops the case's open export jobs that are not running now (a running attempt finishes first, and the next sweep
     * stops it). Returns how many were stopped.
     */
    int stopOpenExports(TenantId tenantId, PackageId packageId);

    /** No export is ever listed: the rules from before (unit fakes). */
    static UndeliveredExports none() {
        return new UndeliveredExports() {
            @Override public List<Failing> failing(int limit) { return List.of(); }
            @Override public int stopOpenExports(TenantId tenantId, PackageId packageId) { return 0; }
        };
    }
}
