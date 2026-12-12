package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.detection.clerk.ClerkService.Counts;
import com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;

/** Task 0336: what the CLERK job needs from the clerk ({@link ClerkStep}); the staged pipeline knows only this. */
public interface ClerkJob {

    /** In the gathering's transaction: whether the document has an item the clerk would be asked about. */
    boolean hasAskedItems(TenantId tenantId, DocumentId documentId);

    /** Before the job's transaction: the questions and the clerk's replies. */
    Prepared ask(TenantId tenantId, DocumentId documentId);

    /** In the job's transaction: the decisions applied. */
    Counts apply(TenantId tenantId, DocumentId documentId, Prepared prepared);
}
