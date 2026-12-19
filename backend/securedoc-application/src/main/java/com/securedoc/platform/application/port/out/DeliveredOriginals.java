package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;

import java.util.Optional;

/**
 * Whether a file was already delivered: an original of the same entity with the same SHA-256, in a case that was
 * delivered. Only the entity's own cases are ever read. A case whose files were deleted after its retention is no longer
 * found.
 */
public interface DeliveredOriginals {

    /**
     * The delivered case (other than {@code except}) holding an original with this checksum; the one delivered last when
     * there are several.
     */
    Optional<PackageId> deliveredCaseHolding(TenantId tenantId, Checksum checksum, PackageId except);
}
