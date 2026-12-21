package com.securedoc.platform.application.casefields.check;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.ReviewPageRenderPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Task 0107 (owner 2026-11-26 21:44): the case-field check shows the <b>redacted</b> copy beside the fields, never the
 * original. One page of a document's redacted file, as an image; refused when the case has no held check, so the page
 * is shown only while a person decides.
 */
public final class CaseFieldCheckPages {

    private final CaseFieldCheckService checks;
    private final DocumentRepository documents;
    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final ReviewPageRenderPort renderer;

    public CaseFieldCheckPages(CaseFieldCheckService checks, DocumentRepository documents, ArtifactRepository artifacts,
                               StoragePort storage, ReviewPageRenderPort renderer) {
        this.checks = Objects.requireNonNull(checks);
        this.documents = Objects.requireNonNull(documents);
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.renderer = Objects.requireNonNull(renderer);
    }

    public ReviewPageRenderPort.RenderedPage page(TenantId tenantId, PackageId packageId, DocumentId documentId, int page) {
        Artifact redacted = redactedPage(tenantId, packageId, documentId, page);
        try (InputStream in = storage.retrieve(redacted.storageReference())) {
            return renderer.render(in, page);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("The redacted copy could not be read", e);
        }
    }

    /** Task 0156 (D20): finds a value's place on a page of the redacted copy. */
    private com.securedoc.platform.application.port.out.PdfValueBoxesPort valueBoxes;

    public CaseFieldCheckPages withValueBoxes(com.securedoc.platform.application.port.out.PdfValueBoxesPort valueBoxes) {
        this.valueBoxes = Objects.requireNonNull(valueBoxes);
        return this;
    }

    /**
     * Task 0156 (D20): where a field's value stands on one page of a document's redacted copy, for the highlight: the
     * value read in the field's own place when it differs (Close, Different), else the entered value. Read again from the
     * documents, in memory; no box when it can't be found (the page is shown without one).
     */
    public List<com.securedoc.platform.application.port.out.PdfValueBoxesPort.Box> marks(
            TenantId tenantId, PackageId packageId, BusinessRecordId record, DocumentId documentId, int page,
            String fieldKey) {
        Artifact redacted = redactedPage(tenantId, packageId, documentId, page);
        if (valueBoxes == null) return List.of();
        CaseFieldCheckService.Checked checked = checks.check(tenantId, packageId, record);
        List<String> values = new ArrayList<>();
        for (CaseFieldDocumentCheck.FieldOutcome field : checked.result().fields()) {
            if (!field.key().equals(fieldKey)) continue;
            for (CaseFieldDocumentCheck.DocumentResult r : field.documents()) {
                if (!r.documentId().equals(documentId.value())) continue;
                if (r.found() != null) values.add(r.found());
                else if (r.result() == CaseFieldDocumentCheck.Result.MATCHES) {
                    checked.fields().stream().filter(f -> f.key().equals(fieldKey)).findFirst()
                            .ifPresent(f -> values.addAll(f.values()));
                }
            }
        }
        List<com.securedoc.platform.application.port.out.PdfValueBoxesPort.Box> out = new ArrayList<>();
        for (String value : values) {
            try (InputStream in = storage.retrieve(redacted.storageReference())) {
                out.addAll(valueBoxes.find(in, page, value));
            } catch (java.io.IOException e) {
                throw new IllegalStateException("The redacted copy could not be read", e);
            }
        }
        return out;
    }

    private Artifact redactedPage(TenantId tenantId, PackageId packageId, DocumentId documentId, int page) {
        // A document that is not in the case is not found, whatever the case's state.
        Document document = documents.findByIdAndTenantId(documentId, tenantId)
                .filter(d -> d.packageId().equals(packageId))
                .orElseThrow(() -> new NotFoundException("Document", documentId.toString()));
        if (!checks.held(tenantId, packageId)) {
            throw new IllegalStateException("The case-field check of this case is not waiting for a person");
        }
        if (page < 1 || (document.pageCount() > 0 && page > document.pageCount())) {
            throw new NotFoundException("Page", String.valueOf(page));
        }
        return artifacts.findByDocumentIdAndTenantId(document.id(), tenantId).stream()
                .filter(a -> a.artifactType() == ArtifactType.REDACTED && a.isAvailable() && a.storageReference() != null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("The redacted copy of this document is not available"));
    }
}
