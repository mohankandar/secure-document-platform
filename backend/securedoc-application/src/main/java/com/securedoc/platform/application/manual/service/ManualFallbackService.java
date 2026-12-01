package com.securedoc.platform.application.manual.service;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.audit.query.AuditRecordFilter;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.manual.command.AddManualRedactionRegionCommand;
import com.securedoc.platform.application.manual.command.ManualFallbackCommand;
import com.securedoc.platform.application.manual.command.RemoveManualRedactionRegionCommand;
import com.securedoc.platform.application.manual.command.SubmitManualFallbackCommand;
import com.securedoc.platform.application.manual.result.ManualFallbackDetail;
import com.securedoc.platform.application.manual.result.ManualFallbackDocumentSummary;
import com.securedoc.platform.application.manual.result.ManualRedactionRegionSummary;
import com.securedoc.platform.application.port.in.AddManualRedactionRegionUseCase;
import com.securedoc.platform.application.port.in.GetManualFallbackQuery;
import com.securedoc.platform.application.port.in.GetTechnicalExceptionQuery;
import com.securedoc.platform.application.port.in.RemoveManualRedactionRegionUseCase;
import com.securedoc.platform.application.port.in.StartManualFallbackUseCase;
import com.securedoc.platform.application.port.in.SubmitManualFallbackUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Business-continuity fallback for AI-analysis failures that remain technically unresolved.
 * The business user reviews the failed document in full, adds explicit redaction regions, and
 * resumes the normal deterministic redaction/verification/delivery pipeline.
 */
public final class ManualFallbackService implements StartManualFallbackUseCase, GetManualFallbackQuery,
        AddManualRedactionRegionUseCase, RemoveManualRedactionRegionUseCase, SubmitManualFallbackUseCase {

    static final String MANUAL_DETECTOR = "MANUAL_FALLBACK";
    static final String MANUAL_DETECTOR_VERSION = "1.0.0";

    private final PackageRepository packageRepository;
    private final DocumentRepository documentRepository;
    private final FindingRepository findingRepository;
    private final ArtifactRepository artifactRepository;
    private final TenantRedactionPolicyRepository tenantRedactionPolicyRepository;
    private final AuditQueryPort auditQueryPort;
    private final GetTechnicalExceptionQuery technicalExceptionQuery;
    private final PackageProcessingDispatcher packageProcessingDispatcher;
    private final AuditService auditService;
    private final ProcessingIncidentService processingIncidentService;
    /** Task 0151: opens a failed document's kept original (null: a document with unknown pages is refused). */
    private com.securedoc.platform.application.port.out.StoragePort storagePort;
    private com.securedoc.platform.application.port.out.OriginalPdfPagesPort originalPdfPages;

    public ManualFallbackService(PackageRepository packageRepository,
                                 DocumentRepository documentRepository,
                                 FindingRepository findingRepository,
                                 ArtifactRepository artifactRepository,
                                 TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
                                 AuditQueryPort auditQueryPort,
                                 GetTechnicalExceptionQuery technicalExceptionQuery,
                                 PackageProcessingDispatcher packageProcessingDispatcher,
                                 AuditService auditService) {
        this(packageRepository, documentRepository, findingRepository, artifactRepository,
                tenantRedactionPolicyRepository, auditQueryPort, technicalExceptionQuery,
                packageProcessingDispatcher, auditService, ProcessingIncidentService.noop());
    }

    public ManualFallbackService(PackageRepository packageRepository,
                                 DocumentRepository documentRepository,
                                 FindingRepository findingRepository,
                                 ArtifactRepository artifactRepository,
                                 TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
                                 AuditQueryPort auditQueryPort,
                                 GetTechnicalExceptionQuery technicalExceptionQuery,
                                 PackageProcessingDispatcher packageProcessingDispatcher,
                                 AuditService auditService,
                                 ProcessingIncidentService processingIncidentService) {
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.documentRepository = Objects.requireNonNull(documentRepository);
        this.findingRepository = Objects.requireNonNull(findingRepository);
        this.artifactRepository = Objects.requireNonNull(artifactRepository);
        this.tenantRedactionPolicyRepository = Objects.requireNonNull(tenantRedactionPolicyRepository);
        this.auditQueryPort = Objects.requireNonNull(auditQueryPort);
        this.technicalExceptionQuery = Objects.requireNonNull(technicalExceptionQuery);
        this.packageProcessingDispatcher = Objects.requireNonNull(packageProcessingDispatcher);
        this.auditService = Objects.requireNonNull(auditService);
        this.processingIncidentService = Objects.requireNonNull(processingIncidentService);
    }

    /**
     * Task 0151: with these, eligibility opens each failed document's kept original (as the person will see it) and a
     * document whose pages were never read gets them from the file.
     */
    public ManualFallbackService withOriginalPages(com.securedoc.platform.application.port.out.StoragePort storagePort,
                                                   com.securedoc.platform.application.port.out.OriginalPdfPagesPort originalPdfPages) {
        this.storagePort = Objects.requireNonNull(storagePort);
        this.originalPdfPages = Objects.requireNonNull(originalPdfPages);
        return this;
    }

    @Override
    public ManualFallbackDetail execute(ManualFallbackCommand command) {
        Objects.requireNonNull(command);
        java.util.Map<DocumentId, List<com.securedoc.platform.domain.document.Page>> originalPages = checkEligibility(command);
        DocumentPackage pkg = loadPackage(command.packageId(), command.tenantId());
        List<Document> documents = documentRepository.findByPackageIdAndTenantId(command.packageId(), command.tenantId());
        List<Document> failed = documents.stream().filter(d -> d.status() == DocumentStatus.FAILED).toList();
        for (Document document : failed) {
            // Task 0151: stopped before its text was read: its pages come from the kept original.
            if (document.pageCount() < 1) document.knowPagesFromOriginal(originalPages.get(document.id()));
            document.prepareForManualFallback();
            documentRepository.save(document);
        }
        pkg.prepareForManualFallback();
        packageRepository.save(pkg);
        processingIncidentService.markBusinessContinuityStarted(command.packageId(), command.tenantId(), command.correlationId());

        auditService.recordSuccess(command.tenantId(), command.actorId(),
                AuditAction.BUSINESS_MANUAL_FALLBACK_STARTED, "DocumentPackage", pkg.id().toString(),
                command.correlationId(),
                "Business manual fallback started: failedStage=" + failedStage(command) + ", documents=" + failed.size()
                        + ", reviewScope=FULL_DOCUMENT");
        return buildDetail(pkg, command.tenantId());
    }

    @Override
    public void validateEligibility(ManualFallbackCommand command) {
        checkEligibility(command);
    }

    @Override
    public java.util.Optional<String> itReference(ManualFallbackCommand command) {
        Objects.requireNonNull(command);
        return processingIncidentService.latestReference(command.packageId(), command.tenantId());
    }

    /** Task 0151: the file's own problems; the step that failed no longer matters (owner, 1 Dec 2026). */
    static final String FILE_CANT_BE_OPENED = "This case can't be continued by hand: the document itself can't be opened";

    /**
     * Task 0151 (owner rule): a stopped case can be continued by hand whenever its documents' files are fine, whatever
     * step stopped it. Refused only when the case isn't stopped, a step on it is still running, the file itself is the
     * problem (the original is gone, damaged, password-protected or has no pages), or findings wait for normal Review.
     * Returns, per failed document, the pages read from its original.
     */
    private java.util.Map<DocumentId, List<com.securedoc.platform.domain.document.Page>> checkEligibility(
            ManualFallbackCommand command) {
        Objects.requireNonNull(command);
        DocumentPackage pkg = loadPackage(command.packageId(), command.tenantId());
        if (pkg.status() != PackageStatus.FAILED) {
            throw new ValidationException(LvErrorCode.REV_008, "Continuing by hand is only for a stopped case");
        }

        List<Document> documents = documentRepository.findByPackageIdAndTenantId(command.packageId(), command.tenantId());
        List<Document> failed = documents.stream().filter(d -> d.status() == DocumentStatus.FAILED).toList();
        if (failed.isEmpty()) {
            throw new ValidationException(LvErrorCode.REV_008, "No stopped document is available to continue by hand");
        }
        if (documents.stream().anyMatch(d -> d.status() != DocumentStatus.FAILED && d.status() != DocumentStatus.PROCESSED)) {
            throw new ValidationException(LvErrorCode.REV_008,
                    "A step on this case is still running; it can be continued by hand once it has stopped");
        }

        java.util.Map<DocumentId, List<com.securedoc.platform.domain.document.Page>> pages = new java.util.HashMap<>();
        for (Document document : failed) {
            var original = availableOriginal(document.id(), command.tenantId());
            if (original.isEmpty()) {
                throw new ValidationException(LvErrorCode.REV_008, FILE_CANT_BE_OPENED + " (it is missing).");
            }
            pages.put(document.id(), openedPages(document, original.get()));
            boolean unresolvedFindings = findingRepository.findByDocumentIdAndTenantId(document.id(), command.tenantId())
                    .stream().anyMatch(f -> f.status() == FindingStatus.DETECTED);
            if (unresolvedFindings) {
                throw new ValidationException(LvErrorCode.REV_008, "Existing findings still require normal Manual Review before manual fallback can start");
            }
        }
        return pages;
    }

    /** The original's pages as the file has them; refused when the file itself can't be opened. */
    private List<com.securedoc.platform.domain.document.Page> openedPages(Document document,
                                                                          com.securedoc.platform.domain.artifact.Artifact original) {
        if (storagePort == null || originalPdfPages == null) {
            // Without a way to open the file: a document whose pages are known keeps the earlier behaviour; unknown
            // pages are refused (fail closed).
            if (document.pageCount() < 1) {
                throw new ValidationException(LvErrorCode.REV_008, FILE_CANT_BE_OPENED + " (it has no known pages).");
            }
            return document.pages();
        }
        com.securedoc.platform.application.port.out.OriginalPdfPagesPort.Result read;
        java.io.InputStream content = null;
        try {
            content = storagePort.retrieve(original.storageReference());
            read = originalPdfPages.read(content);
        } catch (RuntimeException notRetrieved) {
            // The stored file can't be read back (gone from storage, or refused by the key service).
            throw new ValidationException(LvErrorCode.REV_008, FILE_CANT_BE_OPENED + " (it is missing).");
        } finally {
            if (content != null) {
                try {
                    content.close();
                } catch (java.io.IOException ignored) {
                    // nothing kept open
                }
            }
        }
        if (!read.opens()) {
            String why = switch (read.problem()) {
                case DAMAGED -> "it is damaged";
                case PASSWORD_PROTECTED -> "it is password-protected";
                case NO_PAGES -> "it has no pages";
            };
            throw new ValidationException(LvErrorCode.REV_008, FILE_CANT_BE_OPENED + " (" + why + ").");
        }
        return read.pages();
    }

    private String failedStage(ManualFallbackCommand command) {
        try {
            String stage = technicalExceptionQuery.execute(command.packageId(), command.tenantId()).failedStage();
            return stage == null || stage.isBlank() ? "UNKNOWN" : stage;
        } catch (RuntimeException notKnown) {
            return "UNKNOWN";
        }
    }

    @Override
    public ManualFallbackDetail execute(PackageId packageId, TenantId tenantId) {
        DocumentPackage pkg = loadPackage(packageId, tenantId);
        requireActiveManualFallback(pkg, tenantId);
        return buildDetail(pkg, tenantId);
    }

    @Override
    public ManualRedactionRegionSummary execute(AddManualRedactionRegionCommand command) {
        Objects.requireNonNull(command);
        DocumentPackage pkg = loadPackage(command.packageId(), command.tenantId());
        requireActiveManualFallback(pkg, command.tenantId());
        Document document = documentRepository.findByIdAndTenantId(command.documentId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("Document", command.documentId().toString()));
        if (!document.packageId().equals(command.packageId()) || document.status() != DocumentStatus.REDACTING) {
            throw new ValidationException(LvErrorCode.REV_006, "Document is not part of the active manual processing session");
        }
        if (command.pageNumber() < 1 || command.pageNumber() > document.pageCount()) {
            throw new ValidationException(LvErrorCode.REV_006, "Page number is outside the source document");
        }

        TenantRedactionPolicy policy = tenantRedactionPolicyRepository.findByTenantId(command.tenantId())
                .orElseGet(() -> TenantRedactionPolicy.defaults(command.tenantId()));
        if (!policy.isEnabled(command.entityType())) {
            throw new ValidationException(LvErrorCode.REV_006, "Selected sensitive-data type is not enabled by tenant policy");
        }

        FindingLocation.BoundingBox box;
        try {
            box = FindingLocation.BoundingBox.of(command.left(), command.top(), command.width(), command.height());
        } catch (IllegalArgumentException ex) {
            throw new ValidationException(LvErrorCode.REV_006, "Manual redaction region is outside the page bounds");
        }
        Finding finding = Finding.create(command.tenantId(), command.documentId(), command.entityType(),
                FindingLocation.withBounds(command.pageNumber(), 0, 0, box), Confidence.full(),
                DetectorSource.of(MANUAL_DETECTOR, MANUAL_DETECTOR_VERSION));
        finding.confirm(command.actorId(), "Business user selected manual redaction region");
        // Task 0105: drawn by a person: LexaVault missed it.
        finding.applyPlacement(com.securedoc.platform.domain.finding.FindingPlacement.drawnBy(command.actorId(),
                java.time.Instant.now()));
        findingRepository.save(finding);

        auditService.recordSuccess(command.tenantId(), command.actorId(),
                AuditAction.BUSINESS_MANUAL_FALLBACK_REGION_ADDED, "Finding", finding.id().toString(), command.packageId(),
                command.correlationId(), "Manual fallback region added: page=" + command.pageNumber()
                        + ", type=" + command.entityType());
        return toRegion(finding);
    }

    @Override
    public void execute(RemoveManualRedactionRegionCommand command) {
        Objects.requireNonNull(command);
        DocumentPackage pkg = loadPackage(command.packageId(), command.tenantId());
        requireActiveManualFallback(pkg, command.tenantId());
        Finding finding = findingRepository.findByIdAndTenantId(command.findingId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("Finding", command.findingId().toString()));
        Document document = documentRepository.findByIdAndTenantId(finding.documentId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("Document", finding.documentId().toString()));
        if (!document.packageId().equals(command.packageId())
                || !MANUAL_DETECTOR.equals(finding.detectorSource().detectorName())
                || finding.status() != FindingStatus.CONFIRMED) {
            throw new ValidationException(LvErrorCode.REV_006, "Manual redaction region is not active for this package");
        }
        finding.override(command.actorId(), "Business user removed manual redaction region");
        findingRepository.save(finding);
        auditService.recordSuccess(command.tenantId(), command.actorId(),
                AuditAction.BUSINESS_MANUAL_FALLBACK_REGION_REMOVED, "Finding", finding.id().toString(), command.packageId(),
                command.correlationId(), "Manual fallback region removed: page=" + finding.location().pageNumber()
                        + ", type=" + finding.entityType());
    }

    @Override
    public void execute(SubmitManualFallbackCommand command) {
        Objects.requireNonNull(command);
        if (!command.reviewAttested()) {
            throw new ValidationException(LvErrorCode.REV_004, "Confirm that the document was reviewed as necessary and all required sensitive information was marked before submitting manual processing");
        }
        DocumentPackage pkg = loadPackage(command.packageId(), command.tenantId());
        requireActiveManualFallback(pkg, command.tenantId());
        List<Document> manualDocuments = manualDocuments(command.packageId(), command.tenantId());
        if (manualDocuments.isEmpty()) {
            throw new ValidationException(LvErrorCode.REV_008, "No document is active for manual processing");
        }

        int activeRegions = 0;
        for (Document document : manualDocuments) {
            if (!hasAvailableOriginal(document.id(), command.tenantId())) {
                throw new ValidationException(LvErrorCode.REV_007, "The retained original is unavailable for manual processing");
            }
            List<Finding> findings = findingRepository.findByDocumentIdAndTenantId(document.id(), command.tenantId());
            if (findings.stream().anyMatch(f -> f.status() == FindingStatus.DETECTED)) {
                throw new ValidationException(LvErrorCode.REV_003, "Document still contains unresolved findings");
            }
            if (findings.stream().anyMatch(f -> f.status() == FindingStatus.CONFIRMED && !f.location().hasBoundingBox())) {
                throw new ValidationException(LvErrorCode.REV_006, "A confirmed redaction does not have a safe page location");
            }
            activeRegions += (int) findings.stream()
                    .filter(f -> f.status() == FindingStatus.CONFIRMED
                            && MANUAL_DETECTOR.equals(f.detectorSource().detectorName()))
                    .count();
        }

        pkg.resumeProcessingAfterReview();
        if (!packageRepository.changeStatus(pkg, java.util.Set.of(PackageStatus.IN_REVIEW))) {
            // Task 0071: rejected meanwhile. The rejection stands.
            throw new ValidationException(LvErrorCode.REV_002, "Package is not in business manual processing");
        }
        processingIncidentService.markBusinessContinuitySubmitted(command.packageId(), command.tenantId(), command.correlationId());
        auditService.recordSuccess(command.tenantId(), command.actorId(),
                AuditAction.BUSINESS_MANUAL_FALLBACK_SUBMITTED, "DocumentPackage", pkg.id().toString(),
                command.correlationId(), "Business manual fallback submitted: documents=" + manualDocuments.size()
                        + ", manualRegions=" + activeRegions + ", businessReviewAttested=true");
        packageProcessingDispatcher.dispatch(TriggerPackageProcessingCommand.of(
                command.packageId(), command.tenantId(), command.actorId(), command.correlationId()));
    }

    private ManualFallbackDetail buildDetail(DocumentPackage pkg, TenantId tenantId) {
        TenantRedactionPolicy policy = tenantRedactionPolicyRepository.findByTenantId(tenantId)
                .orElseGet(() -> TenantRedactionPolicy.defaults(tenantId));
        List<ManualFallbackDocumentSummary> documents = manualDocuments(pkg.id(), tenantId).stream()
                .sorted(Comparator.comparing(d -> d.fileName().value()))
                .map(d -> new ManualFallbackDocumentSummary(d.id(), d.fileName().value(), d.pageCount()))
                .toList();
        List<ManualRedactionRegionSummary> regions = documents.stream()
                .flatMap(summary -> findingRepository.findByDocumentIdAndTenantId(summary.documentId(), tenantId).stream())
                .filter(f -> f.status() == FindingStatus.CONFIRMED
                        && MANUAL_DETECTOR.equals(f.detectorSource().detectorName()))
                .sorted(Comparator.comparing((Finding f) -> f.documentId().toString())
                        .thenComparingInt(f -> f.location().pageNumber())
                        .thenComparing(f -> f.id().toString()))
                .map(this::toRegion)
                .toList();
        return new ManualFallbackDetail(pkg.id(), pkg.status().name(), documents, regions,
                Set.copyOf(policy.enabledEntityTypes()));
    }

    private ManualRedactionRegionSummary toRegion(Finding finding) {
        var box = finding.location().boundingBox();
        return new ManualRedactionRegionSummary(finding.id(), finding.documentId(),
                finding.location().pageNumber(), finding.entityType(),
                box.left(), box.top(), box.width(), box.height());
    }

    private List<Document> manualDocuments(PackageId packageId, TenantId tenantId) {
        return documentRepository.findByPackageIdAndTenantId(packageId, tenantId).stream()
                .filter(d -> d.status() == DocumentStatus.REDACTING)
                .toList();
    }

    private DocumentPackage loadPackage(PackageId packageId, TenantId tenantId) {
        return packageRepository.findByIdAndTenantId(packageId, tenantId)
                .orElseThrow(() -> new NotFoundException("DocumentPackage", packageId.toString()));
    }

    private void requireActiveManualFallback(DocumentPackage pkg, TenantId tenantId) {
        if (pkg.status() != PackageStatus.IN_REVIEW || !manualFallbackStarted(pkg.id(), tenantId)) {
            throw new ValidationException(LvErrorCode.REV_002, "Package is not in business manual processing");
        }
    }

    private boolean manualFallbackStarted(PackageId packageId, TenantId tenantId) {
        return !auditQueryPort.findByFilter(new AuditRecordFilter(
                tenantId, AuditAction.BUSINESS_MANUAL_FALLBACK_STARTED.name(), null,
                "DocumentPackage", packageId.toString(), null, null, null, null, 10, true)).isEmpty();
    }

    private boolean hasAvailableOriginal(DocumentId documentId, TenantId tenantId) {
        return availableOriginal(documentId, tenantId).isPresent();
    }

    private java.util.Optional<com.securedoc.platform.domain.artifact.Artifact> availableOriginal(DocumentId documentId,
                                                                                                    TenantId tenantId) {
        return artifactRepository.findByDocumentIdAndTenantId(documentId, tenantId).stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL
                        && a.status() != ArtifactStatus.DELETED
                        && a.isAvailable() && a.storageReference() != null)
                .findFirst();
    }
}
