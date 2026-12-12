package com.securedoc.platform.application.lifecycle.service;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.lifecycle.command.ExtendTechnicalHoldCommand;
import com.securedoc.platform.application.lifecycle.command.PurgeDueRetentionCommand;
import com.securedoc.platform.application.lifecycle.result.PackageLifecycleSummary;
import com.securedoc.platform.application.lifecycle.result.RetentionPurgeResult;
import com.securedoc.platform.application.port.in.ExtendTechnicalHoldUseCase;
import com.securedoc.platform.application.port.in.GetPackageLifecycleQuery;
import com.securedoc.platform.application.port.in.PurgeDueRetentionUseCase;
import com.securedoc.platform.application.port.out.CaseBatchScope;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.PackageExportRecordRepository;
import com.securedoc.platform.application.port.out.PackageLifecycleRepository;
import com.securedoc.platform.application.port.out.PackageDashboardVisibilityPort;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.resilience.TechnicalFailureClassifier;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.ArtifactId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.PackageExportRecord;
import com.securedoc.platform.domain.lifecycle.PackageLifecycle;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Owns package export-cycle accounting, temporary-artifact retention, purge and final-approval state.
 * Customer delivery remains durable at the configured destination; this service manages only LexaVault-owned artifacts.
 */
public final class PackageLifecycleService implements GetPackageLifecycleQuery,
        ExtendTechnicalHoldUseCase, PurgeDueRetentionUseCase {

    private final TenantLifecyclePolicyRepository policyRepository;
    private final PackageLifecycleRepository lifecycleRepository;
    private final PackageExportRecordRepository exportRecordRepository;
    private final PackageRepository packageRepository;
    private final PackageDashboardVisibilityPort dashboardVisibilityPort;
    private final DocumentRepository documentRepository;
    private final ArtifactRepository artifactRepository;
    private final ErasurePort erasure;
    private final AuditService auditService;
    private final ProcessingIncidentService processingIncidentService;
    private final ProductTelemetryService productTelemetryService;
    /** Task 0028: retention per export destination; {@link ExportCopyRetention#none()} keeps the rules from before. */
    private final ExportCopyRetention exportRetention;
    /** Task 0104: the case's batches; {@link CaseBatchScope#singleBatch()} keeps the rules from before. */
    private final CaseBatchScope caseBatches;

    public PackageLifecycleService(TenantLifecyclePolicyRepository policyRepository,
                                   PackageLifecycleRepository lifecycleRepository,
                                   PackageExportRecordRepository exportRecordRepository,
                                   PackageRepository packageRepository,
                                   PackageDashboardVisibilityPort dashboardVisibilityPort,
                                   DocumentRepository documentRepository,
                                   ArtifactRepository artifactRepository,
                                   ErasurePort erasure,
                                   AuditService auditService) {
        this(policyRepository, lifecycleRepository, exportRecordRepository, packageRepository, dashboardVisibilityPort,
                documentRepository, artifactRepository, erasure, auditService, ProcessingIncidentService.noop(),
                ProductTelemetryService.noop());
    }

    public PackageLifecycleService(TenantLifecyclePolicyRepository policyRepository,
                                   PackageLifecycleRepository lifecycleRepository,
                                   PackageExportRecordRepository exportRecordRepository,
                                   PackageRepository packageRepository,
                                   PackageDashboardVisibilityPort dashboardVisibilityPort,
                                   DocumentRepository documentRepository,
                                   ArtifactRepository artifactRepository,
                                   ErasurePort erasure,
                                   AuditService auditService,
                                   ProcessingIncidentService processingIncidentService) {
        this(policyRepository, lifecycleRepository, exportRecordRepository, packageRepository, dashboardVisibilityPort,
                documentRepository, artifactRepository, erasure, auditService, processingIncidentService,
                ProductTelemetryService.noop());
    }

    public PackageLifecycleService(TenantLifecyclePolicyRepository policyRepository,
                                   PackageLifecycleRepository lifecycleRepository,
                                   PackageExportRecordRepository exportRecordRepository,
                                   PackageRepository packageRepository,
                                   PackageDashboardVisibilityPort dashboardVisibilityPort,
                                   DocumentRepository documentRepository,
                                   ArtifactRepository artifactRepository,
                                   ErasurePort erasure,
                                   AuditService auditService,
                                   ProcessingIncidentService processingIncidentService,
                                   ProductTelemetryService productTelemetryService) {
        this(policyRepository, lifecycleRepository, exportRecordRepository, packageRepository, dashboardVisibilityPort,
                documentRepository, artifactRepository, erasure, auditService, processingIncidentService,
                productTelemetryService, ExportCopyRetention.none());
    }

    public PackageLifecycleService(TenantLifecyclePolicyRepository policyRepository,
                                   PackageLifecycleRepository lifecycleRepository,
                                   PackageExportRecordRepository exportRecordRepository,
                                   PackageRepository packageRepository,
                                   PackageDashboardVisibilityPort dashboardVisibilityPort,
                                   DocumentRepository documentRepository,
                                   ArtifactRepository artifactRepository,
                                   ErasurePort erasure,
                                   AuditService auditService,
                                   ProcessingIncidentService processingIncidentService,
                                   ProductTelemetryService productTelemetryService,
                                   ExportCopyRetention exportRetention) {
        this(policyRepository, lifecycleRepository, exportRecordRepository, packageRepository, dashboardVisibilityPort,
                documentRepository, artifactRepository, erasure, auditService, processingIncidentService,
                productTelemetryService, exportRetention, CaseBatchScope.singleBatch());
    }

    public PackageLifecycleService(TenantLifecyclePolicyRepository policyRepository,
                                   PackageLifecycleRepository lifecycleRepository,
                                   PackageExportRecordRepository exportRecordRepository,
                                   PackageRepository packageRepository,
                                   PackageDashboardVisibilityPort dashboardVisibilityPort,
                                   DocumentRepository documentRepository,
                                   ArtifactRepository artifactRepository,
                                   ErasurePort erasure,
                                   AuditService auditService,
                                   ProcessingIncidentService processingIncidentService,
                                   ProductTelemetryService productTelemetryService,
                                   ExportCopyRetention exportRetention,
                                   CaseBatchScope caseBatches) {
        this.caseBatches = Objects.requireNonNull(caseBatches);
        this.policyRepository = Objects.requireNonNull(policyRepository);
        this.lifecycleRepository = Objects.requireNonNull(lifecycleRepository);
        this.exportRecordRepository = Objects.requireNonNull(exportRecordRepository);
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.dashboardVisibilityPort = Objects.requireNonNull(dashboardVisibilityPort);
        this.documentRepository = Objects.requireNonNull(documentRepository);
        this.artifactRepository = Objects.requireNonNull(artifactRepository);
        this.erasure = Objects.requireNonNull(erasure);
        this.auditService = Objects.requireNonNull(auditService);
        this.processingIncidentService = Objects.requireNonNull(processingIncidentService);
        this.productTelemetryService = Objects.requireNonNull(productTelemetryService);
        this.exportRetention = Objects.requireNonNull(exportRetention);
    }

    public TenantLifecyclePolicy policyFor(TenantId tenantId) {
        return policyRepository.findByTenantId(tenantId).orElseGet(() -> TenantLifecyclePolicy.defaults(tenantId));
    }

    public PackageLifecycle lifecycleFor(PackageId packageId, TenantId tenantId) {
        ensurePackageExists(packageId, tenantId);
        return lifecycleRepository.findByPackageIdAndTenantId(packageId, tenantId)
                .orElseGet(() -> PackageLifecycle.create(packageId, tenantId));
    }

    /** Returns the next business-successful export cycle without consuming it. */
    public int nextExportCycle(PackageId packageId, TenantId tenantId) {
        PackageLifecycle lifecycle = lifecycleFor(packageId, tenantId);
        return lifecycle.nextExportCycle(caseBatches.cyclesBeforeCurrentBatch(tenantId, packageId));
    }

    /**
     * Task 0104: the documents the next export delivers: the current batch's, when the case has more than one batch;
     * empty means every document of the case, as before.
     */
    public java.util.Optional<java.util.Set<java.util.UUID>> currentBatchDocuments(PackageId packageId, TenantId tenantId) {
        return caseBatches.currentBatchDocuments(tenantId, packageId);
    }

    /** Task 0104: the versions of the current batch's documents; empty for a case of one batch. */
    public java.util.List<com.securedoc.platform.application.port.out.CaseBatchScope.Version> currentBatchVersions(
            PackageId packageId, TenantId tenantId) {
        return caseBatches.currentBatchVersions(tenantId, packageId);
    }

    /** True only when policy requires approval and this export cycle has not already been approved. */
    public boolean requiresFinalApproval(PackageId packageId, TenantId tenantId) {
        TenantLifecyclePolicy policy = policyFor(tenantId);
        if (!policy.finalApprovalRequired()) return false;
        return !lifecycleFor(packageId, tenantId).finalApprovalGranted();
    }

    public void grantFinalApproval(PackageId packageId, TenantId tenantId, Instant now) {
        PackageLifecycle lifecycle = lifecycleFor(packageId, tenantId);
        lifecycle.grantFinalApproval(now);
        lifecycleRepository.save(lifecycle);
    }

    public void clearFinalApproval(PackageId packageId, TenantId tenantId, Instant now) {
        PackageLifecycle lifecycle = lifecycleFor(packageId, tenantId);
        lifecycle.clearFinalApproval(now);
        lifecycleRepository.save(lifecycle);
    }

    public void recordSuccessfulExport(PackageId packageId,
                                       TenantId tenantId,
                                       int cycleNumber,
                                       String destinationType,
                                       List<PackageExportRecord.ExportedDocument> documents,
                                       CorrelationId correlationId) {
        Instant exportedAt = Instant.now();
        PackageLifecycle lifecycle = lifecycleFor(packageId, tenantId);
        TenantLifecyclePolicy policy = policyFor(tenantId);
        // Task 0028: the master copy is kept for the master destination's period from its receipt (now); by default
        // that is the redacted-copy retention, as before.
        int masterCopyHours = exportRetention.masterCopyHours(policy);
        TenantLifecyclePolicy clockPolicy = masterCopyHours == policy.redactedCacheHours() ? policy
                : new TenantLifecyclePolicy(policy.tenantId(), policy.originalRetentionHours(), masterCopyHours,
                        policy.neverExportedHoldHours(), policy.finalApprovalRequired(), policy.updatedAt());
        lifecycle.recordSuccessfulExport(cycleNumber, exportedAt, clockPolicy,
                caseBatches.cyclesBeforeCurrentBatch(tenantId, packageId));
        PackageExportRecord record = PackageExportRecord.create(
                tenantId, packageId, cycleNumber, destinationType, exportedAt, correlationId, documents);
        exportRecordRepository.save(record);
        lifecycleRepository.save(lifecycle);
        caseBatches.currentBatchDelivered(tenantId, packageId, cycleNumber);

        auditService.recordSuccess(
                tenantId, systemActor(), AuditAction.PACKAGE_EXPORT_RECORDED,
                "DocumentPackage", packageId.toString(), correlationId,
                "Successful export recorded: cycle=" + cycleNumber + ", destination=" + destinationType
                        + ", documents=" + documents.size());
        auditService.recordSuccess(
                tenantId, systemActor(), AuditAction.RETENTION_SCHEDULED,
                "DocumentPackage", packageId.toString(), correlationId,
                "Retention scheduled: originalDeleteAt=" + lifecycle.originalDeleteAt().orElse(null)
                        + ", redactedDeleteAt=" + lifecycle.redactedDeleteAt().orElse(null));
    }

    /**
     * Task 0154 (owner 30 Nov 2026): a rejected case that was not delivered follows the keep settings, counted from the
     * rejection (original and redacted copy each by its own setting). A case delivered before keeps its own dates.
     */
    public void recordRejection(PackageId packageId, TenantId tenantId, CorrelationId correlationId) {
        scheduleDeletionAfterClosing(packageId, tenantId, systemActor(), correlationId, "Rejected case");
    }

    private void scheduleDeletionAfterClosing(PackageId packageId, TenantId tenantId, ActorId actorId,
                                              CorrelationId correlationId, String what) {
        PackageLifecycle lifecycle = lifecycleFor(packageId, tenantId);
        if (lifecycle.deleteAfterClosing(Instant.now(), policyFor(tenantId))) {
            lifecycleRepository.save(lifecycle);
            auditService.recordSuccess(tenantId, actorId, AuditAction.RETENTION_SCHEDULED,
                    "DocumentPackage", packageId.toString(), correlationId,
                    what + " not delivered: original deleted at " + lifecycle.technicalHoldUntil().orElse(null)
                            + ", redacted copy at " + lifecycle.redactedDeleteAt().orElse(null));
        }
    }

    /**
     * Task 0154 (design chat for the owner, 1 Dec 2026): a cancelled case is closed like a rejected one; any files it
     * still holds follow the keep settings, counted from the cancel.
     */
    public void recordCancelled(PackageId packageId, TenantId tenantId, ActorId actorId, CorrelationId correlationId) {
        scheduleDeletionAfterClosing(packageId, tenantId, actorId == null ? systemActor() : actorId, correlationId,
                "Cancelled case");
    }

    @Override
    public PackageLifecycleSummary execute(PackageId packageId, TenantId tenantId) {
        DocumentPackage pkg = ensurePackageExists(packageId, tenantId);
        PackageLifecycle lifecycle = lifecycleRepository.findByPackageIdAndTenantId(packageId, tenantId)
                .orElseGet(() -> PackageLifecycle.create(packageId, tenantId));
        TenantLifecyclePolicy policy = policyFor(tenantId);
        String lastDestination = exportRecordRepository.findByPackageIdAndTenantId(packageId, tenantId).stream()
                .max(Comparator.comparingInt(PackageExportRecord::cycleNumber))
                .map(PackageExportRecord::destinationType)
                .orElse(null);
        return toSummary(lifecycle, policy, lastDestination, Instant.now(), pkg.status());
    }

    /**
     * Task 0141 (owner Q2): a case that was not delivered has no deletion time to extend; it waits for the IT Admin. The
     * request is refused and nothing changes.
     */
    @Override
    public PackageLifecycleSummary execute(ExtendTechnicalHoldCommand command) {
        ensurePackageExists(command.packageId(), command.tenantId());
        throw new ValidationException(LvErrorCode.CFG_011,
                "A case that is not delivered is kept until IT acts; there is no deletion time to extend");
    }

    @Override
    public RetentionPurgeResult execute(PurgeDueRetentionCommand command) {

        // Task 0137 (LV-003): only cases the purge may touch come from SQL; rows skipped here (an open export job, a
        // failing row backing off) no longer stay in front: the sweep pages past them until the limit is purged.
        int redactedPurged = sweep("REDACTED", (cursor, n) -> lifecycleRepository.findDueRedactedPurgeAfter(command.now(), cursor, n),
                // Task 0028: the master copy stays while the case's master export job is open.
                lifecycle -> exportRetention.masterExportOpen(lifecycle.tenantId(), lifecycle.packageId()),
                lifecycle -> purgeRedactedCopies(lifecycle, command), command);
        int fullyPurged = sweep("FINAL", (cursor, n) -> lifecycleRepository.findDueFinalPurgeAfter(command.now(), cursor, n),
                // Task 0028: the original stays while any export job of the case is open (a rebuild needs the case).
                lifecycle -> exportRetention.anyExportOpen(lifecycle.tenantId(), lifecycle.packageId()),
                lifecycle -> purgeCaseFiles(lifecycle, command), command);

        // Task 0028: split copies whose own period from their destination's receipt has run out.
        // Each copy is audited on its own (SPLIT_COPY_PURGED); a failure of the whole sweep is logged and retried next time.
        try {
            exportRetention.purgeDueSplitCopies(command.now(), command.limit(), command.actorId(),
                    command.correlationId(),
                    artifact -> deleteArtifact(artifact, ErasurePort.Reason.rule("retention-split-copy")));
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(PackageLifecycleService.class)
                    .warn("SPLIT_COPY_PURGE_SWEEP_FAILED type={}", e.getClass().getSimpleName());
        }

        // Task 0061: the case field values of records whose every case has been purged. Retried next time.
        try {
            erasure.eraseUnusedCaseFields(command.limit(), ErasurePort.Reason.rule("retention-case-fields"));
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(PackageLifecycleService.class)
                    .warn("CASE_FIELDS_PURGE_FAILED type={}", e.getClass().getSimpleName());
        }

        // Upgrade reconciliation: older packages may have completed final retention purge before
        // Dashboard visibility followed retention. Reconcile both exported COMPLETED packages and
        // never-exported FAILED/Technical-Attention packages without touching durable history.
        for (PackageLifecycle lifecycle : lifecycleRepository
                .findPurgedPackagesNeedingDashboardHide(command.limit())) {
            try {
                Instant retainedPurgeTime = lifecycle.purgedAt().orElse(command.now());
                if (hidePackageFromDashboardAfterFinalRetention(
                        lifecycle, command.actorId(), retainedPurgeTime)) {
                    auditService.recordSuccess(lifecycle.tenantId(), command.actorId(),
                            AuditAction.PACKAGE_HIDDEN_FROM_DASHBOARD,
                            "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                            "Dashboard visibility reconciled to previously completed processing-retention purge");
                    if (lifecycle.successfulExportCycles() == 0) {
                        processingIncidentService.markTechnicalAttentionAutoClosed(
                                lifecycle.packageId(), lifecycle.tenantId(), command.correlationId());
                    }
                }
            } catch (Exception e) {
                auditService.recordFailure(lifecycle.tenantId(), command.actorId(),
                        AuditAction.PACKAGE_HIDDEN_FROM_DASHBOARD,
                        "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                        TechnicalFailureClassifier.safeAuditDetail(e,
                                "Dashboard retention visibility reconciliation failed"));
            }
        }
        return new RetentionPurgeResult(redactedPurged, fullyPurged);
    }

    private com.securedoc.platform.application.footprint.CaseFootprintRecorder footprint =
            com.securedoc.platform.application.footprint.CaseFootprintRecorder.NONE;
    private java.util.function.Consumer<Runnable> together = Runnable::run;

    /**
     * Task 0311: the case's FILES_ERASED footprint row, stored with the purge's own record in one transaction
     * ({@code together} joins the caller's or opens one): which files went (the redacted copies; or the originals and
     * the rest), the hours kept by the rule, and whether they went on time (not held past the rule).
     */
    public PackageLifecycleService withFootprint(com.securedoc.platform.application.footprint.CaseFootprintRecorder footprint,
                                                 java.util.function.Consumer<Runnable> together) {
        this.footprint = Objects.requireNonNull(footprint);
        this.together = Objects.requireNonNull(together);
        return this;
    }

    private void savePurged(PackageLifecycle lifecycle, boolean originals, java.util.Optional<Instant> deleteAt) {
        together.accept(() -> {
            lifecycleRepository.save(lifecycle);
            DocumentPackage pkg = packageRepository.findByIdAndTenantId(lifecycle.packageId(), lifecycle.tenantId())
                    .orElse(null);
            if (pkg == null) return; // the case is gone: nothing to name the row by
            java.util.Map<String, Object> about = new java.util.LinkedHashMap<>();
            about.put("originals", originals);
            about.put("redactedCopies", true);
            if (deleteAt.isPresent() && lifecycle.lastExportedAt().isPresent()) {
                long hours = java.time.Duration.between(lifecycle.lastExportedAt().get(), deleteAt.get()).toHours();
                if (hours >= 0) about.put("keptHours", hours);
            }
            about.put("onTime", deleteAt.isEmpty() || lifecycle.technicalHoldUntil().map(hold -> !hold.isAfter(deleteAt.get()))
                    .orElse(true));
            footprint.record(pkg, com.securedoc.platform.application.footprint.FootprintEvent.Kind.FILES_ERASED, about);
        });
    }

    /** Task 0137: the redacted-copy purge of one case (was the body of the loop). True when purged; false when it failed (its failure audited). */
    private boolean purgeRedactedCopies(PackageLifecycle lifecycle, PurgeDueRetentionCommand command) {
        try {
            purgeArtifactType(lifecycle, ArtifactType.REDACTED, Set.of());
            // Split copies follow their own destination's clock; one never received follows the master copy.
            purgeArtifactType(lifecycle, ArtifactType.DERIVED_REDACTED,
                    exportRetention.splitCopiesToKeep(lifecycle.tenantId(), lifecycle.packageId(), command.now()));
            lifecycle.markRedactedPurged(command.now());
            savePurged(lifecycle, false, lifecycle.redactedDeleteAt());
            auditService.recordSuccess(lifecycle.tenantId(), command.actorId(), AuditAction.REDACTED_ARTIFACT_PURGED,
                    "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                    "Temporary internal redacted artifacts purged");
            return true;
        } catch (Exception e) {
            auditService.recordFailure(lifecycle.tenantId(), command.actorId(), AuditAction.REDACTED_ARTIFACT_PURGED,
                    "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                    TechnicalFailureClassifier.safeAuditDetail(e, "Redacted artifact purge failed"));
            return false;
        }
    }

    /** Task 0137: the final purge of one case (was the body of the loop). True when purged; false when it failed (its failure audited). */
    private boolean purgeCaseFiles(PackageLifecycle lifecycle, PurgeDueRetentionCommand command) {
        try {
            DocumentPackage retainedPackage = packageRepository
                    .findByIdAndTenantId(lifecycle.packageId(), lifecycle.tenantId()).orElse(null);
            boolean technicalAttention = retainedPackage != null
                    && retainedPackage.status() == PackageStatus.FAILED
                    && !lifecycle.currentBatchDelivered();
            purgeAllInternalArtifacts(lifecycle,
                    exportRetention.splitCopiesToKeep(lifecycle.tenantId(), lifecycle.packageId(), command.now()));
            hidePackageFromDashboardAfterFinalRetention(lifecycle, command.actorId(), command.now());
            lifecycle.markFinalPurged(command.now());
            savePurged(lifecycle, true, lifecycle.originalDeleteAt());
            try {
                productTelemetryService.retentionPurged(lifecycle.tenantId(), lifecycle.packageId(),
                        technicalAttention ? "TECHNICAL_ATTENTION" : "EXPORTED_PACKAGE",
                        retainedPackage == null ? "UNKNOWN" : retainedPackage.status().name());
                if (technicalAttention) {
                    productTelemetryService.technicalAttentionExpired(lifecycle.tenantId(), lifecycle.packageId());
                }
            } catch (RuntimeException ignored) {
                // Product telemetry must never affect retention completion.
            }
            if (technicalAttention) {
                processingIncidentService.markTechnicalAttentionAutoClosed(
                        lifecycle.packageId(), lifecycle.tenantId(), command.correlationId());
                auditService.recordSuccess(lifecycle.tenantId(), command.actorId(),
                        AuditAction.TECHNICAL_ATTENTION_AUTO_CLOSED,
                        "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                        "Technical Attention expired after configured retention; durable history retained");
            }
            auditService.recordSuccess(lifecycle.tenantId(), command.actorId(), AuditAction.ORIGINAL_ARTIFACT_PURGED,
                    "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                    "Original and remaining internal working artifacts purged");
            auditService.recordSuccess(lifecycle.tenantId(), command.actorId(), AuditAction.PACKAGE_PURGED,
                    "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                    "Internal artifact lifecycle completed; customer delivery remains at destination");
            return true;
        } catch (Exception e) {
            auditService.recordFailure(lifecycle.tenantId(), command.actorId(), AuditAction.PACKAGE_PURGED,
                    "DocumentPackage", lifecycle.packageId().toString(), command.correlationId(),
                    TechnicalFailureClassifier.safeAuditDetail(e, "Package artifact purge failed"));
            return false;
        }
    }

    /** Task 0137: one page of due rows after the cursor (null: from the first). */
    @FunctionalInterface
    private interface DuePage {
        List<PackageLifecycle> after(PackageLifecycle cursor, int limit);
    }

    /** Task 0137: how many pages of due rows one sweep reads at most (each {@code limit} rows); reaching it is logged. */
    static final int SWEEP_PAGES = 20;
    /** Task 0137 (X-15): a failing row is tried again after 15 minutes, then 30, 60 ... at most once a day. */
    static final java.time.Duration FIRST_BACK_OFF = java.time.Duration.ofMinutes(15);
    static final java.time.Duration LONGEST_BACK_OFF = java.time.Duration.ofHours(24);

    private record BackOff(int failures, Instant nextTry) { }

    /** Failing rows per step and case, on this server (a restart tries each one once more). */
    private final java.util.Map<String, BackOff> backOff = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Task 0137 (LV-003, X-15): purges up to {@code limit} due rows, reading page after page so rows skipped for an
     * open export job, or backing off after a failure, never hide the rows behind them. Returns how many were purged;
     * logs what was skipped, and when the sweep stopped at {@link #SWEEP_PAGES} with rows maybe left.
     */
    private int sweep(String step, DuePage pages, java.util.function.Predicate<PackageLifecycle> exportOpen,
                      java.util.function.Predicate<PackageLifecycle> purge, PurgeDueRetentionCommand command) {
        int limit = Math.max(1, command.limit());
        int purged = 0;
        int notTerminal = 0;
        int open = 0;
        int waiting = 0;
        int failed = 0;
        boolean pagesLeft = false;
        java.util.Set<PackageId> seen = new java.util.HashSet<>();
        PackageLifecycle cursor = null;
        sweep:
        for (int page = 0; page < SWEEP_PAGES; page++) {
            List<PackageLifecycle> rows = pages.after(cursor, limit);
            boolean anyNew = false;
            for (PackageLifecycle lifecycle : rows) {
                cursor = lifecycle;
                if (!seen.add(lifecycle.packageId())) continue;
                anyNew = true;
                if (purged >= limit) break sweep;
                // Checked again here: the list is a candidate list (the case may have moved on since).
                if (!isTerminalForPurge(lifecycle)) { notTerminal++; continue; }
                if (exportOpen.test(lifecycle)) { open++; continue; }
                String key = step + ":" + lifecycle.packageId();
                BackOff b = backOff.get(key);
                if (b != null && command.now().isBefore(b.nextTry())) { waiting++; continue; }
                if (purge.test(lifecycle)) {
                    backOff.remove(key);
                    purged++;
                } else {
                    failed++;
                    int failures = b == null ? 1 : b.failures() + 1;
                    java.time.Duration wait = FIRST_BACK_OFF.multipliedBy(1L << Math.min(failures - 1, 10));
                    if (wait.compareTo(LONGEST_BACK_OFF) > 0) wait = LONGEST_BACK_OFF;
                    backOff.put(key, new BackOff(failures, command.now().plus(wait)));
                }
            }
            if (rows.size() < limit || !anyNew) break;
            if (page == SWEEP_PAGES - 1) pagesLeft = true;
        }
        org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PackageLifecycleService.class);
        if (notTerminal + open + waiting + failed > 0) {
            log.info("RETENTION_PURGE_SKIPPED step={} purged={} notFinished={} exportOpen={} backingOff={} failed={}",
                    step, purged, notTerminal, open, waiting, failed);
        }
        if (pagesLeft && purged < limit) {
            log.warn("RETENTION_PURGE_PAGES_REACHED step={} pages={} rowsPerPage={}; the rest is read next sweep",
                    step, SWEEP_PAGES, limit);
        }
        return purged;
    }

    public boolean canReprocess(PackageId packageId, TenantId tenantId) {
        DocumentPackage pkg = ensurePackageExists(packageId, tenantId);
        if (pkg.status() != PackageStatus.COMPLETED) return false;
        PackageLifecycle lifecycle = lifecycleRepository.findByPackageIdAndTenantId(packageId, tenantId)
                .orElseGet(() -> PackageLifecycle.create(packageId, tenantId));
        return lifecycle.canReprocess(Instant.now());
    }

    /** Dashboard cleanup follows final processing-retention purge; there is no separate UI timer. */
    private boolean hidePackageFromDashboardAfterFinalRetention(PackageLifecycle lifecycle, ActorId hiddenBy, Instant hiddenAt) {
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(lifecycle.packageId(), lifecycle.tenantId()).orElse(null);
        if (pkg == null) return false;
        boolean exportedCompleted = lifecycle.successfulExportCycles() > 0 && pkg.status() == PackageStatus.COMPLETED;
        boolean expiredTechnicalAttention = !lifecycle.currentBatchDelivered() && pkg.status() == PackageStatus.FAILED;
        // Task 0071: a rejected case leaves the list when its files are deleted, as a stopped one does.
        boolean rejected = pkg.status() == PackageStatus.REJECTED;
        if (!exportedCompleted && !expiredTechnicalAttention && !rejected) return false;
        dashboardVisibilityPort.hide(lifecycle.packageId(), lifecycle.tenantId(), hiddenBy, hiddenAt);
        return true;
    }

    /**
     * Task 0141 (owner Q2): Support closed a case that was not delivered (resolved without processing it again,
     * superseded or a duplicate). Task 0154: its files follow the keep settings, counted from the close.
     */
    public void scheduleDeletionAfterSupportClosed(PackageId packageId, TenantId tenantId,
                                                   ActorId actorId, CorrelationId correlationId) {
        DocumentPackage pkg = ensurePackageExists(packageId, tenantId);
        if (pkg.status() != PackageStatus.FAILED) {
            throw new ValidationException(LvErrorCode.CFG_011, "Only a failed case can be closed by Support");
        }
        scheduleDeletionAfterClosing(packageId, tenantId, actorId, correlationId, "Case closed by Support");
    }

    private boolean isTerminalForPurge(PackageLifecycle lifecycle) {
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(lifecycle.packageId(), lifecycle.tenantId()).orElse(null);
        return pkg != null && PackageLifecycleRepository.PURGE_STATUSES.contains(pkg.status());
    }

    /** Deletes the case's artifacts of this type, except the split copies that must stay ({@code keep}). */
    private void purgeArtifactType(PackageLifecycle lifecycle, ArtifactType artifactType, Set<ArtifactId> keep) {
        for (Document document : documentRepository.findByPackageIdAndTenantId(lifecycle.packageId(), lifecycle.tenantId())) {
            for (Artifact artifact : artifactRepository.findByDocumentIdAndTenantId(document.id(), lifecycle.tenantId())) {
                if (artifact.artifactType() == artifactType && artifact.status() != ArtifactStatus.DELETED
                        && !keep.contains(artifact.id())) {
                    deleteArtifact(artifact, ErasurePort.Reason.rule("retention-redacted-copies"));
                }
            }
        }
    }

    /** Deletes every internal artifact of the case, except the split copies still inside their own period. */
    private void purgeAllInternalArtifacts(PackageLifecycle lifecycle, Set<ArtifactId> keep) {
        // Task 0060: the whole case as one entry (also the parts of it that had been removed before), then each split copy.
        erasure.eraseCaseFiles(lifecycle.tenantId(), lifecycle.packageId(), ErasurePort.Reason.rule("retention-case"));
        for (Document document : documentRepository.findByPackageIdAndTenantId(lifecycle.packageId(), lifecycle.tenantId())) {
            for (Artifact artifact : artifactRepository.findByDocumentIdAndTenantId(document.id(), lifecycle.tenantId())) {
                if (artifact.status() != ArtifactStatus.DELETED && !keep.contains(artifact.id())) {
                    deleteArtifact(artifact, ErasurePort.Reason.rule("retention-case"));
                }
            }
        }
    }

    /** Task 0060: through the erase log, like every erasure. */
    public void deleteArtifact(Artifact artifact, ErasurePort.Reason reason) {
        erasure.eraseArtifact(artifact, reason);
    }

    private DocumentPackage ensurePackageExists(PackageId packageId, TenantId tenantId) {
        return packageRepository.findByIdAndTenantId(packageId, tenantId)
                .orElseThrow(() -> new NotFoundException("DocumentPackage", packageId.toString()));
    }

    private PackageLifecycleSummary toSummary(PackageLifecycle lifecycle, TenantLifecyclePolicy policy,
                                              String lastDestination, Instant now, PackageStatus status) {
        boolean deleted = lifecycle.purgedAt().isPresent() || lifecycle.originalPurgedAt().isPresent();
        String filesDeleted = !deleted ? null : lifecycle.currentBatchDelivered() ? "DELIVERED" : "NOT_DELIVERED";
        return new PackageLifecycleSummary(
                lifecycle.packageId(), lifecycle.successfulExportCycles(),
                TenantLifecyclePolicy.MAX_SUCCESSFUL_EXPORT_CYCLES,
                status == PackageStatus.COMPLETED && lifecycle.canReprocess(now), policy.finalApprovalRequired(),
                lifecycle.finalApprovalGranted(),
                lifecycle.lastExportedAt().orElse(null), lifecycle.originalDeleteAt().orElse(null),
                lifecycle.redactedDeleteAt().orElse(null), lifecycle.technicalHoldUntil().orElse(null),
                lifecycle.redactedPurgedAt().orElse(null), lifecycle.originalPurgedAt().orElse(null),
                lifecycle.purgedAt().orElse(null), lastDestination, filesDeleted,
                filesDeleted == null ? null : filesDeletedReason(filesDeleted, status), policy.originalRetentionHours());
    }

    /** Task 0115: why a case's files were deleted, as the case record keeps it after the files are gone. */
    static String filesDeletedReason(String filesDeleted, PackageStatus status) {
        if ("DELIVERED".equals(filesDeleted)) return "KEEP_PERIOD_ENDED";
        if (status == PackageStatus.REJECTED) return "REJECTED";
        if (status == PackageStatus.CANCELLED) return "CANCELLED";
        return "NOT_DELIVERED_IN_TIME";
    }

    private ActorId systemActor() {
        return ActorId.of(java.util.UUID.fromString("00000000-0000-0000-0000-000000000000"));
    }
}
