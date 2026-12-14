package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.delivery.DeliveryAttempt;
import com.securedoc.platform.domain.delivery.DeliverySubmission;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.Optional;

public interface DeliverySubmissionRepository {
    /** The case's own submission of the cycle (task 0312: never its SPLITS part). */
    Optional<DeliverySubmission> findByTenantIdAndPackageIdAndExportCycle(TenantId tenantId, PackageId packageId, int exportCycle);

    /** Task 0312: the cycle's SPLITS part (the splits also sent to the document store), if it was made. */
    default Optional<DeliverySubmission> findSplitsPart(TenantId tenantId, PackageId packageId, int exportCycle) {
        throw new UnsupportedOperationException("This store keeps no SPLITS parts");
    }
    void save(DeliverySubmission submission);
    void saveAttempt(DeliveryAttempt attempt);
}
