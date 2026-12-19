package com.securedoc.platform.application.service;

import com.securedoc.platform.domain.document.CaseLimits;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.intake.command.UploadDocumentCommand;
import com.securedoc.platform.application.licensing.IntakeLicence;
import com.securedoc.platform.application.intake.command.UploadDocumentResult;
import com.securedoc.platform.application.port.in.UploadDocumentUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.FileScanPort;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PdfIntakeValidationPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.event.DocumentUploadedEvent;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.tenant.Capability;
import com.securedoc.platform.domain.tenant.Tenant;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Application service implementing the upload-document use case.
 */
public final class UploadDocumentService implements UploadDocumentUseCase {

    private final TenantContextService tenantContextService;
    private final CapabilityEnforcementService capabilityEnforcement;
    private final PackageRepository packageRepository;
    private final IntakeLicence intakeLicence;
    private final DocumentRepository documentRepository;
    private final ArtifactRepository artifactRepository;
    private final StoragePort storagePort;
    private final ChecksumPort checksumPort;
    private final DomainEventPublisher eventPublisher;
    private final AuditService auditService;
    /** Task 0023 D4: the readable-PDF check machine intake uses. */
    private final PdfIntakeValidationPort pdfValidationPort;
    private final ErasurePort erasure;

    private com.securedoc.platform.domain.document.FileSizeLimit fileSizeLimit = com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT;

    private FileScanPort fileScan = FileScanPort.OFF;
    private com.securedoc.platform.application.port.out.DeliveredOriginals deliveredOriginals;

    /** Refuses a file already delivered in another case of the entity; without it, not checked. */
    public UploadDocumentService withDeliveredOriginals(com.securedoc.platform.application.port.out.DeliveredOriginals port) {
        this.deliveredOriginals = Objects.requireNonNull(port);
        return this;
    }

    /** The installation's antivirus; without it, files are not scanned. */
    private com.securedoc.platform.application.port.out.WorkCopyPort workCopies;

    /** Work copies for a watched-folder file taken in here unchecked (a drop resumed after a restart). */
    public UploadDocumentService withWorkCopies(com.securedoc.platform.application.port.out.WorkCopyPort workCopies) {
        this.workCopies = workCopies;
        return this;
    }

    public UploadDocumentService withFileScan(FileScanPort scan) {
        this.fileScan = Objects.requireNonNull(scan);
        return this;
    }

    /** The installation's file size limit; without it, the default. */
    public UploadDocumentService withFileSizeLimit(com.securedoc.platform.domain.document.FileSizeLimit limit) {
        this.fileSizeLimit = java.util.Objects.requireNonNull(limit);
        return this;
    }

    public UploadDocumentService(TenantContextService tenantContextService,
                                  CapabilityEnforcementService capabilityEnforcement,
                                  IntakeLicence intakeLicence,
                                  PackageRepository packageRepository,
                                  DocumentRepository documentRepository,
                                  ArtifactRepository artifactRepository,
                                  StoragePort storagePort,
                                  ChecksumPort checksumPort,
                                  DomainEventPublisher eventPublisher,
                                  AuditService auditService,
                                  PdfIntakeValidationPort pdfValidationPort,
                                  ErasurePort erasure) {
        this.pdfValidationPort = Objects.requireNonNull(pdfValidationPort);
        this.erasure = Objects.requireNonNull(erasure);
        this.tenantContextService = Objects.requireNonNull(tenantContextService);
        this.capabilityEnforcement = Objects.requireNonNull(capabilityEnforcement);
        this.intakeLicence = Objects.requireNonNull(intakeLicence);
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.documentRepository = Objects.requireNonNull(documentRepository);
        this.artifactRepository = Objects.requireNonNull(artifactRepository);
        this.storagePort = Objects.requireNonNull(storagePort);
        this.checksumPort = Objects.requireNonNull(checksumPort);
        this.eventPublisher = Objects.requireNonNull(eventPublisher);
        this.auditService = Objects.requireNonNull(auditService);
    }

    /** The one list of file checks every source uses (type, size, the PDF check, the antivirus). */
    private com.securedoc.platform.application.intake.accept.IntakeAcceptGate gate() {
        return new com.securedoc.platform.application.intake.accept.IntakeAcceptGate(pdfValidationPort, fileSizeLimit,
                fileScan, auditService).withWorkCopies(workCopies);
    }

    @Override
    public UploadDocumentResult execute(UploadDocumentCommand command, AuthenticatedPrincipal principal) {
        // A work copy the gate makes here is deleted once the file is stored or refused.
        java.util.List<com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked> checkedHere =
                new java.util.ArrayList<>(2);
        try {
            return take(command, principal, checkedHere);
        } finally {
            checkedHere.forEach(com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked::close);
        }
    }

    private UploadDocumentResult take(UploadDocumentCommand command, AuthenticatedPrincipal principal,
                                      java.util.List<com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked> checkedHere) {
        Objects.requireNonNull(command, "Command must not be null");
        Objects.requireNonNull(principal, "Principal must not be null");

        // 1. Validate tenant context
        Tenant tenant = tenantContextService.resolveAndValidate(principal);
        capabilityEnforcement.require(tenant, Capability.DOCUMENT_UPLOAD);
        intakeLicence.requireIntake(principal.tenantId(), principal.actorId(), command.correlationId());

        // 2. Validate package exists and belongs to tenant.
        // Task 0039: lock the case first, so the file count below and the file added after it can't interleave with
        // another upload to the same case (two uploads at 49 files would otherwise both pass). Held until commit.
        packageRepository.lockForUpdate(command.packageId(), principal.tenantId());
        DocumentPackage documentPackage = packageRepository
                .findByIdAndTenantId(command.packageId(), principal.tenantId())
                .orElseThrow(() -> new NotFoundException("DocumentPackage", command.packageId().toString()));

        // 3. The file's type, that it is not empty, and its size, before it is read: the intake gate's first steps,
        // unless the source already passed the file through the gate (its mark). Then the file name (the
        // messages never repeat the name or type sent).
        boolean marked = com.securedoc.platform.application.intake.accept.IntakeAcceptGate.marked(command.content(),
                command.asReceived());
        if (!marked) {
            gate().checkDeclared(com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source.UPLOAD,
                    command.mimeType(), command.contentLength(),
                    com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits.NONE);
        }
        FileName fileName;
        MimeType mimeType;
        try {
            fileName = FileName.of(command.fileName());
            mimeType = MimeType.of(command.mimeType());
        } catch (IllegalArgumentException invalid) {
            throw new ValidationException(LvErrorCode.INT_003, invalid.getMessage());
        }

        // 3a. Task 0038: a case holds up to 50 files, however it is filled. Task 0104: a later batch counts only its own
        // files (those not yet processed), so a long-lived contract is never refused for its earlier batches.
        long held = command.isForNextBatch()
                ? documentPackage.documents().stream()
                        .filter(d -> d.status() == com.securedoc.platform.domain.document.DocumentStatus.UPLOADED).count()
                : documentPackage.documents().size();
        if (held >= CaseLimits.MAX_FILES_PER_CASE) {
            throw new ValidationException(LvErrorCode.INT_029,
                    "The case already holds " + CaseLimits.MAX_FILES_PER_CASE + " files");
        }

        // 3b. The rest of the intake gate (the PDF check and its pages, then the installation's antivirus), for a file
        // no source passed through it: the browser's upload, a watched-folder file of a drop resumed after a restart. A
        // machine's file without the mark (moved with a held batch) passed the PDF check where it came in: scanned only,
        // as before. A marked file was checked and scanned where its source took it in, and is not read for it again.
        // What the PDF check counted the file holds that can act on its own; null when the PDF was not read here or where
        // the file came in (a machine's file moved with a held batch).
        // The file as it is checksummed and stored: a watched-folder file checked here is read from its work copy.
        UploadContent content = command.content();
        com.securedoc.platform.application.port.out.PdfIntakeValidationPort.Risky risky = marked
                ? ((com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked) content).risky()
                : null;
        if (!marked) {
            var here = checkHere(command, principal, documentPackage, checkedHere);
            risky = here == null ? null : here.risky();
            if (here != null) content = here;
        }

        // 4. Compute checksum from a fresh stream (stream 1) — safely closed
        Checksum checksum = checksumOf(content);
        // A marked file whose bytes are no longer those its source checked (a file the source gave without a work copy,
        // changed since): checked and scanned again here, as a file without the mark, and stored from what was checked.
        // Fail closed. A checksum of another algorithm never matches: the file is checked again.
        if (marked && !checksum.matches(Checksum.sha256(
                ((com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked) content).sha256()))) {
            gate().checkDeclared(sourceOf(documentPackage), command.mimeType(), command.contentLength(),
                    com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits.NONE);
            var here = checkHere(command, principal, documentPackage, checkedHere);
            risky = here == null ? null : here.risky();
            if (here != null) {
                content = here;
                checksum = checksumOf(content);
            }
        }

        // 4a. A file already delivered in another case of this entity is refused, whatever the duplicates setting: that
        // case is reprocessed instead. The case being filled is left to its own duplicate rule (a next batch).
        if (deliveredOriginals != null) {
            java.util.Optional<com.securedoc.platform.domain.identity.PackageId> delivered =
                    deliveredOriginals.deliveredCaseHolding(principal.tenantId(), checksum, command.packageId());
            if (delivered.isPresent()) {
                throw new ValidationException(LvErrorCode.INT_053,
                        "This file was already delivered in case " + delivered.get().value());
            }
        }

        // 5. Create Document entity (generates DocumentId) — includes tenantId
        DocumentType documentType = resolveDocumentType(mimeType);
        // Task 0104: a file of a delivered case's next batch keeps the id its batch classification gave it, and the case
        // must be between batches before anything is stored.
        if (command.isForNextBatch() && !documentPackage.takesNextBatchNow()) {
            throw new com.securedoc.platform.domain.error.CodedStateException(LvErrorCode.INT_026,
                    "The case can't take a new batch in status: " + documentPackage.status());
        }
        Document document = command.isForNextBatch()
                ? Document.createWithId(command.nextBatchDocumentId(), principal.tenantId(), command.packageId(), fileName,
                        mimeType, content.contentLength(), checksum, documentType, command.sensitivityLevel())
                : Document.create(
                principal.tenantId(),
                command.packageId(),
                fileName,
                mimeType,
                content.contentLength(),
                checksum,
                documentType,
                command.sensitivityLevel()
        );

        // 6. Create Artifact entity before storage so artifact.id() is available for the path
        Artifact artifact = Artifact.create(
                principal.tenantId(),
                document.id(),
                ArtifactType.ORIGINAL,
                mimeType,
                content.contentLength(),
                checksum
        );

        // 7. Store using ID-only path (no raw file name) — fresh stream (stream 2) safely closed
        String storagePath = buildStoragePath(
                principal.tenantId().toString(),
                command.packageId().toString(),
                document.id().toString(),
                ArtifactType.ORIGINAL.name(),
                artifact.id().toString()
        );
        ArtifactStorageReference storageRef;
        try (InputStream storageStream = content.openStream()) {
            storageRef = storagePort.storeForPackage(
                    principal.tenantId(),
                    command.packageId(),
                    storagePath,
                    storageStream,
                    content.contentLength(),
                    command.mimeType()
            );
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to store artifact", e);
        }

        // 8. Mark artifact as available with storage reference
        artifact.markAvailable(storageRef);
        // A password-protected file: the file as the source sent it is kept too, stored like the original.
        Artifact asReceived = command.asReceived() == null ? null
                : storeAsReceivedOrErase(principal, command, document, artifact);

        // 9. Add document to package
        if (command.isForNextBatch()) documentPackage.addBatchDocument(document);
        else documentPackage.addDocument(document);

        // 10. Persist all
        packageRepository.save(documentPackage);
        documentRepository.save(document);
        artifactRepository.save(artifact);
        if (asReceived != null) artifactRepository.save(asReceived);

        // 11. Publish domain event
        CorrelationId correlationId = command.correlationId();
        DocumentUploadedEvent event = DocumentUploadedEvent.of(
                document.id(),
                command.packageId(),
                principal.tenantId(),
                artifact.id(),
                correlationId
        );
        eventPublisher.publish(event);

        // 12. Audit — safe metadata only, no raw file name
        auditService.recordSuccess(
                principal.tenantId(),
                principal.actorId(),
                AuditAction.DOCUMENT_UPLOADED,
                "Document",
                document.id().toString(), document.packageId(),
                correlationId,
                "Document uploaded: mimeType=" + command.mimeType() + ", sizeBytes=" + content.contentLength()
                        + ", sensitivityLevel=" + document.sensitivityLevel().name()
                        // Counts by kind only, when the file holds any: the delivered copy loses them.
                        + (risky != null && risky.any() ? ", riskyContent=" + risky.detail() : "")
        );

        // 13. Return result
        return UploadDocumentResult.of(document.id(), artifact.id(), document.status());
    }

    /**
     * The gate's PDF check, pages and antivirus for a file taken in here without a valid mark; returns the file as
     * checked (a watched-folder file: read from its work copy, kept in {@code checkedHere} to be deleted), or null when
     * only scanned (a machine's file moved with a held batch: its PDF was checked where it came in).
     */
    private com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked checkHere(
            UploadDocumentCommand command, AuthenticatedPrincipal principal, DocumentPackage documentPackage,
            java.util.List<com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Checked> checkedHere) {
        var gate = gate();
        var who = new com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Audit(principal.tenantId(),
                principal.actorId(), "DocumentPackage", command.packageId().toString(), command.correlationId());
        if (documentPackage.packageType() == com.securedoc.platform.domain.document.PackageType.MANUAL_UPLOAD
                || documentPackage.packageType() == com.securedoc.platform.domain.document.PackageType.FOLDER_INTAKE) {
            var checked = gate.check(sourceOf(documentPackage), command.mimeType(), command.content(),
                    command.asReceived(), com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits.NONE,
                    who);
            checkedHere.add(checked);
            return checked;
        }
        gate.scan(command.content(), command.asReceived(), who);
        return null;
    }

    /** A watched-folder case's file is a folder file (read once, into a work copy); any other an upload. */
    private static com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source sourceOf(
            DocumentPackage documentPackage) {
        return documentPackage.packageType() == com.securedoc.platform.domain.document.PackageType.FOLDER_INTAKE
                ? com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source.FOLDER
                : com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source.UPLOAD;
    }

    private Checksum checksumOf(UploadContent content) {
        try (InputStream checksumStream = content.openStream()) {
            return checksumPort.compute(checksumStream);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to compute checksum", e);
        }
    }

    private DocumentType resolveDocumentType(MimeType mimeType) {
        if (mimeType.isPdf()) {
            return DocumentType.PDF;
        }
        if (mimeType.isImage()) {
            return DocumentType.IMAGE;
        }
        String type = mimeType.value();
        if (type.contains("word") || type.contains("wordprocessingml")) {
            return DocumentType.WORD;
        }
        if ("text/plain".equals(type)) {
            return DocumentType.TEXT;
        }
        return DocumentType.OTHER;
    }

    /**
     * Stores the file as received; if that fails, the unlocked copy just stored is erased before the failure goes on,
     * so no file is left that no artifact row names.
     */
    private Artifact storeAsReceivedOrErase(AuthenticatedPrincipal principal, UploadDocumentCommand command,
                                            Document document, Artifact unlocked) {
        try {
            return storeAsReceived(principal, command, document);
        } catch (RuntimeException failed) {
            try {
                // Through the erase log like every file removed, although no record names this copy yet.
                erasure.eraseUnsavedFile(command.packageId(), unlocked, ErasurePort.Reason.rule("upload-not-saved"));
            } catch (RuntimeException notErased) {
                // It stays encrypted in the case's folder and goes with the case's files at the final purge.
                failed.addSuppressed(notErased);
            }
            throw failed;
        }
    }

    /**
     * The file exactly as the source sent it, beside its unlocked copy: same case folder, same encryption, same
     * erasure.
     */
    private Artifact storeAsReceived(AuthenticatedPrincipal principal, UploadDocumentCommand command,
                                     Document document) {
        UploadContent received = command.asReceived();
        Checksum checksum;
        try (InputStream in = received.openStream()) {
            checksum = checksumPort.compute(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to compute checksum", e);
        }
        Artifact kept = Artifact.create(principal.tenantId(), document.id(), ArtifactType.ORIGINAL_AS_RECEIVED,
                MimeType.of(command.mimeType()), received.contentLength(), checksum);
        String path = buildStoragePath(principal.tenantId().toString(), command.packageId().toString(),
                document.id().toString(), ArtifactType.ORIGINAL_AS_RECEIVED.name(), kept.id().toString());
        try (InputStream in = received.openStream()) {
            kept.markAvailable(storagePort.storeForPackage(principal.tenantId(), command.packageId(), path, in,
                    received.contentLength(), command.mimeType()));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to store artifact", e);
        }
        return kept;
    }

    /**
     * Builds ID-only storage path. No raw file name is used.
     * Format: {tenantId}/{packageId}/{documentId}/{artifactType}/{artifactId}
     */
    private String buildStoragePath(String tenantId, String packageId, String documentId,
                                     String artifactType, String artifactId) {
        return tenantId + "/" + packageId + "/" + documentId + "/" + artifactType + "/" + artifactId;
    }
}
