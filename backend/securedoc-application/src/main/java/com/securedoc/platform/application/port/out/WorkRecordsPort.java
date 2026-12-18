package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;

/** What the records about the work hold that is past an entity's retention years. Reads only: erasing is {@link ErasurePort}'s. */
public interface WorkRecordsPort {

    /** How much is due before a cutoff: cases with every record about them, audit rows, and intake rows. Counts only. */
    record Due(long cases, long auditRows, long intakeRows) {
    }

    /** The cutoff for these years, counted as the database's guard counts them. */
    Instant cutoff(int years);

    /** Every entity of the install. */
    List<TenantId> entities();

    /** Cases whose files went before the cutoff and that have nothing open, oldest first. */
    List<PackageId> dueCases(TenantId tenantId, Instant cutoff, int limit);

    Due due(TenantId tenantId, Instant cutoff);

    /**
     * The cutoff for one run's audit and intake rows: the entity's cutoff, or an earlier one when more rows than one run
     * takes are older. Never later than the cutoff given.
     */
    default Instant batchCutoff(TenantId tenantId, Instant cutoff) {
        return cutoff;
    }
}
