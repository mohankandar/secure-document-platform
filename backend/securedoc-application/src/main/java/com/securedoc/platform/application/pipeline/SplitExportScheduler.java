package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.UUID;

/** Where derived routing hands a split document to export (task 0027). Task 0121: always a SPLIT_EXPORT job. */
public interface SplitExportScheduler {

    /** Queues one SPLIT_EXPORT job for the derived delivery. Queuing it twice adds nothing. */
    void queueSplitExport(TenantId tenantId, PackageId packageId, DocumentId sourceDocumentId, UUID derivedDeliveryId,
                          IntegrationConnectionId destinationId, int exportCycle, CorrelationId correlationId);

    /**
     * Queues the split's SPLIT_EXPORT job only when the split has no job at all, in any state.
     * For a split found recorded on a rerun: its job may never have been queued (the server stopped in between), or it
     * may be there, held for final approval, where queuing it again would release it.
     *
     * <p>The check and the queuing are two steps. That is safe only because one case's routing runs under one claimed
     * job: call it only from there, never from somewhere without that claim.
     */
    void queueSplitExportIfItHasNoJob(TenantId tenantId, PackageId packageId, DocumentId sourceDocumentId,
                                      UUID derivedDeliveryId, IntegrationConnectionId destinationId, int exportCycle,
                                      CorrelationId correlationId);

    /**
     * Task 0312 (R13): queues one SPLIT_STORE_EXPORT job for the case and cycle, to the case's main destination (the
     * document store). It sends the cycle's splits whose rule also sends to the document store. Queuing it twice adds
     * nothing.
     */
    void queueSplitStoreExport(TenantId tenantId, PackageId packageId, int exportCycle, CorrelationId correlationId);
}
