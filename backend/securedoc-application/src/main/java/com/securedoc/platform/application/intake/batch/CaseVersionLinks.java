package com.securedoc.platform.application.intake.batch;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;

import java.util.Objects;
import java.util.UUID;

/**
 * Task 0124, "Link as new version" (CASE_VERSIONS.md section 6): a file with the name of a document of the case but other
 * bytes and no id came as a new document marked "possible version". A person links it as the next version of that
 * document. Nothing else changes: the file was processed in full either way, and a batch already delivered stays as it
 * was delivered (the link shows in the case's history and in a later export's versions). Not on a rejected or cancelled
 * case. The audit line names ids and the version only.
 */
public class CaseVersionLinks {

    private final CaseBatchStore batches;
    private final AuditService audit;

    public CaseVersionLinks(CaseBatchStore batches, AuditService audit) {
        this.batches = Objects.requireNonNull(batches);
        this.audit = Objects.requireNonNull(audit);
    }

    /** @param status the case's status, read with the person's own access to it */
    public CaseBatchStore.Linked link(AuthenticatedPrincipal principal, PackageId packageId, PackageStatus status,
                                      UUID documentId, CorrelationId correlationId) {
        if (status == PackageStatus.REJECTED || status == PackageStatus.CANCELLED) {
            throw new ValidationException(LvErrorCode.REV_002, "The case is closed; its documents can't be linked");
        }
        CaseBatchStore.Linked linked = batches.linkAsVersion(principal.tenantId(), packageId, documentId)
                .orElseThrow(() -> new ValidationException(LvErrorCode.REV_001,
                        "The document is not a possible version any more (linked meanwhile, or the document it may follow is gone)"));
        audit.recordSuccess(principal.tenantId(), principal.actorId(), AuditAction.DOCUMENT_LINKED_AS_VERSION, "DocumentPackage",
                packageId.toString(), correlationId, "Linked as new version: document=" + documentId + " version="
                        + linked.version() + " follows=" + linked.replacesDocumentId());
        return linked;
    }
}
