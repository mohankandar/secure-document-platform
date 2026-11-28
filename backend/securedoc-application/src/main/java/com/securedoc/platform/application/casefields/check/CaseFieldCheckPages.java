package com.securedoc.platform.application.casefields.check;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.ReviewPageRenderPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.io.InputStream;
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
        if (!checks.held(tenantId, packageId)) {
            throw new IllegalStateException("The case-field check of this case is not waiting for a person");
        }
        Document document = documents.findByIdAndTenantId(documentId, tenantId)
                .filter(d -> d.packageId().equals(packageId))
                .orElseThrow(() -> new NotFoundException("Document", documentId.toString()));
        if (page < 1 || (document.pageCount() > 0 && page > document.pageCount())) {
            throw new NotFoundException("Page", String.valueOf(page));
        }
        Artifact redacted = artifacts.findByDocumentIdAndTenantId(document.id(), tenantId).stream()
                .filter(a -> a.artifactType() == ArtifactType.REDACTED && a.isAvailable() && a.storageReference() != null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("The redacted copy of this document is not available"));
        try (InputStream in = storage.retrieve(redacted.storageReference())) {
            return renderer.render(in, page);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("The redacted copy could not be read", e);
        }
    }
}
