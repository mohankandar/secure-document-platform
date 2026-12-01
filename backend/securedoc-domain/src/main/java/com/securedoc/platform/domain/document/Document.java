package com.securedoc.platform.domain.document;

import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Entity representing a single document within a package.
 * Owns pages and tracks processing lifecycle.
 */
public final class Document {

    private final DocumentId id;
    private final TenantId tenantId;
    private final PackageId packageId;
    private final FileName fileName;
    private final MimeType mimeType;
    private final long sizeBytes;
    private final Checksum checksum;
    private final DocumentType documentType;
    private final Instant uploadedAt;
    private DocumentStatus status;
    private final List<Page> pages;
    private final SensitivityLevel sensitivityLevel;
    private Instant updatedAt;

    private Document(DocumentId id, TenantId tenantId, PackageId packageId, FileName fileName,
                     MimeType mimeType, long sizeBytes, Checksum checksum,
                     DocumentType documentType, Instant uploadedAt, SensitivityLevel sensitivityLevel) {
        this.id = id;
        this.tenantId = tenantId;
        this.packageId = packageId;
        this.fileName = fileName;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.checksum = checksum;
        this.documentType = documentType;
        this.uploadedAt = uploadedAt;
        this.status = DocumentStatus.UPLOADED;
        this.pages = new ArrayList<>();
        this.sensitivityLevel = sensitivityLevel == null ? SensitivityLevel.STANDARD : sensitivityLevel;
        this.updatedAt = uploadedAt;
    }

    public static Document create(TenantId tenantId, PackageId packageId, FileName fileName,
                                   MimeType mimeType, long sizeBytes, Checksum checksum,
                                   DocumentType documentType) {
        return create(tenantId, packageId, fileName, mimeType, sizeBytes, checksum, documentType,
                SensitivityLevel.STANDARD);
    }

    /** Creates a document with the level the source system sent for it (task 0021); kept as given. */
    public static Document create(TenantId tenantId, PackageId packageId, FileName fileName,
                                   MimeType mimeType, long sizeBytes, Checksum checksum,
                                   DocumentType documentType, SensitivityLevel sensitivityLevel) {
        return createWithId(DocumentId.generate(), tenantId, packageId, fileName, mimeType, sizeBytes, checksum,
                documentType, sensitivityLevel);
    }

    /**
     * Task 0104: a document of a case's next batch, under the id its batch classification gave it up front (so a later
     * file of the same batch can name it as the version it follows). Otherwise as {@code create}.
     */
    public static Document createWithId(DocumentId id, TenantId tenantId, PackageId packageId, FileName fileName,
                                        MimeType mimeType, long sizeBytes, Checksum checksum,
                                        DocumentType documentType, SensitivityLevel sensitivityLevel) {
        Objects.requireNonNull(id, "DocumentId must not be null");
        Objects.requireNonNull(sensitivityLevel, "Sensitivity level must not be null");
        Objects.requireNonNull(tenantId, "TenantId must not be null");
        Objects.requireNonNull(packageId, "PackageId must not be null");
        Objects.requireNonNull(fileName, "FileName must not be null");
        Objects.requireNonNull(mimeType, "MimeType must not be null");
        Objects.requireNonNull(checksum, "Checksum must not be null");
        Objects.requireNonNull(documentType, "DocumentType must not be null");
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("Size bytes must be >= 0, got: " + sizeBytes);
        }

        return new Document(id, tenantId, packageId, fileName, mimeType,
                sizeBytes, checksum, documentType, Instant.now(), sensitivityLevel);
    }

    public static Document reconstitute(DocumentId id, TenantId tenantId, PackageId packageId,
                                         FileName fileName, MimeType mimeType, long sizeBytes,
                                         Checksum checksum, DocumentType documentType,
                                         Instant uploadedAt, DocumentStatus status,
                                         List<Page> pages, Instant updatedAt) {
        return reconstitute(id, tenantId, packageId, fileName, mimeType, sizeBytes, checksum, documentType,
                uploadedAt, status, pages, updatedAt, SensitivityLevel.STANDARD);
    }

    /** Reconstitutes a document with its stored sensitivity level. */
    public static Document reconstitute(DocumentId id, TenantId tenantId, PackageId packageId,
                                         FileName fileName, MimeType mimeType, long sizeBytes,
                                         Checksum checksum, DocumentType documentType,
                                         Instant uploadedAt, DocumentStatus status,
                                         List<Page> pages, Instant updatedAt, SensitivityLevel sensitivityLevel) {
        Document doc = new Document(id, tenantId, packageId, fileName, mimeType,
                sizeBytes, checksum, documentType, uploadedAt, sensitivityLevel);
        doc.status = status;
        doc.pages.addAll(pages);
        doc.updatedAt = updatedAt;
        return doc;
    }

    public void startExtraction() {
        if (status != DocumentStatus.UPLOADED) {
            throw new IllegalStateException("Cannot start extraction in status: " + status);
        }
        status = DocumentStatus.EXTRACTING;
        updatedAt = Instant.now();
    }

    public void completeExtraction(List<Page> extractedPages) {
        Objects.requireNonNull(extractedPages, "Pages must not be null");
        if (status != DocumentStatus.EXTRACTING) {
            throw new IllegalStateException("Cannot complete extraction in status: " + status);
        }
        pages.clear();
        pages.addAll(extractedPages);
        status = DocumentStatus.DETECTING;
        updatedAt = Instant.now();
    }

    public void startRedaction() {
        if (status != DocumentStatus.DETECTING) {
            throw new IllegalStateException("Cannot start redaction in status: " + status);
        }
        status = DocumentStatus.REDACTING;
        updatedAt = Instant.now();
    }

    public void completeProcessing() {
        if (status != DocumentStatus.REDACTING && status != DocumentStatus.DETECTING) {
            throw new IllegalStateException("Cannot complete processing in status: " + status);
        }
        status = DocumentStatus.PROCESSED;
        updatedAt = Instant.now();
    }


    /** Prepares a successfully processed document for another processing cycle using the retained original. */
    public void prepareForReprocessing() {
        if (status != DocumentStatus.PROCESSED) {
            throw new IllegalStateException("Only a processed document can be reprocessed");
        }
        pages.clear();
        status = DocumentStatus.UPLOADED;
        updatedAt = Instant.now();
    }

    /** Resets only a technically failed document so the retained original can be retried. */
    public void prepareForTechnicalRetry() {
        if (status != DocumentStatus.FAILED) {
            throw new IllegalStateException("Only a failed document can be retried");
        }
        pages.clear();
        status = DocumentStatus.UPLOADED;
        updatedAt = Instant.now();
    }

    /**
     * Resets work that was interrupted by process/node loss so it can be replayed from the retained original.
     * Only transient in-flight states are eligible; completed, failed, or review-held documents are never
     * silently rewound by HA recovery.
     */
    public void recoverInterruptedProcessing() {
        if (status != DocumentStatus.EXTRACTING
                && status != DocumentStatus.DETECTING
                && status != DocumentStatus.REDACTING) {
            throw new IllegalStateException("Cannot recover interrupted processing in status: " + status);
        }
        pages.clear();
        status = DocumentStatus.UPLOADED;
        updatedAt = Instant.now();
    }

    /**
     * Replays a document whose status reached PROCESSED but whose required redacted output did not
     * become durably available before the process died. Callers must verify that output is missing.
     */
    public void recoverMissingProcessedOutput() {
        if (status != DocumentStatus.PROCESSED) {
            throw new IllegalStateException("Only a processed document with missing output can be recovered");
        }
        pages.clear();
        status = DocumentStatus.UPLOADED;
        updatedAt = Instant.now();
    }

    /**
     * Prepares a failed document for full-document manual redaction without discarding
     * the extraction/OCR page metadata needed for page-safe rendering and verification.
     */
    /**
     * Task 0151: a failed document whose pages were never read (it stopped before or while its text was read) gets
     * them from its kept original, so a person can redact it by hand. Only while FAILED and with no known pages.
     */
    public void knowPagesFromOriginal(List<Page> originalPages) {
        Objects.requireNonNull(originalPages, "Pages must not be null");
        if (status != DocumentStatus.FAILED) {
            throw new IllegalStateException("Only a failed document takes its pages from the original");
        }
        if (!pages.isEmpty()) {
            throw new IllegalStateException("The document's pages are already known");
        }
        if (originalPages.isEmpty()) {
            throw new IllegalArgumentException("The original has no pages");
        }
        pages.addAll(originalPages);
        updatedAt = Instant.now();
    }

    public void prepareForManualFallback() {
        if (status != DocumentStatus.FAILED) {
            throw new IllegalStateException("Only a failed document can enter manual fallback");
        }
        if (pages.isEmpty()) {
            throw new IllegalStateException("Manual fallback requires known source pages");
        }
        status = DocumentStatus.REDACTING;
        updatedAt = Instant.now();
    }

    public void fail() {
        status = DocumentStatus.FAILED;
        updatedAt = Instant.now();
    }

    // --- Accessors ---

    public DocumentId id() {
        return id;
    }

    public TenantId tenantId() {
        return tenantId;
    }

    public PackageId packageId() {
        return packageId;
    }

    public FileName fileName() {
        return fileName;
    }

    public MimeType mimeType() {
        return mimeType;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    public Checksum checksum() {
        return checksum;
    }

    public DocumentType documentType() {
        return documentType;
    }

    public Instant uploadedAt() {
        return uploadedAt;
    }

    public DocumentStatus status() {
        return status;
    }

    public List<Page> pages() {
        return Collections.unmodifiableList(pages);
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /** The document's own level as the source system sent it; {@link SensitivityLevel#STANDARD} when none. */
    public SensitivityLevel sensitivityLevel() {
        return sensitivityLevel;
    }

    /** The higher of this document's level and its case's level ({@link SensitivityLevel#effective}). */
    public SensitivityLevel effectiveSensitivityLevel(SensitivityLevel caseLevel) {
        return SensitivityLevel.effective(sensitivityLevel, caseLevel);
    }

    public int pageCount() {
        return pages.size();
    }
}
