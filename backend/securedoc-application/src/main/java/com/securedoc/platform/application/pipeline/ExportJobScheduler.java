package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

/** Where processing hands a finished case to export (task 0027). Task 0121: always an export job. */
public interface ExportJobScheduler {

    /**
     * Queues one EXPORT job per destination for this case run. Queuing the same run twice adds nothing.
     *
     * @return true when the run was queued now, false when it was already queued (task 0311: the case's PROCESSED
     * footprint row is written once)
     */
    boolean queueCaseExport(TenantId tenantId, PackageId packageId, int exportCycle, CorrelationId correlationId);
}
