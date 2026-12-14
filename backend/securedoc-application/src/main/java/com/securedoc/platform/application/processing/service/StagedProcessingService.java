package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.application.port.out.DocumentReadingStore;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.extraction.command.ExtractDocumentTextCommand;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.pipeline.PageBatchPlan;
import com.securedoc.platform.application.pipeline.StagedProcessingSettings;
import com.securedoc.platform.application.pipeline.StagedStepScope;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.port.in.ExtractDocumentTextUseCase;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.in.StartDocumentProcessingUseCase;
import com.securedoc.platform.application.port.in.StartPackageProcessingUseCase;
import com.securedoc.platform.application.port.in.TriggerPackageProcessingUseCase;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.port.out.ProcessingLockPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TransactionPort;
import com.securedoc.platform.application.processing.command.StartDocumentProcessingCommand;
import com.securedoc.platform.application.processing.command.StartPackageProcessingCommand;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.processing.result.ProcessingWorkItem;
import com.securedoc.platform.application.processing.result.StartDocumentProcessingResult;
import com.securedoc.platform.application.processing.result.StartPackageProcessingResult;
import com.securedoc.platform.application.redaction.command.RedactDocumentCommand;
import com.securedoc.platform.application.resilience.TechnicalFailureClassifier;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.processing.ProcessingStage;
import com.securedoc.platform.domain.vision.VisionPageResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Task 0048 (staged pipeline P2 part 1): text reading, finding and redaction as per-document jobs (design
 * docs/work/staged-pipeline-design.md, sections 3 and 4).
 *
 * <p>What each step does is unchanged: a step calls the same use cases, with the same failure handling, as
 * {@link TriggerPackageProcessingService} does inline. What changes is the scheduling:
 * <ul>
 *   <li><b>Jobs.</b> A case is started by queuing one TEXT job per document. A TEXT job queues the document's FIND
 *       job. FIND and REDACT end in the case's gate.</li>
 *   <li><b>Gates.</b> After a job, the case's gate (one at a time per case, under a lock) looks at its documents: while
 *       any is still reading or finding, nothing happens; then a failed document fails the case and a finding that
 *       needs a person sends it to Review (as inline); otherwise every document waiting for redaction gets its REDACT
 *       job; when all are redacted the case is Ready for export (P1, unchanged: its EXPORT jobs are queued).</li>
 *   <li><b>Fencing (#342).</b> A step runs in one transaction. Its last write is the job's result, saved only while
 *       its claim number is still current. If it is not (the worker was paused or cut off and another worker took the
 *       job), the whole transaction rolls back: none of the step's writes count, and the files it stored are deleted.
 *       A server that stops mid-step leaves nothing half-saved either: its transaction never commits.</li>
 *   <li><b>Page batches (task 0049).</b> A document over its policy's batch size has one TEXT and one FIND job per page
 *       batch. The last batch of a stage to finish gathers the document in its own transaction (under the case's gate
 *       lock, so exactly one does), fenced like every result; only then does the document move on.</li>
 *   <li><b>Vision (task 0064).</b> A read document gets one VISION job per routed page, alongside its FIND jobs. The
 *       page is read before the step's transaction begins, so no database connection is held while the model works.
 *       The last FIND or VISION job of the document gathers it.</li>
 *   <li><b>A server stops.</b> Its claims run out; the job goes back to the queue (one attempt). After
 *       {@code maxAttempts} the case stops with LV-PRC-008.</li>
 * </ul>
 * Every job status change is audited with ids and codes only; no content.
 */
public final class StagedProcessingService implements TriggerPackageProcessingUseCase {

    private static final Logger log = LoggerFactory.getLogger(StagedProcessingService.class);
    private static final ActorId SYSTEM_ACTOR = ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));
    private static final String DOCUMENT_PROCESSING_LOCK_PREFIX = "doc-processing:";

    /** The stages this service runs. */
    public static final Set<PipelineStage> STAGES = EnumSet.of(PipelineStage.TEXT, PipelineStage.FIND,
            PipelineStage.VISION, PipelineStage.CLERK, PipelineStage.REDACT);
    private static final Set<PipelineStage> SEARCH = EnumSet.of(PipelineStage.FIND, PipelineStage.VISION);
    private static final Set<PackageStatus> OPEN = EnumSet.of(PackageStatus.PROCESSING, PackageStatus.PENDING_REVIEW,
            PackageStatus.IN_REVIEW);

    /** What happened to a job a worker ran. */
    public enum Outcome {
        /** The result was saved. */
        DONE,
        /** The claim was no longer current: nothing was saved. */
        CLAIM_LOST
    }

    private final StagedProcessingSettings settings;
    private final PipelineJobRepository jobs;
    private final PackageRepository packageRepository;
    private final DocumentRepository documentRepository;
    private final ProcessingLockPort processingLockPort;
    private final StartPackageProcessingUseCase startPackageProcessing;
    private final StartDocumentProcessingUseCase startDocumentProcessing;
    private final ExtractDocumentTextUseCase extractDocumentText;
    private final DetectSensitiveDataUseCase detectSensitiveData;
    private final RedactDocumentUseCase redactDocument;
    private final PackageLifecycleService lifecycleService;
    private final ProcessingIncidentService incidents;
    private final PackageProcessingRecoveryService recoveryService;
    private final AuditService audit;
    private final ProductTelemetryService telemetry;
    private final TriggerPackageProcessingService inline;
    private final TransactionPort transactions;
    private final StoragePort storage;
    /** Task 0049: null splits no document. */
    private final PageBatching batching;

    /**
     * Task 0049: what planning page batches needs.
     *
     * @param settings  the entity's batch size and overlap
     * @param pageCount the number of pages of a document that is not read yet; empty when it cannot be told (the
     *                  document is then one job, whose step reports what is wrong with it)
     * @param severalPagesPerAiRequest task 0052: whether one AI request may cover several pages for the entity. Only
     *                  then do Find batches share pages: with one page per request the model never sees two pages
     *                  together, so a shared page would only be sent twice.
     */
    public record PageBatching(Function<TenantId, PageBatchSettings> settings,
                               Function<Document, OptionalInt> pageCount,
                               java.util.function.Predicate<TenantId> severalPagesPerAiRequest) {
        public PageBatching {
            Objects.requireNonNull(settings);
            Objects.requireNonNull(pageCount);
            Objects.requireNonNull(severalPagesPerAiRequest);
        }

        /** The entity's settings as they are used for Find now; the stored overlap is not changed. */
        public PageBatchSettings findSettings(TenantId tenantId) {
            PageBatchSettings stored = settings.apply(tenantId);
            return stored.overlap() == 0 || severalPagesPerAiRequest.test(tenantId) ? stored
                    : new PageBatchSettings(stored.size(), 0);
        }
    }

    public StagedProcessingService(StagedProcessingSettings settings,
                                   PipelineJobRepository jobs,
                                   PackageRepository packageRepository,
                                   DocumentRepository documentRepository,
                                   ProcessingLockPort processingLockPort,
                                   StartPackageProcessingUseCase startPackageProcessing,
                                   StartDocumentProcessingUseCase startDocumentProcessing,
                                   ExtractDocumentTextUseCase extractDocumentText,
                                   DetectSensitiveDataUseCase detectSensitiveData,
                                   RedactDocumentUseCase redactDocument,
                                   PackageLifecycleService lifecycleService,
                                   ProcessingIncidentService incidents,
                                   PackageProcessingRecoveryService recoveryService,
                                   AuditService audit,
                                   ProductTelemetryService telemetry,
                                   TriggerPackageProcessingService inline,
                                   TransactionPort transactions,
                                   StoragePort storage) {
        this(settings, jobs, packageRepository, documentRepository, processingLockPort, startPackageProcessing,
                startDocumentProcessing, extractDocumentText, detectSensitiveData, redactDocument, lifecycleService,
                incidents, recoveryService, audit, telemetry, inline, transactions, storage, null);
    }

    public StagedProcessingService(StagedProcessingSettings settings,
                                   PipelineJobRepository jobs,
                                   PackageRepository packageRepository,
                                   DocumentRepository documentRepository,
                                   ProcessingLockPort processingLockPort,
                                   StartPackageProcessingUseCase startPackageProcessing,
                                   StartDocumentProcessingUseCase startDocumentProcessing,
                                   ExtractDocumentTextUseCase extractDocumentText,
                                   DetectSensitiveDataUseCase detectSensitiveData,
                                   RedactDocumentUseCase redactDocument,
                                   PackageLifecycleService lifecycleService,
                                   ProcessingIncidentService incidents,
                                   PackageProcessingRecoveryService recoveryService,
                                   AuditService audit,
                                   ProductTelemetryService telemetry,
                                   TriggerPackageProcessingService inline,
                                   TransactionPort transactions,
                                   StoragePort storage,
                                   PageBatching batching) {
        this.batching = batching;
        this.settings = Objects.requireNonNull(settings);
        this.jobs = Objects.requireNonNull(jobs);
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.documentRepository = Objects.requireNonNull(documentRepository);
        this.processingLockPort = Objects.requireNonNull(processingLockPort);
        this.startPackageProcessing = Objects.requireNonNull(startPackageProcessing);
        this.startDocumentProcessing = Objects.requireNonNull(startDocumentProcessing);
        this.extractDocumentText = Objects.requireNonNull(extractDocumentText);
        this.detectSensitiveData = Objects.requireNonNull(detectSensitiveData);
        this.redactDocument = Objects.requireNonNull(redactDocument);
        this.lifecycleService = Objects.requireNonNull(lifecycleService);
        this.incidents = Objects.requireNonNull(incidents);
        this.recoveryService = Objects.requireNonNull(recoveryService);
        this.audit = Objects.requireNonNull(audit);
        this.telemetry = Objects.requireNonNull(telemetry);
        this.inline = Objects.requireNonNull(inline);
        this.transactions = Objects.requireNonNull(transactions);
        this.storage = Objects.requireNonNull(storage);
    }

    public StagedProcessingSettings settings() {
        return settings;
    }

    // ------------------------------------------------------------------------------------------ routing and planning

    /** Task 0121: staged only. Every processing trigger plans the case as jobs. */
    @Override
    public void execute(TriggerPackageProcessingCommand command) {
        plan(command);
    }

    /**
     * Plans a staged case instead of running it: queues its next jobs. Runs on the dispatcher's thread under the
     * case's processing lease, as an inline run does; each change is one transaction.
     */
    public void plan(TriggerPackageProcessingCommand command) {
        Objects.requireNonNull(command, "Command must not be null");
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(command.packageId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("DocumentPackage", command.packageId().toString()));
        log.info("STAGED_PROCESSING_PLAN package={} tenant={} status={} correlation={}",
                command.packageId(), command.tenantId(), pkg.status(), command.correlationId());
        switch (pkg.status()) {
            case SUBMITTED -> {
                transactions.inNewTransaction(() -> {
                    start(command);
                    return null;
                });
            }
            case PROCESSING -> {
                transactions.inNewTransaction(() -> {
                    // Task 0121: a case an older version was running inline when it stopped has no stage jobs; the
                    // documents that run left half done start again from the kept original, then it goes on as jobs.
                    if (!jobs.hasStageJobs(command.tenantId(), command.packageId())) inline.rewindInterruptedDocuments(command);
                    queueMissingJobs(command.tenantId(), command.packageId(), command.correlationId());
                    return null;
                });
                gate(command.tenantId(), command.packageId(), command.correlationId());
            }
            case PENDING_REVIEW, IN_REVIEW -> {
                transactions.inNewTransaction(() -> {
                    continueAfterReview(command);
                    return null;
                });
            }
            default -> throw new ValidationException(LvErrorCode.PRC_009,
                    "Cannot trigger processing for package in status: " + pkg.status());
        }
    }

    /** SUBMITTED to PROCESSING (the same use case as inline) and one TEXT job per document, in one transaction. */
    private void start(TriggerPackageProcessingCommand command) {
        StartPackageProcessingResult result = startPackageProcessing.execute(StartPackageProcessingCommand.of(
                command.packageId(), command.tenantId(), command.correlationId()));
        int cycle = lifecycleService.nextExportCycle(command.packageId(), command.tenantId());
        // A case that starts again in the same run (a technical retry) starts with no old job: a finished one would
        // stop its document's job from being queued (task 0049).
        jobs.removeStageJobs(command.tenantId(), command.packageId(), cycle);
        // Task 0351: the case keeps the engine profile current when it first starts (a change reaches new cases only).
        if (engineProfiles != null) engineProfiles.stampCase(command.tenantId(), command.packageId());
        for (ProcessingWorkItem item : result.workItems()) {
            queueText(command.tenantId(), command.packageId(), item.documentId(), cycle, command.correlationId());
        }
    }

    /**
     * A staged case triggered again while PROCESSING: a document waiting for a stage without a job for it gets one.
     * Queuing a job that exists adds nothing.
     */
    private void queueMissingJobs(TenantId tenantId, PackageId packageId, CorrelationId correlationId) {
        int cycle = lifecycleService.nextExportCycle(packageId, tenantId);
        List<PipelineJob> existing = jobs.findByTenantIdAndPackageId(tenantId, packageId);
        for (Document document : documentRepository.findByPackageIdAndTenantId(packageId, tenantId)) {
            if (document.status() == DocumentStatus.UPLOADED
                    && !hasJob(existing, PipelineStage.TEXT, document.id(), cycle)) {
                queueText(tenantId, packageId, document.id(), cycle, correlationId);
            } else if (document.status() == DocumentStatus.DETECTING
                    && !hasJob(existing, PipelineStage.FIND, document.id(), cycle)) {
                queueFind(tenantId, packageId, document, cycle, correlationId);
            }
        }
    }

    /** A document keeps the batches it was split into, also when the entity's batch settings change meanwhile. */
    private static boolean hasJob(List<PipelineJob> jobs, PipelineStage stage, DocumentId documentId, int cycle) {
        return jobs.stream().anyMatch(job -> job.stage() == stage && documentId.equals(job.documentId())
                && job.exportCycle() == cycle);
    }

    /** The document's TEXT job, or one per page batch of a large document. */
    private void queueText(TenantId tenantId, PackageId packageId, DocumentId documentId, int cycle,
                           CorrelationId correlationId) {
        List<PageBatchPlan.Range> ranges = List.of();
        if (batching != null) {
            OptionalInt pages = documentRepository.findByIdAndTenantId(documentId, tenantId)
                    .map(batching.pageCount()).orElse(OptionalInt.empty());
            if (pages.isPresent()) ranges = PageBatchPlan.text(pages.getAsInt(), batching.settings().apply(tenantId));
        }
        queueRanges(PipelineStage.TEXT, tenantId, packageId, documentId, ranges, cycle, correlationId);
    }

    /** The read document's FIND job, or one per page batch of a large document. */
    private void queueFind(TenantId tenantId, PackageId packageId, Document document, int cycle,
                           CorrelationId correlationId) {
        List<PageBatchPlan.Range> ranges = batching == null ? List.of()
                : PageBatchPlan.find(document.pageCount(), batching.findSettings(tenantId));
        List<Integer> visionPages = detectSensitiveData.pagesForVision(DetectSensitiveDataCommand.of(document.id(),
                packageId, tenantId, correlationId));
        if (ranges.isEmpty() && !visionPages.isEmpty()) {
            // The search and the vision pages are gathered together, so the search is a batch too.
            ranges = List.of(new PageBatchPlan.Range(1, document.pageCount()));
        }
        queueRanges(PipelineStage.FIND, tenantId, packageId, document.id(), ranges, cycle, correlationId);
        // Task 0317: the kinds list that searches this case, for its redaction record (R7, R15).
        if (kindsListVersion != null) kindsListVersion.record(tenantId, packageId, kindsListVersionValue);
        for (int page : visionPages) {
            PipelineJob job = PipelineJob.readyBatch(tenantId, PipelineStage.VISION, packageId, document.id(), page,
                    page, cycle, Instant.now());
            if (jobs.enqueue(job)) auditQueued(job, correlationId);
        }
    }

    private void queueRanges(PipelineStage stage, TenantId tenantId, PackageId packageId, DocumentId documentId,
                             List<PageBatchPlan.Range> ranges, int cycle, CorrelationId correlationId) {
        if (ranges.isEmpty()) {
            queue(stage, tenantId, packageId, documentId, cycle, correlationId, false);
            return;
        }
        for (PageBatchPlan.Range range : ranges) {
            PipelineJob job = PipelineJob.readyBatch(tenantId, stage, packageId, documentId, range.from(), range.to(),
                    cycle, Instant.now());
            if (jobs.enqueue(job)) auditQueued(job, correlationId);
        }
    }

    private void auditQueued(PipelineJob job, CorrelationId correlationId) {
        audit.recordSuccess(job.tenantId(), SYSTEM_ACTOR, AuditAction.PIPELINE_JOB_QUEUED, "DocumentPackage",
                job.packageId().toString(), job.packageId(), correlationId,
                "Pipeline job queued: stage=" + job.stage() + ", document=" + job.documentId() + pagesText(job)
                        + ", cycle=" + job.exportCycle());
    }

    private static String pagesText(PipelineJob job) {
        return job.isPageBatch() ? ", pages=" + job.pageFrom() + "-" + job.pageTo() : "";
    }

    /** As inline: every document waiting for redaction is cleared by its reviewer; then each gets its REDACT job. */
    private void continueAfterReview(TriggerPackageProcessingCommand command) {
        List<Document> redacting = documentRepository
                .findByPackageIdAndTenantId(command.packageId(), command.tenantId()).stream()
                .filter(document -> document.status() == DocumentStatus.REDACTING)
                .toList();
        if (redacting.isEmpty()) {
            throw new ValidationException(LvErrorCode.REV_003, "No documents in REDACTING status require processing");
        }
        for (Document document : redacting) {
            if (inline.hasDetectedFindings(document.id(), command.tenantId())) {
                throw new ValidationException(LvErrorCode.REV_003, "Cannot continue redaction: document "
                        + document.id() + " still has findings requiring review");
            }
        }
        int cycle = lifecycleService.nextExportCycle(command.packageId(), command.tenantId());
        for (Document document : redacting) {
            queue(PipelineStage.REDACT, command.tenantId(), command.packageId(), document.id(), cycle,
                    command.correlationId(), true);
        }
    }

    /**
     * Queues a job. Queuing one that exists adds nothing; with {@code again}, a finished one for the same case run is
     * set back to READY (a document redacted again after a second review).
     */
    private void queue(PipelineStage stage, TenantId tenantId, PackageId packageId, DocumentId documentId, int cycle,
                       CorrelationId correlationId, boolean again) {
        PipelineJob job = PipelineJob.ready(tenantId, stage, packageId, documentId, null, null, cycle, Instant.now());
        if (jobs.enqueue(job)) {
            auditQueued(job, correlationId);
            return;
        }
        if (!again) return;
        jobs.findByTenantIdAndPackageId(tenantId, packageId).stream()
                .filter(existing -> existing.stage() == stage && documentId.equals(existing.documentId())
                        && existing.exportCycle() == cycle && existing.status() == PipelineJobStatus.DONE)
                .findFirst()
                .ifPresent(existing -> {
                    if (jobs.changeStatus(tenantId, existing.id(), PipelineJobStatus.DONE, PipelineJobStatus.READY, 0,
                            null, "QUEUED_AGAIN")) {
                        auditStatus(existing, PipelineJobStatus.DONE, PipelineJobStatus.READY, null, "QUEUED_AGAIN",
                                correlationId);
                    }
                });
    }

    // ------------------------------------------------------------------------------------------------- workers

    /** Task 0116: whether the AI servers are out, and since when (the AI stages wait while they are). */
    private AiServerOutage aiOutage = AiServerOutage.never();
    /** Task 0116: the stages that use the AI servers (REDACT: the final and second checks). */
    private static final Set<PipelineStage> AI_STAGES = EnumSet.of(PipelineStage.FIND, PipelineStage.VISION,
            PipelineStage.CLERK, PipelineStage.REDACT);

    /**
     * Task 0336: the clerk (switch {@code securedoc.detection.clerk.enabled}); null while it is off, and then no CLERK
     * job is ever queued.
     */
    private com.securedoc.platform.application.detection.clerk.ClerkJob clerk;

    public StagedProcessingService withClerk(com.securedoc.platform.application.detection.clerk.ClerkJob step) {
        this.clerk = step;
        return this;
    }

    /** Whether the clerk is on (its workers start only then). */
    public boolean clerkOn() {
        return clerk != null;
    }

    /** Task 0313 (a): lets go of the case's business holds at the gate; null while the switch is off or without keys. */
    private com.securedoc.platform.application.detection.service.CaseBusinessNumbers businessNumbers;

    /** Task 0313 (a): set only when {@code securedoc.detection.other-label-beats-shape.enabled} is on and keys are set. */
    public StagedProcessingService withCaseBusinessNumbers(
            com.securedoc.platform.application.detection.service.CaseBusinessNumbers businessNumbers) {
        this.businessNumbers = businessNumbers;
        return this;
    }

    /** Task 0318 fix: fills the evidence record's 'rep' slot at the case gate; null (the default) leaves it unknown. */
    private com.securedoc.platform.application.detection.service.CaseRepeats caseRepeats;

    public StagedProcessingService withCaseRepeats(com.securedoc.platform.application.detection.service.CaseRepeats repeats) {
        this.caseRepeats = repeats;
        return this;
    }

    /** Task 0116: an AI server outage makes the work wait (see {@link AiServerOutage}). */
    private com.securedoc.platform.application.port.out.CaseKindsListVersion kindsListVersion;
    private String kindsListVersionValue;

    /** Task 0351: the engine profiles; each case records the one current when it first starts (changelog 126). */
    private com.securedoc.platform.application.port.out.EngineProfiles engineProfiles;

    public StagedProcessingService withEngineProfiles(com.securedoc.platform.application.port.out.EngineProfiles profiles) {
        this.engineProfiles = profiles;
        return this;
    }

    private com.securedoc.platform.application.settings.engine.CaseEngineChoices caseEngineChoices;

    /** Task 0351 step 4: each job runs with its case's AI models ({@link CaseModelScope}); none: the install's. */
    public StagedProcessingService withCaseEngineChoices(
            com.securedoc.platform.application.settings.engine.CaseEngineChoices choices) {
        this.caseEngineChoices = choices;
        return this;
    }

    /** The case's models; none wired, or a profile that cannot be read: the install's (CaseEngineChoices' safe default). */
    private com.securedoc.platform.application.settings.engine.CaseModelScope.Models modelsOf(PipelineJob job) {
        if (caseEngineChoices == null) return com.securedoc.platform.application.settings.engine.CaseModelScope.Models.INSTALL;
        return new com.securedoc.platform.application.settings.engine.CaseModelScope.Models(
                caseEngineChoices.value(job.tenantId(), job.packageId(),
                        com.securedoc.platform.application.settings.engine.EngineChoice.TEXT_AI_MODEL),
                caseEngineChoices.value(job.tenantId(), job.packageId(),
                        com.securedoc.platform.application.settings.engine.EngineChoice.PICTURE_AI_MODEL));
    }

    /** Task 0317: writes the kinds list's version on each case it searches (changelog 119). */
    public StagedProcessingService withKindsListVersion(
            com.securedoc.platform.application.port.out.CaseKindsListVersion store, String version) {
        this.kindsListVersion = store;
        this.kindsListVersionValue = Objects.requireNonNull(version);
        return this;
    }

    public StagedProcessingService withAiOutage(AiServerOutage outage) {
        this.aiOutage = Objects.requireNonNull(outage);
        return this;
    }

    /** Task 0218: the platform's reading ({@code securedoc.reading.engine}, owner 4 Dec 20:40: ours, not a customer's). */
    private ReadingEngine reading = ReadingEngine.STANDARD;

    /** Task 0218: the platform's reading, read at start-up. */
    /** Task 0263 part 2: where a step's reading is recorded (internal only). */
    private DocumentReadingStore readingRecord = DocumentReadingStore.NONE;

    public StagedProcessingService withReadingRecord(DocumentReadingStore store) {
        this.readingRecord = Objects.requireNonNull(store);
        return this;
    }

    /**
     * The steps whose pages are read with the platform's reading (see {@link #readingFor}). Task 0336 (design chat
     * 13 Dec 10:18): the clerk too, so its suspects and own-label proofs come from the same reading as the search's
     * (replay 20261213-143055 of ts1w-43: read with the standard reader, it missed the "SSN#" label the search had).
     */
    static boolean readsPages(PipelineStage stage) {
        return stage == PipelineStage.TEXT || stage == PipelineStage.FIND || stage == PipelineStage.VISION
                || stage == PipelineStage.CLERK;
    }

    /**
     * Task 0263 part 2: the step's tally, logged and recorded. Never fails the step: a failure to record is logged and
     * the work goes on.
     */
    private void recordReading(PipelineJob job, ReadingScope.Tally tally) {
        if (tally.none()) return;
        log.info("DOCUMENT_READING document={} stage={} reading={} pythonPages={} standardPages={} fallbackPages={}",
                job.documentId(), job.stage(), tally.reading(), tally.python(), tally.standard(), tally.fallback());
        try {
            readingRecord.record(job.tenantId(), job.documentId(), tally, java.time.Instant.now());
        } catch (RuntimeException e) {
            log.warn("DOCUMENT_READING_NOT_RECORDED document={} failureType={}", job.documentId(),
                    e.getClass().getSimpleName());
        }
    }

    public StagedProcessingService withReading(ReadingEngine engine) {
        this.reading = Objects.requireNonNull(engine);
        return this;
    }

    /**
     * Task 0218: the reading for a step. The platform's reading for the steps that read pages to find values (Text,
     * Find, Vision, and the clerk since task 0336); standard for every other step, whose burn check and final check
     * are the safety net.
     */
    static ReadingEngine readingFor(PipelineStage stage, ReadingEngine platform) {
        return readsPages(stage) ? platform : ReadingEngine.STANDARD;
    }

    /** Task 0142: whether the storage is out, and since when (every staged stage waits while it is). */
    private StorageOutage storageOutage = StorageOutage.never();

    /** Task 0142: a storage outage makes the work wait (see {@link StorageOutage}). */
    public StagedProcessingService withStorageOutage(StorageOutage outage) {
        this.storageOutage = Objects.requireNonNull(outage);
        return this;
    }

    /** Task 0142: the workers' maintenance: during a storage outage, whether the storage can be used again. */
    public void probeStorage() {
        storageOutage.probe();
    }

    /** Task 0142: since when the work waits for the storage (the Cases banner); empty while it works. */
    public Optional<java.time.Instant> storageWorkPausedSince() {
        return storageOutage.pausedSince();
    }

    /** Task 0142: the code of the storage outage (LV-SYS-002, or LV-SYS-016 just after a restart); null while none. */
    public String storageOutageCode() {
        return storageOutage.code();
    }

    /**
     * Task 0345: whether this server takes no job of the stage now because of an outage (AI servers, storage, the
     * reading service), which says so itself; a stage waiting for that is not "nobody taking it".
     */
    public boolean pausedByOutage(PipelineStage stage) {
        return waitsForAiServers(stage);
    }

    /** Task 0116: during an outage no AI job is taken, for any case. */
    private boolean waitsForAiServers(PipelineStage stage) {
        // Task 0142: during a storage outage no staged job is taken at all (every stage stores or reads files).
        return storageOutage.paused() || AI_STAGES.contains(stage) && aiOutage.paused() || READING_STAGES.contains(stage) && readingOutage.paused(); // 0270
    }

    /** Task 0116: the workers' maintenance: during an outage, whether the AI servers are back. */
    public void probeAiServers() {
        aiOutage.probe(); readingOutage.probe(); // Task 0270: and whether the reading service is back
    }

    /** Task 0116: since when the AI work waits (the Cases banner); empty while the servers work. */
    public Optional<java.time.Instant> aiWorkPausedSince() {
        return aiOutage.pausedSince();
    }

    /** The next due job of one stage, claimed with a new claim number. */
    public Optional<PipelineJob> claimNext(PipelineStage stage, String owner) {
        if (!STAGES.contains(stage)) throw new IllegalArgumentException("Not a staged processing stage: " + stage);
        if (waitsForAiServers(stage)) return Optional.empty();
        // Stage jobs have no destination, so the per-destination limit does not apply.
        return jobs.claimNext(EnumSet.of(stage), owner, settings.claimLease(), 1);
    }

    /** Task 0079: as above; a Bulk job only of these sources. */
    public Optional<PipelineJob> claimNext(PipelineStage stage, String owner, java.util.Set<String> openBulkSources) {
        if (!STAGES.contains(stage)) throw new IllegalArgumentException("Not a staged processing stage: " + stage);
        if (waitsForAiServers(stage)) return Optional.empty();
        return jobs.claimNext(EnumSet.of(stage), owner, settings.claimLease(), 1, openBulkSources);
    }

    /** Renews a running job's claim. False when the claim is no longer this worker's. */
    public boolean renew(PipelineJob job) {
        return jobs.renew(job.id(), job.claimToken(), settings.claimLease());
    }

    /**
     * Runs one claimed job: its step and its result in one transaction (see the class comment), then the case's gate.
     */
    public Outcome run(PipelineJob job) {
        Objects.requireNonNull(job, "job");
        CorrelationId correlationId = CorrelationId.generate();
        // Task 0150: every line written while the job runs carries its correlation id, the database driver's own error
        // line too, so it can be matched with the failure line (which names the same id).
        try (var ignored = com.securedoc.platform.application.observability.StructuredLogContext.open(Map.of(
                "correlationId", correlationId.value(), "tenantId", job.tenantId().value(),
                "packageId", job.packageId().value()))) {
            // Task 0351 step 4: the case's AI models for every request this job makes.
            return com.securedoc.platform.application.settings.engine.CaseModelScope.using(modelsOf(job),
                    () -> runInContext(job, correlationId));
        }
    }

    private Outcome runInContext(PipelineJob job, CorrelationId correlationId) {
        // Task 0152: this step's waiting and working time, for the case's CASE_FINISHED line. The case's status is
        // compared before and after the whole run (its step and the gate after it): a step can move the case itself
        // (REDACT completing it, a failure stopping it), so the gate alone does not see every move.
        java.time.Instant startedAt = java.time.Instant.now();
        PackageStatus before = caseStatus(job);
        try (var trace = openDebugTrace(job)) {
            ReadingEngine stepReading = readingFor(job.stage(), reading);
            if (!readsPages(job.stage()) || job.documentId() == null) {
                return ReadingScope.using(stepReading, () -> runTimed(job, correlationId));
            }
            // Task 0263 part 2: which reading read the step's pages (documents.reading; internal only).
            return ReadingScope.counting(stepReading, () -> runTimed(job, correlationId), tally -> recordReading(job, tally));
        } finally {
            timings.record(job.packageId(), job.stage(), job.createdAt(), startedAt, java.time.Instant.now());
            PackageStatus after = caseStatus(job);
            if (before != null && after != null && before != after) {
                logCaseFinished(job.tenantId(), job.packageId(), before, after);
            }
        }
    }

    /**
     * Task 0181: the development debug trace's scope for this job (local only; off, nothing is read). The case's folder
     * is its drop's name (else the case id); a case is a test-set case when its drop names its {@code test_source}.
     */
    private DebugTrace.Scope openDebugTrace(PipelineJob job) {
        if (!DebugTrace.installed()) {
            return DebugTrace.open(null, false);
        }
        try {
            DocumentPackage pkg = packageRepository.findByIdAndTenantId(job.packageId(), job.tenantId()).orElse(null);
            if (pkg == null || job.documentId() == null) {
                return DebugTrace.open(null, false);
            }
            String file = documentRepository.findByIdAndTenantId(job.documentId(), job.tenantId())
                    .map(d -> d.fileName().value()).orElse(job.documentId().value().toString());
            String caseRef = pkg.sourceReference().filter(s -> !s.isBlank()).orElse(pkg.id().value().toString());
            boolean testSet = pkg.metadata().get(TEST_SOURCE).filter(s -> !s.isBlank()).isPresent();
            return DebugTrace.open(
                    new DebugTrace.Target(caseRef, file), testSet);
        } catch (RuntimeException notRead) {
            return DebugTrace.open(null, false);
        }
    }

    /** Task 0181: the package metadata key that marks a test-set case (owner-run writes it in each drop's manifest). */
    public static final String TEST_SOURCE = "test_source";

    /** Task 0152: the case's status now, or null when it can't be read (never fails the run). */
    private PackageStatus caseStatus(PipelineJob job) {
        try {
            return packageRepository.findByIdAndTenantId(job.packageId(), job.tenantId())
                    .map(DocumentPackage::status).orElse(null);
        } catch (RuntimeException notRead) {
            return null;
        }
    }

    private Outcome runTimed(PipelineJob job, CorrelationId correlationId) {
        List<ArtifactStorageReference> stored = new ArrayList<>();
        List<ArtifactStorageReference> discarded = new ArrayList<>();
        if (job.stage() == PipelineStage.FIND && job.isPageBatch()) prepareFind(job, correlationId);
        VisionPageResult visionPage = job.stage() == PipelineStage.VISION ? readVisionPage(job, correlationId) : null;
        com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared clerkAnswers;
        try {
            clerkAnswers = job.stage() == PipelineStage.CLERK ? askClerk(job) : null;
        } catch (WaitForAiServers outage) {
            // Task 0336 (C's review 13 Dec, item 5): the clerk waits for the AI servers as the other AI stages do.
            return waitForAiServers(job, correlationId);
        }
        // Task 0116: the page was not read because the AI servers are down: the job waits, it is not this page's.
        if (AiServerOutage.outageKind(visionPage) && aiOutage.confirms()) return waitForAiServers(job, correlationId);
        try {
            transactions.inNewTransaction(() -> StagedStepScope.tracking(stored, discarded, () -> {
                runStep(job, correlationId, visionPage, clerkAnswers);
                return null;
            }));
            // Saved: the batch results this step gathered are no longer needed.
            deleteStored(discarded);
        } catch (WaitForReading outage) { deleteStored(stored); return waitForReading(job, correlationId); /* 0270: as below */ } catch (WaitForBusyReading busy) { deleteStored(stored); return waitForBusyReading(job, correlationId); /* 0297 */ } catch (WaitForAiServers outage) {
            // Task 0116: nothing of the step was kept (its transaction rolled back); the job waits for the servers.
            deleteStored(stored);
            return waitForAiServers(job, correlationId);
        } catch (WaitForStorage outage) {
            // Task 0142: as above; the job waits for the storage.
            deleteStored(stored);
            return waitForStorage(job, correlationId);
        } catch (ClaimLost lost) {
            deleteStored(stored);
            log.warn("PIPELINE_JOB_CLAIM_LOST job={} stage={} package={} claimToken={} reasonCode=RESULT_NOT_SAVED",
                    job.id(), job.stage(), job.packageId(), job.claimToken());
            return Outcome.CLAIM_LOST;
        } catch (RuntimeException notSavedOrDatabase) {
            // The step's writes could not be committed (for example a database error left the transaction unusable).
            // Record the failure as inline does, in a new transaction, still fenced by the claim number.
            // Task 0150: a database failure inside the step comes here too (DatabaseFailureInStep), so its incident is
            // written once, in this new transaction, never in the aborted one.
            ProcessingStage failedStage = notSavedOrDatabase instanceof DatabaseFailureInStep inStep
                    ? inStep.stage : processingStage(job.stage());
            RuntimeException notSaved = notSavedOrDatabase instanceof DatabaseFailureInStep inStep
                    ? inStep.cause : notSavedOrDatabase;
            deleteStored(stored); if (ReadingOutage.outageKind(notSaved) && readingOutage.confirms()) return waitForReading(job, correlationId); // 0270
            if (ReadingOutage.outageKind(notSaved) && readingBusy.next(job).isPresent()) return waitForBusyReading(job, correlationId); // 0297
            // Task 0142: a storage refusal that passes, met outside the step's own handling: the job waits.
            if (StorageOutage.outageKind(notSaved) && storageOutage.confirms(job.tenantId(), notSaved)) {
                return waitForStorage(job, correlationId);
            }
            try {
                transactions.inNewTransaction(() -> {
                    Document document = documentRepository.findByIdAndTenantId(job.documentId(), job.tenantId())
                            .orElse(null);
                    recordStepFailure(job, document, failedStage, notSaved, correlationId);
                    finishOrThrow(job, LvErrorCodes.forPlatformFailure(notSaved).code(), "STEP_NOT_SAVED",
                            correlationId);
                    return null;
                });
            } catch (ClaimLost lost) {
                log.warn("PIPELINE_JOB_CLAIM_LOST job={} stage={} package={} claimToken={} reasonCode=FAILURE_NOT_SAVED",
                        job.id(), job.stage(), job.packageId(), job.claimToken());
                return Outcome.CLAIM_LOST;
            }
        }
        gateSafely(job.tenantId(), job.packageId(), correlationId);
        return Outcome.DONE;
    }

    /** Task 0065: outside any transaction; the step does it itself, and records why, when this failed. */
    private void prepareFind(PipelineJob job, CorrelationId correlationId) {
        try {
            if (!jobs.claimIsCurrent(job.id(), job.claimToken())) return;
            boolean detecting = documentRepository.findByIdAndTenantId(job.documentId(), job.tenantId())
                    .map(document -> document.status() == DocumentStatus.DETECTING).orElse(false);
            boolean open = packageRepository.findByIdAndTenantId(job.packageId(), job.tenantId())
                    .map(pkg -> OPEN.contains(pkg.status())).orElse(false);
            if (detecting && open) detectSensitiveData.prepareBatch(wholeDocument(job, correlationId));
        } catch (RuntimeException failure) {
            // The server is stopping: the job's claim runs out and another worker takes it.
            if (Thread.currentThread().isInterrupted()) throw failure;
            log.warn("DOCUMENT_SUMMARY_NOT_PREPARED job={} package={} type={}", job.id(), job.packageId(),
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * Task 0064: the page, read outside any transaction; null when there is nothing to read or it failed (the step then
     * finds out why inside its own transaction, and records it).
     */
    private VisionPageResult readVisionPage(PipelineJob job, CorrelationId correlationId) {
        try {
            if (!jobs.claimIsCurrent(job.id(), job.claimToken())) return null;
            boolean open = packageRepository.findByIdAndTenantId(job.packageId(), job.tenantId())
                    .map(pkg -> OPEN.contains(pkg.status())).orElse(false);
            boolean detecting = documentRepository.findByIdAndTenantId(job.documentId(), job.tenantId())
                    .map(document -> document.status() == DocumentStatus.DETECTING).orElse(false);
            return open && detecting ? detectSensitiveData.readVisionPage(wholeDocument(job, correlationId),
                    job.pageFrom()) : null;
        } catch (RuntimeException failure) {
            // The server is stopping: the job's claim runs out and another worker reads the page.
            if (Thread.currentThread().isInterrupted()) throw failure;
            log.warn("VISION_PAGE_READ_FAILED job={} package={} type={}", job.id(), job.packageId(),
                    failure.getClass().getSimpleName());
            return null;
        }
    }

    private static DetectSensitiveDataCommand wholeDocument(PipelineJob job, CorrelationId correlationId) {
        return DetectSensitiveDataCommand.of(job.documentId(), job.packageId(), job.tenantId(), correlationId);
    }

    /**
     * Task 0336: the clerk asked outside any transaction (as a vision page is read); null when there is nothing to ask
     * or it failed (the items then stay with a person).
     */
    private com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared askClerk(PipelineJob job) {
        try {
            if (clerk == null || !jobs.claimIsCurrent(job.id(), job.claimToken())) return null;
            boolean open = packageRepository.findByIdAndTenantId(job.packageId(), job.tenantId())
                    .map(pkg -> OPEN.contains(pkg.status())).orElse(false);
            if (!open) return null;
            var prepared = clerk.ask(job.tenantId(), job.documentId());
            // Task 0336 (C's review 13 Dec, item 5): a page not answered as an outage is (server not reachable, timed
            // out, busy or failing) while the servers are confirmed down: the job waits, as a vision page does. Down
            // for this page only (the probe finds them up): its items go to a person, as before.
            if (prepared != null && prepared.notAnsweredAsAnOutage() && aiOutage.confirms()) throw new WaitForAiServers();
            return prepared;
        } catch (WaitForAiServers outage) {
            throw outage;
        } catch (RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) throw failure;
            if (AiServerOutage.outageKind(failure) && aiOutage.confirms()) throw new WaitForAiServers();
            log.warn("CLERK_NOT_ASKED job={} package={} type={}", job.id(), job.packageId(),
                    failure.getClass().getSimpleName());
            return null;
        }
    }

    private void runStep(PipelineJob job, CorrelationId correlationId, VisionPageResult visionPage,
                         com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared clerkAnswers) {
        if (!jobs.claimIsCurrent(job.id(), job.claimToken())) throw new ClaimLost();
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(job.packageId(), job.tenantId()).orElse(null);
        if (pkg == null || !OPEN.contains(pkg.status())) {
            // The case was stopped (a document failed, LV-PRC-008, cancelled): its remaining jobs do nothing.
            finishOrThrow(job, PipelineJobStatus.STOPPED, null, "CASE_NOT_OPEN", correlationId);
            return;
        }
        Document document = documentRepository.findByIdAndTenantId(job.documentId(), job.tenantId()).orElse(null);
        if (document == null) {
            finishOrThrow(job, PipelineJobStatus.STOPPED, null, "DOCUMENT_NOT_FOUND", correlationId);
            return;
        }
        String code = null;
        String detail = null;
        try {
            detail = switch (job.stage()) {
                case TEXT -> text(job, document, correlationId);
                case FIND -> find(job, document, correlationId);
                case VISION -> vision(job, document, correlationId, visionPage);
                case CLERK -> clerk(job, document, clerkAnswers);
                case REDACT -> redact(job, document, correlationId);
                default -> throw new IllegalStateException("Not a staged processing stage: " + job.stage());
            };
        } catch (ClaimLost lost) {
            throw lost;
        } catch (ValidationException precondition) {
            if (job.stage() != PipelineStage.REDACT) {
                recordStepFailure(job, document, processingStage(job.stage()), precondition, correlationId);
            }
            // REDACT: a review precondition is not a technical failure (as inline); the gate decides what follows.
            code = precondition.lvCode() == null ? null : precondition.lvCode().code();
            detail = job.stage() == PipelineStage.REDACT ? "REVIEW_PRECONDITION" : "STEP_FAILED";
        } catch (StepFailure failure) {
            // Task 0116: failed as an outage does while the AI servers are down: not this document's; it waits.
            if (AiServerOutage.outageKind(failure.cause) && aiOutage.confirms()) throw new WaitForAiServers(); if (ReadingOutage.outageKind(failure.cause) && readingOutage.confirms()) throw new WaitForReading(); // 0270
            // Task 0297: not read while the service answers (busy): the job waits, using no try, until its last wait.
            RuntimeException stepCause = busyOrGaveUp(job, failure.cause);
            // Task 0142: the storage refused in a way that passes: not this document's; it waits.
            if (StorageOutage.outageKind(failure.cause) && storageOutage.confirms(job.tenantId(), failure.cause)) {
                throw new WaitForStorage();
            }
            // Task 0150: a database failure left this transaction unusable: recorded once, in a new one (run).
            if (LvErrorCodes.isDatabaseFailure(failure.cause)) throw new DatabaseFailureInStep(failure.stage, failure.cause);
            recordStepFailure(job, document, failure.stage, stepCause, correlationId);
            code = LvErrorCodes.forPlatformFailure(stepCause).code();
            detail = "STEP_FAILED";
        } catch (RuntimeException failure) {
            if (AiServerOutage.outageKind(failure) && aiOutage.confirms()) throw new WaitForAiServers(); if (ReadingOutage.outageKind(failure) && readingOutage.confirms()) throw new WaitForReading(); // 0270
            failure = busyOrGaveUp(job, failure); // Task 0297
            if (StorageOutage.outageKind(failure) && storageOutage.confirms(job.tenantId(), failure)) {
                throw new WaitForStorage();
            }
            if (LvErrorCodes.isDatabaseFailure(failure)) {
                throw new DatabaseFailureInStep(processingStage(job.stage()), failure);
            }
            recordStepFailure(job, document, processingStage(job.stage()), failure, correlationId);
            code = LvErrorCodes.forPlatformFailure(failure).code();
            detail = "STEP_FAILED";
        }
        finishOrThrow(job, code, detail, correlationId);
    }

    /** TEXT: the document's text is read (native text or OCR), as inline; then its FIND job is queued. */
    private String text(PipelineJob job, Document document, CorrelationId correlationId) {
        if (document.status() != DocumentStatus.UPLOADED) {
            // Already read by an earlier run of this job whose result was saved: only the next job is missing.
            if (document.status() == DocumentStatus.DETECTING) {
                if (!hasJob(jobs.findByTenantIdAndPackageId(job.tenantId(), job.packageId()), PipelineStage.FIND,
                        document.id(), job.exportCycle())) {
                    queueFind(job.tenantId(), job.packageId(), document, job.exportCycle(), correlationId);
                }
            }
            return "ALREADY_" + document.status();
        }
        if (job.isPageBatch()) return textBatch(job, document, correlationId);
        startAndRead(job, document, correlationId, List.of());
        queueFind(job.tenantId(), job.packageId(), reload(job, document), job.exportCycle(), correlationId);
        return null;
    }

    /** One page batch of TEXT; the last one gathers the document's text. */
    private String textBatch(PipelineJob job, Document document, CorrelationId correlationId) {
        try {
            extractDocumentText.extractBatch(command(job, correlationId));
        } catch (RuntimeException failure) {
            throw new StepFailure(ProcessingStage.TEXT_EXTRACTION, failure);
        }
        List<PipelineJob> batches = lastOfItsStage(job);
        if (batches.isEmpty()) return null;
        startAndRead(job, document, correlationId, batchesOf(batches, PipelineStage.TEXT));
        queueFind(job.tenantId(), job.packageId(), reload(job, document), job.exportCycle(), correlationId);
        return null;
    }

    private static PageBatchCommand command(PipelineJob job, CorrelationId correlationId) {
        return new PageBatchCommand(new PageBatch(job.id(), job.pageFrom(), job.pageTo()), job.documentId(),
                job.packageId(), job.tenantId(), correlationId);
    }

    private Document reload(PipelineJob job, Document document) {
        return documentRepository.findByIdAndTenantId(document.id(), job.tenantId()).orElse(document);
    }

    /**
     * Every batch of the job's document and stage when the others are all done (this one's result is in this
     * transaction); otherwise empty. The gate lock is held until this transaction ends, so of two batches finishing
     * together the second sees the first as done. A batch that failed (its document is then FAILED) is never gathered.
     */
    private List<PipelineJob> lastOfItsStage(PipelineJob job) {
        jobs.lockCaseGate(job.tenantId(), job.packageId());
        List<PipelineJob> batches = jobs.findByTenantIdAndPackageId(job.tenantId(), job.packageId()).stream()
                .filter(other -> gatheredTogether(other.stage(), job.stage())
                        && job.documentId().equals(other.documentId()) && other.exportCycle() == job.exportCycle())
                .sorted(java.util.Comparator.comparingInt(PipelineJob::pageFrom)).toList();
        boolean othersDone = batches.stream().filter(other -> !other.id().equals(job.id()))
                .allMatch(other -> other.status() == PipelineJobStatus.DONE && other.lastLvCode() == null
                        && other.lastDetail() == null);
        return othersDone ? batches : List.of();
    }

    /** Task 0064: a document's search and its vision pages are one gathering. */
    private static boolean gatheredTogether(PipelineStage a, PipelineStage b) {
        return a == b || (SEARCH.contains(a) && SEARCH.contains(b));
    }

    private static List<PageBatch> batchesOf(List<PipelineJob> jobs, PipelineStage stage) {
        return jobs.stream().filter(job -> job.stage() == stage)
                .map(job -> new PageBatch(job.id(), job.pageFrom(), job.pageTo())).toList();
    }

    /** UPLOADED to DETECTING: the document is read, or its read batches are gathered. */
    private void startAndRead(PipelineJob job, Document document, CorrelationId correlationId,
                              List<PageBatch> batches) {
        if (job.attempts() > 0 || job.claimToken() > 1) {
            // Task 0301: claimed before (a claim that ran out with its server uses no attempt). A lost run's document lock (an inline run's, or one written outside this transaction) must not refuse
            // the retry. While this job is claimed no other worker works on this document.
            processingLockPort.forceRelease(DOCUMENT_PROCESSING_LOCK_PREFIX + document.id().value());
        }
        ProcessingStage stage = ProcessingStage.DOCUMENT_PROCESSING;
        try {
            StartDocumentProcessingResult start = startDocumentProcessing.execute(StartDocumentProcessingCommand.of(
                    document.id(), job.packageId(), job.tenantId(), correlationId));
            stage = ProcessingStage.TEXT_EXTRACTION;
            ExtractDocumentTextCommand read = ExtractDocumentTextCommand.of(document.id(), job.packageId(),
                    job.tenantId(), start.lockKey(), start.lockToken(), correlationId);
            if (batches.isEmpty()) extractDocumentText.execute(read);
            else extractDocumentText.completeFromBatches(read, batches);
        } catch (RuntimeException failure) {
            throw new StepFailure(stage, failure);
        }
    }

    /** FIND: sensitive data is found (rules and AI), as inline. What follows is the gate's decision. */
    private String find(PipelineJob job, Document document, CorrelationId correlationId) {
        if (document.status() != DocumentStatus.DETECTING) return "ALREADY_" + document.status();
        try {
            if (!job.isPageBatch()) {
                detectSensitiveData.execute(wholeDocument(job, correlationId));
                queueClerkIfAsked(job, correlationId);
            } else {
                detectSensitiveData.detectBatch(command(job, correlationId));
                completeIfLast(job, correlationId);
            }
        } catch (RuntimeException failure) {
            throw new StepFailure(ProcessingStage.SENSITIVE_DETECTION, failure);
        }
        return null;
    }

    /** VISION (task 0064): one routed page's result is kept; the last search or vision job gathers the document. */
    private String vision(PipelineJob job, Document document, CorrelationId correlationId, VisionPageResult result) {
        if (document.status() != DocumentStatus.DETECTING) return "ALREADY_" + document.status();
        try {
            detectSensitiveData.saveVisionPage(command(job, correlationId), result != null ? result
                    : detectSensitiveData.readVisionPage(wholeDocument(job, correlationId), job.pageFrom()));
            completeIfLast(job, correlationId);
        } catch (RuntimeException failure) {
            throw new StepFailure(ProcessingStage.SENSITIVE_DETECTION, failure);
        }
        return null;
    }

    private void completeIfLast(PipelineJob job, CorrelationId correlationId) {
        List<PipelineJob> search = lastOfItsStage(job);
        if (search.isEmpty()) return;
        detectSensitiveData.completeFromBatches(wholeDocument(job, correlationId),
                batchesOf(search, PipelineStage.FIND), batchesOf(search, PipelineStage.VISION));
        queueClerkIfAsked(job, correlationId);
    }

    /**
     * Task 0336: with the clerk on, a document whose search is gathered and that has items for a person gets one CLERK
     * job (in the gathering's transaction, so it is saved with the result). The case's gate waits for it.
     */
    private void queueClerkIfAsked(PipelineJob job, CorrelationId correlationId) {
        if (clerk == null || !clerk.hasAskedItems(job.tenantId(), job.documentId())) return;
        if (hasJob(jobs.findByTenantIdAndPackageId(job.tenantId(), job.packageId()), PipelineStage.CLERK,
                job.documentId(), job.exportCycle())) return;
        queue(PipelineStage.CLERK, job.tenantId(), job.packageId(), job.documentId(), job.exportCycle(), correlationId,
                false);
    }

    /**
     * CLERK (task 0336): the clerk's answers decided by our rules, in this transaction. Never clears a page, never
     * removes a cover, never touches the final check's findings; without answers nothing changes.
     */
    private String clerk(PipelineJob job, Document document,
                         com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared answers) {
        if (clerk == null) return "CLERK_OFF";
        if (document.status() == DocumentStatus.FAILED) return "ALREADY_" + document.status();
        if (answers == null) return "NOT_ASKED";
        try {
            var counts = clerk.apply(job.tenantId(), job.documentId(), answers);
            return "ASKED_" + counts.asked();
        } catch (RuntimeException failure) {
            if (LvErrorCodes.isDatabaseFailure(failure)) throw failure;
            // Task 0336 (C's review 13 Dec, item 2): the clerk is a helper. Any failure while it decides but the
            // database's leaves its items with a person (ClerkStep saves last, so nothing of it is saved) and the case
            // goes on to review, never stopped. A database failure is a real one and goes the usual way.
            log.warn("CLERK_NOT_DECIDED job={} package={} type={} at={}", job.id(), job.packageId(),
                    failure.getClass().getSimpleName(),
                    com.securedoc.platform.application.detection.clerk.ClerkStep.thrownAt(failure));
            return "NOT_DECIDED";
        }
    }

    /** REDACT: the document is redacted with its safety check and the final check (task 0044), as inline. */
    private String redact(PipelineJob job, Document document, CorrelationId correlationId) {
        if (document.status() != DocumentStatus.REDACTING) return "ALREADY_" + document.status();
        if (inline.hasDetectedFindings(document.id(), job.tenantId())) {
            // Task 0119: one review stop per case: the final check's findings join the review now.
            redactDocument.checkBeforeReview(RedactDocumentCommand.of(document.id(), job.packageId(), job.tenantId(),
                    correlationId));
            return "WAITING_FOR_REVIEW";
        }
        try {
            redactDocument.execute(RedactDocumentCommand.of(document.id(), job.packageId(), job.tenantId(),
                    correlationId));
        } catch (ValidationException precondition) {
            throw precondition;
        } catch (RuntimeException failure) {
            throw new StepFailure(ProcessingStage.REDACTION, failure);
        }
        // Task 0112: the final check (or the second check) held pages for a person and nothing was kept. Said in the
        // job, so the gate runs it again once a person has checked them (the final check then runs again too).
        // A run that kept nothing and asked no one is not held: the gate stops its case (LV-PRC-011), never a loop.
        if (reload(job, document).status() != DocumentStatus.REDACTING) return null;
        return inline.hasDetectedFindings(document.id(), job.tenantId()) ? HELD_FOR_A_PERSON : "KEPT_NOTHING";
    }

    /** Task 0112: the REDACT job's detail when its run kept nothing and sent pages to a person. */
    static final String HELD_FOR_A_PERSON = "HELD_FOR_A_PERSON";

    /**
     * Task 0112: a finished REDACT run that waited for a person. Once nothing is left for a person, the gate runs it
     * again. Each run again needs a person's decision in between, so it can never loop by itself.
     */
    private static boolean waitedForAPerson(PipelineJob job) {
        return HELD_FOR_A_PERSON.equals(job.lastDetail()) || "WAITING_FOR_REVIEW".equals(job.lastDetail());
    }

    /** As inline: a Support incident for the stage, and the document FAILED with a safe reason. */
    private void recordStepFailure(PipelineJob job, Document document, ProcessingStage stage, Exception failure,
                                   CorrelationId correlationId) {
        incidents.recordFailure(job.tenantId(), job.packageId(), job.documentId(), stage, failure, correlationId,
                job.stage() == PipelineStage.REDACT ? "Document redaction failed" : "Document processing failed",
                Map.of());
        if (document != null) {
            inline.markDocumentFailedIfNeeded(document.id(), job.tenantId(), correlationId,
                    TechnicalFailureClassifier.safeAuditDetail(failure, job.stage() == PipelineStage.REDACT
                            ? "Document redaction failed" : "Document processing failed"));
        }
    }

    private void finishOrThrow(PipelineJob job, String code, String detail, CorrelationId correlationId) {
        finishOrThrow(job, PipelineJobStatus.DONE, code, detail, correlationId);
    }

    /** The fenced save: the job's result, only while its claim number is current; otherwise nothing counts. */
    private void finishOrThrow(PipelineJob job, PipelineJobStatus status, String code, String detail,
                               CorrelationId correlationId) {
        boolean saved = jobs.finish(job.id(), job.claimToken(), new PipelineJobRepository.Finish(status,
                job.attempts(), null, code, detail, false, false, code != null));
        if (!saved) throw new ClaimLost();
        auditStatus(job, PipelineJobStatus.RUNNING, status, code, detail, correlationId);
    }

    private void deleteStored(List<ArtifactStorageReference> stored) {
        for (ArtifactStorageReference reference : stored) {
            try {
                storage.delete(reference);
            } catch (RuntimeException failure) {
                log.warn("PIPELINE_JOB_STORED_FILE_DELETE_FAILED type={}", failure.getClass().getSimpleName());
            }
        }
    }

    // --------------------------------------------------------------------------------------------------- gates

    private void gateSafely(TenantId tenantId, PackageId packageId, CorrelationId correlationId) {
        try {
            gate(tenantId, packageId, correlationId);
        } catch (RuntimeException failure) {
            // The job's result is saved; the gate runs again after the case's next job, or when it is triggered.
            log.warn("PIPELINE_CASE_GATE_FAILED package={} type={} code={}", packageId,
                    failure.getClass().getSimpleName(), LvErrorCodes.forPlatformFailure(failure).code());
        }
    }

    /**
     * The case's gate, one at a time per case. Reads only saved document states, so the last of two documents to
     * finish always sees both.
     */
    void gate(TenantId tenantId, PackageId packageId, CorrelationId correlationId) {
        PackageStatus before = packageRepository.findByIdAndTenantId(packageId, tenantId)
                .map(DocumentPackage::status).orElse(null);
        transactions.inNewTransaction(() -> {
            jobs.lockCaseGate(tenantId, packageId);
            decide(tenantId, packageId, correlationId);
            return null;
        });
        PackageStatus after = packageRepository.findByIdAndTenantId(packageId, tenantId)
                .map(DocumentPackage::status).orElse(null);
        if (before != after) {
            log.info("PIPELINE_CASE_GATE_MOVED package={} from={} to={}", packageId, before, after);
            try {
                int documents = documentRepository.findByPackageIdAndTenantId(packageId, tenantId).size();
                telemetry.processingFinished(tenantId, packageId, after == null ? "UNKNOWN" : after.name(), 0L,
                        documents);
            } catch (RuntimeException ignored) {
                // Product telemetry must never mask processing outcome.
            }
        }
    }

    /** Task 0152: per case, the waiting and working time of the steps this server ran. */
    private final CaseTimings timings = new CaseTimings();

    /**
     * Task 0152: one {@code CASE_FINISHED} line when a case leaves processing: outcome, documents, pages, time per stage
     * (waiting and working), the Review reasons as codes, the LV code and reference when it stopped. Never values.
     * A failure here never changes the case.
     */
    private void logCaseFinished(TenantId tenantId, PackageId packageId, PackageStatus before, PackageStatus after) {
        String outcome = CaseFinishedLine.outcome(before, after);
        if (outcome == null) return;
        try {
            List<Document> documents = documentRepository.findByPackageIdAndTenantId(packageId, tenantId);
            int pages = documents.stream().mapToInt(Document::pageCount).sum();
            List<String> reasons = List.of();
            if ("REVIEW".equals(outcome)) {
                List<com.securedoc.platform.domain.finding.Finding> waiting = new ArrayList<>();
                for (Document document : documents) waiting.addAll(inline.findingsForAPerson(document.id(), tenantId));
                boolean everyDocumentDone = documents.stream().allMatch(d -> d.status() == DocumentStatus.PROCESSED);
                reasons = CaseFinishedLine.reviewReasons(waiting, everyDocumentDone,
                        inline.fieldCheckReasons(packageId, tenantId));
            }
            String lvCode = null;
            String reference = null;
            if ("STOPPED".equals(outcome)) {
                lvCode = incidents.latestLvCode(packageId, tenantId).orElse(null);
                reference = incidents.latestReference(packageId, tenantId).orElse(null);
            }
            log.info(CaseFinishedLine.line(packageId, outcome, documents.size(), pages, timings.take(packageId), reasons,
                    lvCode, reference));
        } catch (RuntimeException notWritten) {
            log.warn("CASE_FINISHED_NOT_WRITTEN package={} type={}", packageId, notWritten.getClass().getSimpleName());
        }
    }

    private void decide(TenantId tenantId, PackageId packageId, CorrelationId correlationId) {
        // Task 0119: the case's jobs are read first, before the case and its documents. A job and its document's result
        // are saved together, so a job read as finished always has its document's new state in the reads after it (the
        // case loads its documents, so it comes after too). Read the other way round, a document finishing in between
        // was seen still waiting with its job finished, and a good case was stopped (LV-PRC-011).
        List<PipelineJob> caseJobs = jobs.findByTenantIdAndPackageId(tenantId, packageId);
        DocumentPackage pkg = packageRepository.findByIdAndTenantId(packageId, tenantId).orElse(null);
        if (pkg == null || !OPEN.contains(pkg.status())) return;
        List<Document> documents = documentRepository.findByPackageIdAndTenantId(packageId, tenantId);
        if (documents.isEmpty()) return;
        boolean stillReadingOrFinding = documents.stream().anyMatch(document ->
                document.status() == DocumentStatus.UPLOADED
                        || document.status() == DocumentStatus.EXTRACTING
                        || document.status() == DocumentStatus.DETECTING);
        if (stillReadingOrFinding) return;
        // Task 0336: a document's clerk is part of its search: the gate waits for its open CLERK job.
        if (caseJobs.stream().anyMatch(job -> job.stage() == PipelineStage.CLERK && job.status().open())) return;
        boolean anyFailed = documents.stream().anyMatch(document -> document.status() == DocumentStatus.FAILED);
        // Task 0313 (a): before the case goes to Review or is redacted, a business hold whose digits are no other SSN or
        // ITIN finding of the case is let go (only while the case is still processing; a person's case is never touched).
        if (businessNumbers != null && !anyFailed && pkg.status() == PackageStatus.PROCESSING) {
            int letGo = businessNumbers.letGo(tenantId, documents);
            if (letGo > 0) log.info("CASE_BUSINESS_NUMBERS_LET_GO package={} findings={}", packageId, letGo);
        }
        // Task 0318 fix: with the evidence record on, each record's 'rep' slot, now that every document is searched
        // (recorded only; it decides nothing).
        if (caseRepeats != null && !anyFailed && pkg.status() == PackageStatus.PROCESSING) {
            caseRepeats.mark(tenantId, documents);
        }
        boolean needsReview = documents.stream().anyMatch(document ->
                inline.hasDetectedFindings(document.id(), tenantId));
        if (!anyFailed && needsReview && pkg.status() == PackageStatus.PROCESSING
                && checkEveryDocumentBeforeReview(tenantId, packageId, documents, caseJobs, correlationId)) {
            return;
        }
        if (anyFailed || needsReview) {
            // Inline's own gate: a failed document fails the case; a finding for a person sends it to Review.
            inline.completeStagedPackageIfReady(packageId, tenantId, correlationId);
            return;
        }
        List<Document> waitingForRedaction = documents.stream()
                .filter(document -> document.status() == DocumentStatus.REDACTING).toList();
        if (!waitingForRedaction.isEmpty()) {
            int cycle = lifecycleService.nextExportCycle(packageId, tenantId);
            List<PipelineJob> existing = caseJobs;
            List<Document> nothingPlanned = new ArrayList<>();
            for (Document document : waitingForRedaction) {
                PipelineJob done = pkg.status() != PackageStatus.PROCESSING ? null : existing.stream()
                        .filter(job -> job.stage() == PipelineStage.REDACT && document.id().equals(job.documentId())
                                && job.exportCycle() == cycle && job.status() == PipelineJobStatus.DONE)
                        .findFirst().orElse(null);
                if (done == null) {
                    queue(PipelineStage.REDACT, tenantId, packageId, document.id(), cycle, correlationId, false);
                } else if (waitedForAPerson(done)) {
                    // Task 0112: the person has checked what the last run held; it runs again, final check included.
                    queue(PipelineStage.REDACT, tenantId, packageId, document.id(), cycle, correlationId, true);
                } else {
                    nothingPlanned.add(document);
                }
            }
            if (!nothingPlanned.isEmpty()) stopNothingPlanned(tenantId, packageId, nothingPlanned, correlationId);
            return;
        }
        // Every document is redacted: Ready for export (final approval if the entity asks for it), as inline. The case
        // always ends in an export job, whatever export-mode says now: nothing is sent in this transaction (task 0052).
        inline.completeStagedPackageIfReady(packageId, tenantId, correlationId);
    }

    /** Task 0119: a REDACT job that is still to run (or running). */
    private static final Set<PipelineJobStatus> OPEN_JOB = EnumSet.of(PipelineJobStatus.READY, PipelineJobStatus.RUNNING,
            PipelineJobStatus.WAITING_RETRY, PipelineJobStatus.PAUSED);

    /**
     * Task 0119 (owner: one review stop per case). Before the case goes to Review, every document waiting for
     * redaction has its REDACT run in this cycle: one with nothing for a person is redacted and checked (its final
     * check may hold pages), one with findings for a person has the checks run on a trial file, so all its items are in
     * this review. True while a run is queued or still running: the case goes to Review when the last one ends.
     */
    private boolean checkEveryDocumentBeforeReview(TenantId tenantId, PackageId packageId, List<Document> documents,
                                                   List<PipelineJob> existing, CorrelationId correlationId) {
        int cycle = lifecycleService.nextExportCycle(packageId, tenantId);
        boolean waiting = false;
        for (Document document : documents) {
            if (document.status() != DocumentStatus.REDACTING) continue;
            PipelineJob run = existing.stream()
                    .filter(job -> job.stage() == PipelineStage.REDACT && document.id().equals(job.documentId())
                            && job.exportCycle() == cycle)
                    .findFirst().orElse(null);
            if (run == null) {
                queue(PipelineStage.REDACT, tenantId, packageId, document.id(), cycle, correlationId, false);
                waiting = true;
            } else if (OPEN_JOB.contains(run.status())) {
                waiting = true;
            }
        }
        return waiting;
    }

    /**
     * Task 0112: a case in PROCESSING whose document waits for redaction, its redaction run finished, and nothing is
     * planned for it. It would never move again, so it stops (shown as Stopped) with LV-PRC-011 and an error in the log.
     */
    private void stopNothingPlanned(TenantId tenantId, PackageId packageId, List<Document> documents,
                                    CorrelationId correlationId) {
        log.error("PIPELINE_CASE_NOTHING_PLANNED package={} documents={} lvCode={}", packageId, documents.size(),
                LvErrorCode.PRC_011.code());
        recoveryService.stopNothingPlanned(packageId, tenantId, correlationId);
    }

    // ------------------------------------------------------------------------------------------- expired claims

    /**
     * Stage jobs whose claim ran out (a server stopped mid-job) go back to the queue. Task 0301 (F2): a claim that ran
     * out alone counts as an attempt, and at {@code maxAttempts} the job goes to NEEDS_IT with LV-PRC-008 and stops its
     * case; a claim that ran out with the rest of its server (the server stopped) uses no attempt, up to
     * {@code maxWithServer} in a row.
     */
    public int releaseExpiredClaims() {
        List<PipelineJob> released = jobs.releaseExpiredClaims(STAGES,
                new PipelineJobRepository.ClaimRelease(settings.maxAttempts(), settings.maxWithServer(),
                        settings.together(), LvErrorCode.PRC_008.code()), 100);
        for (PipelineJob job : released) {
            CorrelationId correlationId = CorrelationId.generate();
            auditStatus(job, PipelineJobStatus.RUNNING, job.status(), job.lastLvCode(), job.lastDetail(),
                    correlationId);
            log.warn("PIPELINE_JOB_CLAIM_EXPIRED job={} stage={} package={} attempts={} status={} detail={}", job.id(),
                    job.stage(), job.packageId(), job.attempts(), job.status(), job.lastDetail());
            if (job.status() == PipelineJobStatus.NEEDS_IT) {
                try {
                    transactions.inNewTransaction(() -> recoveryService.exhaustStagedCase(job.packageId(),
                            job.tenantId(), job.claimExpiries(), settings.maxAttempts(), correlationId));
                } catch (RuntimeException failure) {
                    log.error("PIPELINE_CASE_STOP_FAILED package={} type={}", job.packageId(),
                            failure.getClass().getSimpleName());
                }
            }
        }
        return released.size();
    }

    /**
     * Task 0049: runs the gate of cases it was missed for (a server stopped right after a job's result was saved).
     * Waits a claim lease first, so it never races the server that is about to run it; the gate is idempotent.
     */
    public int runMissedGates() {
        List<PipelineJobRepository.CaseRef> waiting = jobs.findCasesWaitingForTheirGate(settings.claimLease(), 100);
        for (PipelineJobRepository.CaseRef ref : waiting) {
            gateSafely(ref.tenantId(), ref.packageId(), CorrelationId.generate());
        }
        return waiting.size();
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private void auditStatus(PipelineJob job, PipelineJobStatus from, PipelineJobStatus to, String code,
                             String detail, CorrelationId correlationId) {
        String text = "Pipeline job status: job=" + job.id() + ", stage=" + job.stage() + ", document="
                + job.documentId() + pagesText(job) + ", from=" + from + ", to=" + to + ", attempts=" + job.attempts()
                + ", claimToken=" + job.claimToken()
                + (code == null ? "" : ", code=" + code) + (detail == null ? "" : ", detail=" + detail);
        if (code == null && (to == PipelineJobStatus.DONE || to == PipelineJobStatus.READY)) {
            audit.recordSuccess(job.tenantId(), SYSTEM_ACTOR, AuditAction.PIPELINE_JOB_STATUS_CHANGED,
                    "DocumentPackage", job.packageId().toString(), job.packageId(), correlationId, text);
        } else {
            audit.recordFailure(job.tenantId(), SYSTEM_ACTOR, AuditAction.PIPELINE_JOB_STATUS_CHANGED,
                    "DocumentPackage", job.packageId().toString(), job.packageId(), correlationId, text);
        }
    }

    private static ProcessingStage processingStage(PipelineStage stage) {
        return switch (stage) {
            case TEXT -> ProcessingStage.TEXT_EXTRACTION;
            case FIND, VISION, CLERK -> ProcessingStage.SENSITIVE_DETECTION;
            case REDACT -> ProcessingStage.REDACTION;
            default -> ProcessingStage.DOCUMENT_PROCESSING;
        };
    }

    /** Task 0142: the storage is out: the step's transaction rolls back and its job waits for it. */
    static final class WaitForStorage extends RuntimeException {
        WaitForStorage() {
            super(StorageOutage.WAITING_FOR_STORAGE, null, false, false);
        }
    }

    /**
     * Task 0142: the job waits for the storage, using no try: due again after the probe interval, and not taken while the
     * outage lasts. Fenced by the claim number, as every result.
     */
    private Outcome waitForStorage(PipelineJob job, CorrelationId correlationId) {
        String code = storageOutage.code() != null ? storageOutage.code() : LvErrorCode.SYS_002.code();
        try {
            transactions.inNewTransaction(() -> {
                boolean saved = jobs.finish(job.id(), job.claimToken(), new PipelineJobRepository.Finish(
                        PipelineJobStatus.WAITING_RETRY, job.attempts(), storageOutage.probeEvery(), code,
                        StorageOutage.WAITING_FOR_STORAGE, false, false, false));
                if (!saved) throw new ClaimLost();
                auditStatus(job, PipelineJobStatus.RUNNING, PipelineJobStatus.WAITING_RETRY, code,
                        StorageOutage.WAITING_FOR_STORAGE, correlationId);
                return null;
            });
        } catch (ClaimLost lost) {
            return Outcome.CLAIM_LOST;
        }
        log.info("PIPELINE_JOB_WAITING_FOR_STORAGE job={} stage={} package={} lvCode={}", job.id(), job.stage(),
                job.packageId(), code);
        return Outcome.DONE;
    }

    /** Task 0116: the AI servers are down: the step's transaction rolls back and its job waits for them. */
    static final class WaitForAiServers extends RuntimeException {
        WaitForAiServers() {
            super(AiServerOutage.WAITING_FOR_AI_SERVER, null, false, false);
        }
    }

    /**
     * Task 0116: the job waits for the AI servers, using no try: due again after the probe interval, and not taken while
     * the outage lasts. Fenced by the claim number, as every result.
     */
    private Outcome waitForAiServers(PipelineJob job, CorrelationId correlationId) {
        String code = LvErrorCode.AI_001.code();
        try {
            transactions.inNewTransaction(() -> {
                boolean saved = jobs.finish(job.id(), job.claimToken(), new PipelineJobRepository.Finish(
                        PipelineJobStatus.WAITING_RETRY, job.attempts(), aiOutage.probeEvery(), code,
                        AiServerOutage.WAITING_FOR_AI_SERVER, false, false, false));
                if (!saved) throw new ClaimLost();
                auditStatus(job, PipelineJobStatus.RUNNING, PipelineJobStatus.WAITING_RETRY, code,
                        AiServerOutage.WAITING_FOR_AI_SERVER, correlationId);
                return null;
            });
        } catch (ClaimLost lost) {
            return Outcome.CLAIM_LOST;
        }
        log.info("PIPELINE_JOB_WAITING_FOR_AI_SERVER job={} stage={} package={} lvCode={}", job.id(), job.stage(),
                job.packageId(), code);
        return Outcome.DONE;
    }

    /** The claim is no longer current: the transaction rolls back and nothing of the step counts. */
    static final class ClaimLost extends RuntimeException {
        ClaimLost() {
            super("PIPELINE_JOB_CLAIM_NOT_CURRENT", null, false, false);
        }
    }

    /** A step's use case failed in a known stage (the incident records that stage, as inline). */
    /**
     * Task 0150 (D21): a database failure met inside a step. The step's transaction can no longer be used (PostgreSQL
     * 25P02 for every later statement), so nothing is recorded in it: {@link #run} rolls it back and records the
     * failure once, in a new transaction.
     */
    private static final class DatabaseFailureInStep extends RuntimeException {
        private final ProcessingStage stage;
        private final RuntimeException cause;

        DatabaseFailureInStep(ProcessingStage stage, RuntimeException cause) {
            super(cause.getClass().getSimpleName(), cause, false, false);
            this.stage = stage;
            this.cause = cause;
        }
    }

    private static final class StepFailure extends RuntimeException {
        private final ProcessingStage stage;
        private final RuntimeException cause;

        StepFailure(ProcessingStage stage, RuntimeException cause) {
            super(cause.getClass().getSimpleName(), cause, false, false);
            this.stage = stage;
            this.cause = cause;
        }
    }
    // ------------------------------------------------------------------------------------------------- task 0270

    /** Task 0270: the stages that read pages with the platform's reading (REDACT: Find's reading, 0228). */
    private static final Set<PipelineStage> READING_STAGES = EnumSet.of(PipelineStage.TEXT, PipelineStage.FIND,
            PipelineStage.VISION, PipelineStage.REDACT);
    /** Task 0270: whether the reading service is out, and since when (the reading stages wait while it is). */
    private ReadingOutage readingOutage = ReadingOutage.never();

    /** Task 0270: a reading service outage makes the work wait (see {@link ReadingOutage}). */
    public StagedProcessingService withReadingOutage(ReadingOutage outage) {
        this.readingOutage = Objects.requireNonNull(outage);
        return this;
    }

    /** Task 0270: since when the reading work waits; empty while the service works. */
    public Optional<java.time.Instant> readingWorkPausedSince() {
        return readingOutage.pausedSince();
    }

    // ------------------------------------------------------------------------------------------------- task 0297
    /** Task 0297: a busy reading service makes the job wait (see {@link ReadingBusyWait}); off = as before 0297. */
    private ReadingBusyWait readingBusy = ReadingBusyWait.off();

    public StagedProcessingService withReadingBusyWait(ReadingBusyWait busyWait) {
        this.readingBusy = Objects.requireNonNull(busyWait);
        return this;
    }

    /**
     * Task 0297: a page not read while the reading service answers (the outage check above found it up). With a wait
     * left, the step's transaction rolls back and the job waits; after the last one the failure is the document's,
     * told apart as READING_SERVICE_BUSY. Any other failure, or the switch off, is returned as it is.
     */
    private RuntimeException busyOrGaveUp(PipelineJob job, RuntimeException failure) {
        if (!readingBusy.enabled() || !ReadingOutage.outageKind(failure)) return failure;
        if (readingBusy.next(job).isPresent()) throw new WaitForBusyReading();
        log.warn("PIPELINE_JOB_READING_BUSY_GAVE_UP job={} stage={} package={} waits={} lvCode={}", job.id(), job.stage(),
                job.packageId(), ReadingBusyWait.waitsSoFar(job), LvErrorCode.PRC_012.code());
        return ReadingBusyWait.gaveUp(failure);
    }

    /** Task 0297: the reading service is busy: the step's transaction rolls back and its job waits. */
    static final class WaitForBusyReading extends RuntimeException {
        WaitForBusyReading() {
            super(ReadingBusyWait.WAITING_FOR_BUSY_READING, null, false, false);
        }
    }

    /** Task 0297: the job waits its next delay, using no try; fenced by the claim number, as every result. */
    private Outcome waitForBusyReading(PipelineJob job, CorrelationId correlationId) {
        Duration delay = readingBusy.next(job).orElseThrow();
        int wait = ReadingBusyWait.waitsSoFar(job) + 1;
        String code = LvErrorCode.PRC_005.code();
        String detail = readingBusy.detail(wait);
        try {
            transactions.inNewTransaction(() -> {
                boolean saved = jobs.finish(job.id(), job.claimToken(), new PipelineJobRepository.Finish(
                        PipelineJobStatus.WAITING_RETRY, job.attempts(), delay, code, detail, false, false, false));
                if (!saved) throw new ClaimLost();
                auditStatus(job, PipelineJobStatus.RUNNING, PipelineJobStatus.WAITING_RETRY, code, detail, correlationId);
                return null;
            });
        } catch (ClaimLost lost) {
            return Outcome.CLAIM_LOST;
        }
        log.info("PIPELINE_JOB_WAITING_FOR_BUSY_READING job={} stage={} package={} wait={} of={} delaySeconds={}", job.id(),
                job.stage(), job.packageId(), wait, readingBusy.delays().size(), delay.toSeconds());
        return Outcome.DONE;
    }

    /** Task 0270: the reading service is down: the step's transaction rolls back and its job waits for it. */
    static final class WaitForReading extends RuntimeException {
        WaitForReading() {
            super(ReadingOutage.WAITING_FOR_READING, null, false, false);
        }
    }

    /**
     * Task 0270: the job waits for the reading service, using no try: due again after the probe interval, and not taken
     * while the outage lasts. Fenced by the claim number, as every result.
     */
    private Outcome waitForReading(PipelineJob job, CorrelationId correlationId) {
        String code = LvErrorCode.PRC_005.code();
        try {
            transactions.inNewTransaction(() -> {
                boolean saved = jobs.finish(job.id(), job.claimToken(), new PipelineJobRepository.Finish(
                        PipelineJobStatus.WAITING_RETRY, job.attempts(), readingOutage.probeEvery(), code,
                        ReadingOutage.WAITING_FOR_READING, false, false, false));
                if (!saved) throw new ClaimLost();
                auditStatus(job, PipelineJobStatus.RUNNING, PipelineJobStatus.WAITING_RETRY, code,
                        ReadingOutage.WAITING_FOR_READING, correlationId);
                return null;
            });
        } catch (ClaimLost lost) {
            return Outcome.CLAIM_LOST;
        }
        log.info("PIPELINE_JOB_WAITING_FOR_READING job={} stage={} package={} lvCode={}", job.id(), job.stage(),
                job.packageId(), code);
        return Outcome.DONE;
    }
}
