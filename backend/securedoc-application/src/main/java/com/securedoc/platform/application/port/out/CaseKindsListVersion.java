package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.Optional;

/**
 * Task 0317 (design chat 9 Dec 16:36; R7, R15): the version of the kinds list that searched a case
 * ({@code document_packages.kinds_list_version}, changelog 119), so the redaction record can say which list decided it.
 */
public interface CaseKindsListVersion {

    /** Writes the version for the case (the latest search of the case wins). */
    void record(TenantId tenantId, PackageId packageId, String version);

    /** The version that searched the case; empty for a case searched before task 0317. */
    Optional<String> of(TenantId tenantId, PackageId packageId);
}
