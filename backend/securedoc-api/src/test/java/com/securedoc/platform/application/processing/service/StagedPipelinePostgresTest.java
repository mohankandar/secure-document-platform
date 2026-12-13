package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.pipeline.ExportJobScheduler;
import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.pipeline.PipelineMode;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.application.pipeline.StagedProcessingSettings;
import com.securedoc.platform.application.pipeline.StagedStepScope;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.port.in.ExportPackageDocumentsUseCase;
import com.securedoc.platform.application.port.in.ExtractDocumentTextUseCase;
import com.securedoc.platform.application.port.in.ProcessDerivedRoutingUseCase;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.in.StartDocumentProcessingUseCase;
import com.securedoc.platform.application.port.in.StartPackageProcessingUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ProcessingLockPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TransactionPort;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.processing.result.ProcessingWorkItem;
import com.securedoc.platform.application.processing.result.StartDocumentProcessingResult;
import com.securedoc.platform.application.processing.result.StartPackageProcessingResult;
import com.securedoc.platform.application.resilience.SelectiveRetryExecutor;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.tenant.Tenant;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaDocumentRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaFindingRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaPackageRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentPackageRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataFindingRepository;
import com.securedoc.platform.infrastructure.pipeline.JdbcPipelineJobRepository;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import com.securedoc.platform.api.testsupport.TestDatabasePool;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task 0048: the staged pipeline on real PostgreSQL, with the real job queue, the real JPA repositories, the real
 * inline gate ({@link TriggerPackageProcessingService#completePackageProcessingIfReady}) and the real LV-PRC-008 stop.
 * Only the step use cases are stand-ins; they make the same document state changes as the real ones (text read:
 * UPLOADED → EXTRACTING → DETECTING; found: → REDACTING; redacted: → PROCESSED), so what is tested is the scheduling:
 * jobs, gates, fencing and claims that run out. Its own database on the throwaway server named by
 * {@code LEXAVAULT_TEST_PG_URL}, dropped afterwards. Synthetic data only.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class StagedPipelinePostgresTest {
    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static String url;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate tx;
    private static JpaPackageRepositoryAdapter packages;
    private static JpaDocumentRepositoryAdapter documents;
    private static JpaFindingRepositoryAdapter findings;
    private static JdbcPipelineJobRepository jobs;
    private static TransactionPort transactions;
    private static Tenant tenant;

    private final List<AuditRecord> audits = new CopyOnWriteArrayList<>();
    private final List<ArtifactStorageReference> deleted = new CopyOnWriteArrayList<>();
    private final ExportJobScheduler exports = mock(ExportJobScheduler.class);
    private final PackageLifecycleService lifecycle = mock(PackageLifecycleService.class);
    private final ProcessingIncidentService incidents = mock(ProcessingIncidentService.class);
    private final ProductTelemetryService telemetry = mock(ProductTelemetryService.class);
    /** What the stand-in FIND step does besides moving the document on (a finding, a failure). */
    private Consumer<Document> onFind = document -> { };
    /** What the stand-in TEXT step does after saving its result (the fencing test takes the job away here). */
    private Consumer<Document> afterTextSaved = document -> { };
    /** Task 0049: the pages of a document, when large documents are split; 0 means one job per document. */
    private int pages = 0;
    private PageBatchSettings batchSettings = PageBatchSettings.DEFAULTS;
    /** Task 0052: one AI request may cover several pages (then Find batches share pages). */
    private boolean severalPagesPerAiRequest = true;
    private final ArtifactRepository artifacts = mock(ArtifactRepository.class);
    /** Task 0052: where a finished case is handed to export; a test may use the real queue instead of the stand-in. */
    private ExportJobScheduler scheduler = exports;
    private final List<String> batchesRun = new CopyOnWriteArrayList<>();
    /** Task 0064: the document's routed pages, and whether a page was read inside a transaction. */
    private List<Integer> visionPages = List.of();
    private final List<Boolean> readInTransaction = new CopyOnWriteArrayList<>();
    private final List<String> gathered = new CopyOnWriteArrayList<>();
    /** Runs inside a page batch's step, after its result is kept. */
    private Consumer<PageBatchCommand> inBatch = command -> { };
    private StagedProcessingService service;
    private java.util.function.Function<StagedProcessingSettings, StagedProcessingService> serviceWith;
    /** Task 0301: the document locks of the staged service, to see a retry free a lost run's lock. */
    private ProcessingLockPort locks;
    private PackageProcessingRecoveryService recovery;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_staged_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("CREATE DATABASE " + dbName);
        }
        url = adminUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + dbName + "$1");
        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            new Liquibase("db/changelog/db.changelog-master.xml", new ClassLoaderResourceAccessor(),
                    DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection)))
                    .update(new Contexts());
        }
        JpaSetup.url = url;
        context = new AnnotationConfigApplicationContext(JpaSetup.class);
        DataSource dataSource = context.getBean(DataSource.class);
        PlatformTransactionManager manager = context.getBean(PlatformTransactionManager.class);
        jdbc = new JdbcTemplate(dataSource);
        tx = new TransactionTemplate(manager);
        TransactionTemplate requiresNew = new TransactionTemplate(manager);
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transactions = new TransactionPort() {
            @Override
            public <T> T inNewTransaction(java.util.function.Supplier<T> work) {
                return requiresNew.execute(status -> work.get());
            }
        };
        documents = new JpaDocumentRepositoryAdapter(context.getBean(SpringDataDocumentRepository.class));
        packages = new JpaPackageRepositoryAdapter(context.getBean(SpringDataDocumentPackageRepository.class),
                context.getBean(SpringDataDocumentRepository.class));
        findings = new JpaFindingRepositoryAdapter(context.getBean(SpringDataFindingRepository.class));
        jobs = new JdbcPipelineJobRepository(new NamedParameterJdbcTemplate(dataSource), manager);
        tenant = Tenant.create("Staged pipeline tenant", "staged-" + UUID.randomUUID().toString().substring(0, 8));
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                tenant.id().value(), tenant.name(), tenant.slug(), now, now);
    }

    @AfterAll
    static void stop() throws Exception {
        if (context != null) context.close();
        if (dbName != null) {
            try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
                s.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
            }
        }
    }

    @BeforeEach
    void wire() {
        // One queue for the whole class: every test starts with no job left open by an earlier one.
        jdbc.update("UPDATE pipeline_jobs SET status = 'STOPPED', claim_owner = NULL, claim_until = NULL"
                + " WHERE status NOT IN ('DONE', 'STOPPED')");
        when(lifecycle.nextExportCycle(any(), any())).thenReturn(1);
        when(lifecycle.requiresFinalApproval(any(), any())).thenReturn(false);
        AuditService audit = new AuditService(audits::add);

        StartPackageProcessingUseCase startPackage = command -> tx.execute(s -> {
            DocumentPackage pkg = packages.findByIdAndTenantId(command.packageId(), command.tenantId()).orElseThrow();
            pkg.startProcessing();
            packages.save(pkg);
            List<ProcessingWorkItem> items = documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                    .map(d -> ProcessingWorkItem.of(d.id(), pkg.id(), pkg.tenantId(), d.status())).toList();
            return StartPackageProcessingResult.of(pkg.id(), pkg.status(), items);
        });
        StartDocumentProcessingUseCase startDocument = mock(StartDocumentProcessingUseCase.class);
        when(startDocument.execute(any(com.securedoc.platform.application.processing.command.StartDocumentProcessingCommand.class)))
                .thenAnswer(i -> {
                    var command = (com.securedoc.platform.application.processing.command.StartDocumentProcessingCommand) i.getArgument(0);
                    Document d = documents.findByIdAndTenantId(command.documentId(), command.tenantId()).orElseThrow();
                    d.startExtraction();
                    documents.save(d);
                    return StartDocumentProcessingResult.of(d.id(), d.packageId(), d.tenantId(), d.status(), "k", "t");
                });
        StoragePort storage = mock(StoragePort.class);
        when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString())).thenAnswer(i -> {
            ArtifactStorageReference ref = ArtifactStorageReference.local("t/p/d/EXTRACTED_TEXT/" + UUID.randomUUID());
            StagedStepScope.recordStored(ref);
            return ref;
        });
        org.mockito.Mockito.doAnswer(i -> deleted.add(i.getArgument(0))).when(storage).delete(any());
        ExtractDocumentTextUseCase extract = new ExtractDocumentTextUseCase() {
            @Override
            public com.securedoc.platform.application.extraction.result.ExtractDocumentTextResult execute(
                    com.securedoc.platform.application.extraction.command.ExtractDocumentTextCommand command) {
                storage.storeForPackage(command.tenantId(), command.packageId(), "x", null, 1, "text/plain");
                Document d = documents.findByIdAndTenantId(command.documentId(), command.tenantId()).orElseThrow();
                d.completeExtraction(java.util.stream.IntStream.rangeClosed(1, Math.max(1, pages))
                        .mapToObj(n -> Page.of(n, 612, 792)).toList());
                documents.save(d);
                afterTextSaved.accept(d);
                return null;
            }

            @Override
            public void extractBatch(PageBatchCommand command) {
                storage.storeForPackage(command.tenantId(), command.packageId(), "x", null, 1, "text/plain");
                batchesRun.add("TEXT " + command.batch().from() + "-" + command.batch().to());
                inBatch.accept(command);
            }

            @Override
            public com.securedoc.platform.application.extraction.result.ExtractDocumentTextResult completeFromBatches(
                    com.securedoc.platform.application.extraction.command.ExtractDocumentTextCommand command,
                    List<PageBatch> batches) {
                gathered.add("TEXT " + batches.stream().map(b -> b.from() + "-" + b.to()).toList());
                return execute(command);
            }
        };
        DetectSensitiveDataUseCase detect = new DetectSensitiveDataUseCase() {
            @Override
            public List<Integer> pagesForVision(
                    com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand command) {
                return visionPages;
            }

            @Override
            public com.securedoc.platform.domain.vision.VisionPageResult readVisionPage(
                    com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand command, int page) {
                readInTransaction.add(org.springframework.transaction.support.TransactionSynchronizationManager
                        .isActualTransactionActive());
                return com.securedoc.platform.domain.vision.VisionPageResult.notRead(page, null, "TEST");
            }

            @Override
            public void saveVisionPage(PageBatchCommand command,
                                       com.securedoc.platform.domain.vision.VisionPageResult result) {
                storage.storeForPackage(command.tenantId(), command.packageId(), "v", null, 1, "text/plain");
                batchesRun.add("VISION " + result.page());
                inBatch.accept(command);
            }

            @Override
            public com.securedoc.platform.application.detection.result.DetectSensitiveDataResult completeFromBatches(
                    com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand command,
                    List<PageBatch> batches, List<PageBatch> vision) {
                if (!vision.isEmpty()) gathered.add("VISION " + vision.stream().map(PageBatch::from).toList());
                return completeFromBatches(command, batches);
            }

            @Override
            public com.securedoc.platform.application.detection.result.DetectSensitiveDataResult execute(
                    com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand command) {
                Document d = documents.findByIdAndTenantId(command.documentId(), command.tenantId()).orElseThrow();
                onFind.accept(d);
                d.startRedaction();
                documents.save(d);
                return null;
            }

            @Override
            public void detectBatch(PageBatchCommand command) {
                batchesRun.add("FIND " + command.batch().from() + "-" + command.batch().to());
                inBatch.accept(command);
            }

            @Override
            public com.securedoc.platform.application.detection.result.DetectSensitiveDataResult completeFromBatches(
                    com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand command,
                    List<PageBatch> batches) {
                gathered.add("FIND " + batches.stream().map(b -> b.from() + "-" + b.to()).toList());
                return execute(command);
            }
        };
        RedactDocumentUseCase redact = command -> {
            Document d = documents.findByIdAndTenantId(command.documentId(), command.tenantId()).orElseThrow();
            if (secondCheckFinds.remove(d.id())) {
                // As the real redaction when the second check finds something: a page for a person, nothing stored.
                findings.save(Finding.create(d.tenantId(), d.id(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(1),
                        Confidence.of(0.0), DetectorSource.of("second-check", "SSN")));
                return null;
            }
            if (keepsNothing.remove(d.id())) return null; // task 0112: a run that keeps nothing and asks no one
            if (noPlaceFor.remove(d.id())) {
                // Task 0121 (from the inline test it replaces): what the redaction throws for a confirmed finding
                // without a place.
                throw new com.securedoc.platform.application.exception.TechnicalDependencyException(
                        com.securedoc.platform.application.exception.TechnicalDependency.REDACTION,
                        com.securedoc.platform.application.exception.TechnicalFailureCode.REDACTION_LOCATION_MISSING,
                        false, "Redaction location could not be determined");
            }
            d.completeProcessing();
            documents.save(d);
            // As the real redaction: the final check is audited (ids only).
            audit.recordSuccess(command.tenantId(), ActorId.generate(), AuditAction.DOCUMENT_REDACTION_VERIFIED,
                    "Document", d.id().toString(), d.packageId(), command.correlationId(), "test final check");
            return null;
        };
        TriggerPackageProcessingService inline = new TriggerPackageProcessingService(packages, documents, findings,
                artifacts, mock(ProcessingLockPort.class), lifecycle,
                audit, incidents, scheduler);
        recovery = new PackageProcessingRecoveryService(packages, lifecycle, incidents, audit, telemetry);
        StagedProcessingSettings settings = new StagedProcessingSettings(PipelineMode.STAGED, Duration.ofSeconds(30),
                3, 1, 1, 1, Duration.ofMillis(200));
        locks = mock(ProcessingLockPort.class);
        serviceWith = chosen -> new StagedProcessingService(chosen, jobs, packages, documents, locks,
                startPackage, startDocument, extract, detect, redact, lifecycle, incidents, recovery, audit,
                telemetry, inline, transactions, storage,
                new StagedProcessingService.PageBatching(t -> batchSettings,
                        d -> pages == 0 ? OptionalInt.empty() : OptionalInt.of(pages),
                        t -> severalPagesPerAiRequest));
        service = serviceWith.apply(settings);
    }

    // ------------------------------------------------------------------------------------------------- tests

    private final java.util.Set<com.securedoc.platform.domain.identity.DocumentId> secondCheckFinds =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Test
    void eachDocumentRunsTextFindRedactAndTheCaseWaitsAtEachGate() {
        DocumentPackage pkg = submittedCase(3);
        service.plan(trigger(pkg));
        assertEquals(PackageStatus.PROCESSING, status(pkg));
        assertEquals(3, count(pkg, PipelineStage.TEXT), "one TEXT job per document");

        runAll(PipelineStage.TEXT);
        assertEquals(3, count(pkg, PipelineStage.FIND), "each read document gets its FIND job");
        assertEquals(0, count(pkg, PipelineStage.REDACT));

        runOne(PipelineStage.FIND);
        runOne(PipelineStage.FIND);
        assertEquals(0, count(pkg, PipelineStage.REDACT), "the gate waits for the last document");
        runOne(PipelineStage.FIND);
        assertEquals(3, count(pkg, PipelineStage.REDACT), "all found and nothing for a person: every document Redact");
        verify(exports, never()).queueCaseExport(any(), any(), anyInt(), any());

        runOne(PipelineStage.REDACT);
        runOne(PipelineStage.REDACT);
        verify(exports, never()).queueCaseExport(any(), any(), anyInt(), any());
        runOne(PipelineStage.REDACT);
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
        documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId())
                .forEach(d -> assertEquals(DocumentStatus.PROCESSED, d.status()));
        assertTrue(jobsOf(pkg).stream().allMatch(j -> j.status() == PipelineJobStatus.DONE));
        assertEquals(3, audits.stream().filter(a -> a.action() == AuditAction.DOCUMENT_REDACTION_VERIFIED).count(),
                "the final check ran once on every redacted document");
        assertEquals(9, audits.stream().filter(a -> a.action() == AuditAction.PIPELINE_JOB_QUEUED).count());
        assertTrue(audits.stream().filter(a -> a.action() == AuditAction.PIPELINE_JOB_STATUS_CHANGED).count() >= 9,
                "every job's status change is audited");

        // The gate again (a late trigger, a second server) adds no job. The case stays PROCESSING (Ready for export)
        // while its export runs, so the gate asks again for the same run; the export queue adds nothing for a run it
        // already has (ExportJobQueue returns before queuing or auditing).
        service.gate(pkg.tenantId(), pkg.id(), CorrelationId.generate());
        verify(exports, times(2)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
        assertEquals(9, jobsOf(pkg).size());
    }

    @Test
    void aFindingForAPersonSendsTheCaseToReviewAndTheReviewersContinueQueuesRedact() {
        DocumentPackage pkg = submittedCase(2);
        List<Finding> forReview = new ArrayList<>();
        onFind = document -> {
            if (forReview.isEmpty()) {
                Finding f = Finding.create(document.tenantId(), document.id(), EntityType.SSN,
                        FindingLocation.textOnly(1, 0, 11), Confidence.of(0.5), DetectorSource.of("test"));
                tx.executeWithoutResult(s -> findings.save(f));
                forReview.add(f);
            }
        };
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        // Task 0119 (owner: one review stop per case): before the case stops for a person, each document has its
        // REDACT run: the one with a finding for a person gets the checks on a trial file, the other is redacted.
        assertEquals(PackageStatus.PROCESSING, status(pkg), "not yet: the checks run first");
        assertEquals(2, count(pkg, PipelineStage.REDACT), "each document's checks before the review");
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PENDING_REVIEW, status(pkg), "a finding for a person");
        assertEquals(1, documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .filter(d -> d.status() == DocumentStatus.PROCESSED).count(), "the other document is finished");
        verify(exports, times(0)).queueCaseExport(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any());

        Finding reviewed = findings.findByDocumentIdAndTenantId(forReview.get(0).documentId(), pkg.tenantId()).get(0);
        reviewed.confirm(ActorId.generate(), "reviewed");
        tx.executeWithoutResult(s -> findings.save(reviewed));
        service.plan(trigger(pkg));
        assertEquals(2, count(pkg, PipelineStage.REDACT), "the reviewer's continue queues every document");
        runAll(PipelineStage.REDACT);
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
    }

    // ------------------------------------------------------------------------------------------------ task 0336

    /** A finding the product would ask a person about: placed, with a reason for a person. */
    private void findingForAPerson0336() {
        onFind = document -> {
            Finding f = Finding.create(document.tenantId(), document.id(), EntityType.SSN,
                    FindingLocation.withBounds(1, 0, 11, FindingLocation.BoundingBox.of(0.1, 0.1, 0.2, 0.02)),
                    Confidence.of(0.5), DetectorSource.of("test"));
            f.applyPlacement(com.securedoc.platform.domain.finding.FindingPlacement.forPerson(
                    com.securedoc.platform.domain.finding.FindingPlacement.Reader.PDF_TEXT,
                    com.securedoc.platform.domain.finding.FindingPlacement.Method.PATTERN,
                    com.securedoc.platform.domain.finding.FindingPlacement.How.READER_WORDS, "NO_LABEL"));
            tx.executeWithoutResult(st -> findings.save(f));
        };
    }

    /** A stand-in clerk: asks nothing of a model, covers every asked finding (as our rules would with a proof). */
    private com.securedoc.platform.application.detection.clerk.ClerkJob clerk0336(List<String> calls,
                                                                                    List<Boolean> askedInTransaction) {
        return new com.securedoc.platform.application.detection.clerk.ClerkJob() {
            @Override
            public boolean hasAskedItems(com.securedoc.platform.domain.identity.TenantId tenantId,
                                         com.securedoc.platform.domain.identity.DocumentId documentId) {
                return findings.findByDocumentIdAndTenantId(documentId, tenantId).stream()
                        .anyMatch(com.securedoc.platform.application.detection.clerk.ClerkService::asked);
            }

            @Override
            public com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared ask(
                    com.securedoc.platform.domain.identity.TenantId tenantId,
                    com.securedoc.platform.domain.identity.DocumentId documentId) {
                calls.add("ask");
                askedInTransaction.add(org.springframework.transaction.support.TransactionSynchronizationManager
                        .isActualTransactionActive());
                return com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared.nothing();
            }

            @Override
            public com.securedoc.platform.application.detection.clerk.ClerkService.Counts apply(
                    com.securedoc.platform.domain.identity.TenantId tenantId,
                    com.securedoc.platform.domain.identity.DocumentId documentId,
                    com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared prepared) {
                calls.add("apply");
                int n = 0;
                for (Finding f : findings.findByDocumentIdAndTenantId(documentId, tenantId)) {
                    if (!com.securedoc.platform.application.detection.clerk.ClerkService.asked(f)) continue;
                    f.confirmAutomatically("CLERK_OWN_LABEL", "test");
                    findings.saveDecisionIfPending(f);
                    n++;
                }
                return new com.securedoc.platform.application.detection.clerk.ClerkService.Counts(n, n, 0, 0);
            }
        };
    }

    @Test
    void theClerkAsksAfterTheSearchOutsideATransactionAndTheGateWaitsForIt() {
        findingForAPerson0336();
        List<String> calls = new CopyOnWriteArrayList<>();
        List<Boolean> inTransaction = new CopyOnWriteArrayList<>();
        service.withClerk(clerk0336(calls, inTransaction));
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        assertEquals(1, count(pkg, PipelineStage.CLERK), "one CLERK job for the document with an item for a person");
        assertEquals(0, count(pkg, PipelineStage.REDACT), "the gate waits for the clerk");
        assertEquals(PackageStatus.PROCESSING, status(pkg));
        runAll(PipelineStage.CLERK);
        assertEquals(List.of("ask", "apply"), calls);
        assertEquals(List.of(false), inTransaction, "no database connection is held while the clerk is asked");
        assertEquals(1, count(pkg, PipelineStage.REDACT), "covered by the clerk: nothing left for a person");
        runAll(PipelineStage.REDACT);
        assertEquals(DocumentStatus.PROCESSED, document(pkg).status());
        Finding covered = findings.findByDocumentIdAndTenantId(document(pkg).id(), pkg.tenantId()).get(0);
        assertEquals("AUTO:CLERK_OWN_LABEL", covered.decision().decidedBy());
    }

    /**
     * Proof round 20261212-231457 (ts1w): a CLERK job belongs to one document. Before changelog 124-02 the job identity
     * index counted CLERK once per case, so a case's second CLERK job was dropped and that document's items never
     * reached the clerk.
     */
    @Test
    void everyDocumentWithAnItemForAPersonGetsItsOwnClerkJobAndTheGateWaitsForAll() {
        findingForAPerson0336();
        List<String> calls = new CopyOnWriteArrayList<>();
        service.withClerk(clerk0336(calls, new CopyOnWriteArrayList<>()));
        DocumentPackage pkg = submittedCase(3);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        assertEquals(3, count(pkg, PipelineStage.CLERK), "one CLERK job per document with an item for a person");
        assertEquals(0, count(pkg, PipelineStage.REDACT), "the gate waits for every clerk job");
        runAll(PipelineStage.CLERK);
        assertEquals(6, calls.size(), "each document asked and applied once");
        assertEquals(3, count(pkg, PipelineStage.REDACT), "all three covered by the clerk");
        for (Document d : documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId())) {
            assertTrue(findings.findByDocumentIdAndTenantId(d.id(), pkg.tenantId()).stream()
                    .allMatch(fd -> "AUTO:CLERK_OWN_LABEL".equals(fd.decision().decidedBy())), "decided by the clerk");
        }
    }

    /** A stand-in clerk with the given ask and apply (C's review 13 Dec). */
    private com.securedoc.platform.application.detection.clerk.ClerkJob clerkThat(
            java.util.function.Supplier<com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared> ask,
            Runnable apply) {
        return new com.securedoc.platform.application.detection.clerk.ClerkJob() {
            @Override
            public boolean hasAskedItems(com.securedoc.platform.domain.identity.TenantId tenantId,
                                         com.securedoc.platform.domain.identity.DocumentId documentId) {
                return findings.findByDocumentIdAndTenantId(documentId, tenantId).stream()
                        .anyMatch(com.securedoc.platform.application.detection.clerk.ClerkService::asked);
            }

            @Override
            public com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared ask(
                    com.securedoc.platform.domain.identity.TenantId tenantId,
                    com.securedoc.platform.domain.identity.DocumentId documentId) {
                return ask.get();
            }

            @Override
            public com.securedoc.platform.application.detection.clerk.ClerkService.Counts apply(
                    com.securedoc.platform.domain.identity.TenantId tenantId,
                    com.securedoc.platform.domain.identity.DocumentId documentId,
                    com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared prepared) {
                apply.run();
                return new com.securedoc.platform.application.detection.clerk.ClerkService.Counts(1, 0, 0, 1);
            }
        };
    }

    /** The case's CLERK jobs, run; then its checks; the case's one finding must still be with a person. */
    private void clerkThenReview0336(DocumentPackage pkg, String clerkDetail) {
        runAll(PipelineStage.CLERK);
        PipelineJob clerkJob = jobsOf(pkg).stream().filter(j -> j.stage() == PipelineStage.CLERK).findFirst()
                .orElseThrow();
        assertEquals(PipelineJobStatus.DONE, clerkJob.status());
        assertEquals(clerkDetail, clerkJob.lastDetail());
        assertEquals(1, count(pkg, PipelineStage.REDACT), "the gate goes on");
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PENDING_REVIEW, status(pkg), "to a person, never stopped");
        assertTrue(findings.findByDocumentIdAndTenantId(document(pkg).id(), pkg.tenantId()).stream()
                .allMatch(f -> f.status() == com.securedoc.platform.domain.finding.FindingStatus.DETECTED),
                "the items stay with a person");
    }

    private DocumentPackage caseAtTheClerk0336(com.securedoc.platform.application.detection.clerk.ClerkJob clerk) {
        findingForAPerson0336();
        service.withClerk(clerk);
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        assertEquals(1, count(pkg, PipelineStage.CLERK));
        return pkg;
    }

    @Test
    void aClerkJobLeftOpenWhenTheClerkIsSwitchedOffIsFinishedAndTheCaseGoesOn() {
        // C's review 13 Dec, item 1: queued while on, run by a service with the clerk off.
        DocumentPackage pkg = caseAtTheClerk0336(clerk0336(new CopyOnWriteArrayList<>(), new CopyOnWriteArrayList<>()));
        service.withClerk(null);
        clerkThenReview0336(pkg, "CLERK_OFF");
    }

    @Test
    void aFailingAskLeavesTheItemsWithAPersonAndTheCaseGoesToReview() {
        // C's review 13 Dec, item 4: the model down, a page not rendered, ask throws: NOT_ASKED, never stopped.
        DocumentPackage pkg = caseAtTheClerk0336(clerkThat(() -> {
            throw new IllegalStateException("page not rendered");
        }, () -> { }));
        clerkThenReview0336(pkg, "NOT_ASKED");
    }

    @Test
    void aFailureWhileTheClerkDecidesLeavesTheItemsWithAPersonAndTheCaseGoesToReview() {
        // C's review 13 Dec, item 2: anything but a database failure in apply: NOT_DECIDED, never stopped.
        DocumentPackage pkg = caseAtTheClerk0336(clerkThat(
                com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared::nothing, () -> {
                    throw new IllegalArgumentException("unexpected while deciding");
                }));
        clerkThenReview0336(pkg, "NOT_DECIDED");
        verify(incidents, never()).recordFailure(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void duringAnAiServerOutageTheClerkWaitsLikeTheOtherAiStages() {
        // C's review 13 Dec, item 5: a page not answered as an outage is, servers confirmed down: the job waits, nothing
        // goes to a person yet; back up, the clerk is asked again.
        java.util.concurrent.atomic.AtomicBoolean down = new java.util.concurrent.atomic.AtomicBoolean(true);
        service.withAiOutage(new AiServerOutage(down::get, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        try {
            DocumentPackage pkg = caseAtTheClerk0336(clerkThat(() -> {
                asked.incrementAndGet();
                return down.get()
                        ? new com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared(List.of(), Map.of(),
                        Map.of(), Map.of(1, com.securedoc.platform.application.port.out.ClerkPort.Reply
                        .notAnswered("NOT_AVAILABLE")), java.util.Set.of(), 0)
                        : com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared.nothing();
            }, () -> { }));
            PipelineJob first = service.claimNext(PipelineStage.CLERK, "server-a/CLERK-worker-1").orElseThrow();
            assertEquals(StagedProcessingService.Outcome.DONE, service.run(first));
            PipelineJob waiting = jobsOf(pkg).stream().filter(j -> j.id().equals(first.id())).findFirst().orElseThrow();
            assertEquals(PipelineJobStatus.WAITING_RETRY, waiting.status(), "it waits");
            assertEquals(AiServerOutage.WAITING_FOR_AI_SERVER, waiting.lastDetail());
            assertEquals(0, count(pkg, PipelineStage.REDACT), "no review during the outage");
            assertEquals(PackageStatus.PROCESSING, status(pkg));

            down.set(false);
            service.probeAiServers();
            runAll(PipelineStage.CLERK);
            assertEquals(2, asked.get(), "asked again once the servers are back");
            assertEquals(1, count(pkg, PipelineStage.REDACT), "then the gate goes on");
        } finally {
            service.withAiOutage(AiServerOutage.never());
        }
    }

    @Test
    void aPageNotAnsweredWhileTheServersWorkGoesToAPersonAsBefore() {
        // Item 5's other side: the probe finds the servers up (one page's time-out): no wait, the items to a person.
        service.withAiOutage(new AiServerOutage(() -> false, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        try {
            DocumentPackage pkg = caseAtTheClerk0336(clerkThat(() ->
                    new com.securedoc.platform.application.detection.clerk.ClerkStep.Prepared(List.of(), Map.of(),
                            Map.of(), Map.of(1, com.securedoc.platform.application.port.out.ClerkPort.Reply
                            .notAnswered("TIMEOUT")), java.util.Set.of(), 0), () -> { }));
            clerkThenReview0336(pkg, "ASKED_1");
        } finally {
            service.withAiOutage(AiServerOutage.never());
        }
    }

    @Test
    void withTheClerkOffOrNothingAskedThereIsNoClerkJob() {
        findingForAPerson0336();
        DocumentPackage off = submittedCase(1);
        service.plan(trigger(off));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        assertEquals(0, count(off, PipelineStage.CLERK), "switch off (no clerk): as before");
        assertEquals(1, count(off, PipelineStage.REDACT), "the checks before review, as before");

        onFind = document -> { };
        List<String> calls = new CopyOnWriteArrayList<>();
        service.withClerk(clerk0336(calls, new CopyOnWriteArrayList<>()));
        DocumentPackage nothing = submittedCase(1);
        service.plan(trigger(nothing));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        assertEquals(0, count(nothing, PipelineStage.CLERK), "nothing for a person: no CLERK job");
        assertEquals(1, count(nothing, PipelineStage.REDACT));
        assertTrue(calls.isEmpty());
    }

    // Task 0313 (a): the case gate and the business holds. Keyed fingerprints from platform-core's own test keys.
    private static final com.documentplatform.crypto.testkit.InMemoryKeyService KEYS_0313 =
            new com.documentplatform.crypto.testkit.InMemoryKeyService().createKeysOnDemand();

    private static String fingerprint0313(String digits) {
        return new com.documentplatform.crypto.fingerprint.Fingerprinter(KEYS_0313).fingerprint(
                com.documentplatform.crypto.CustomerId.fromTenantId("TEN-TEST-0313"), "test", digits).text();
    }

    /** The first document gets an SSN business hold; the second, when asked, a plain SSN of the given digits. */
    private void businessHoldCase0313(String otherDigits) {
        java.util.concurrent.atomic.AtomicInteger seen = new java.util.concurrent.atomic.AtomicInteger();
        onFind = document -> {
            int n = seen.incrementAndGet();
            if (n == 1 || otherDigits != null) {
                Finding f = Finding.create(document.tenantId(), document.id(), EntityType.SSN,
                        FindingLocation.textOnly(1, 0, 11), Confidence.of(0.5), DetectorSource.of("test"));
                f.applyValueFingerprint(n == 1 ? "B:" + fingerprint0313("900112222") : fingerprint0313(otherDigits));
                tx.executeWithoutResult(st -> findings.save(f));
            }
        };
    }

    @Test
    void task0313_aBusinessHoldWhoseDigitsAreNoOtherSsnIsLetGoAndTheCaseNeedsNoReview() {
        service.withCaseBusinessNumbers(new com.securedoc.platform.application.detection.service.CaseBusinessNumbers(findings));
        DocumentPackage pkg = submittedCase(2);
        businessHoldCase0313(null);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
        List<Finding> all = documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .flatMap(d -> findings.findByDocumentIdAndTenantId(d.id(), pkg.tenantId()).stream()).toList();
        assertEquals(1, all.size());
        assertEquals(com.securedoc.platform.domain.finding.FindingStatus.DISMISSED, all.get(0).status());
        assertTrue(all.get(0).decision().automatic(), "decided by the system");
    }

    @Test
    void task0313_theSameDigitsAsAnSsnInTheOtherDocumentKeepTheHoldForAPerson() {
        service.withCaseBusinessNumbers(new com.securedoc.platform.application.detection.service.CaseBusinessNumbers(findings));
        DocumentPackage pkg = submittedCase(2);
        businessHoldCase0313("900112222");
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PENDING_REVIEW, status(pkg), "a person decides");
    }

    @Test
    void task0313_switchedOff_aBusinessHoldGoesToAPersonAsBefore() {
        service.withCaseBusinessNumbers(null);
        DocumentPackage pkg = submittedCase(2);
        businessHoldCase0313(null);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PENDING_REVIEW, status(pkg), "as before 0313");
    }

    /** Task 0083. */
    @Test
    void aSecondCheckThatFindsSomethingSendsTheCaseToReviewAndRedactsAgainAfterIt() {
        DocumentPackage pkg = submittedCase(2);
        var documentIds = documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .map(Document::id).toList();
        secondCheckFinds.add(documentIds.get(0));
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PENDING_REVIEW, status(pkg));
        verify(exports, times(0)).queueCaseExport(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any());

        Finding page = findings.findByDocumentIdAndTenantId(documentIds.get(0), pkg.tenantId()).get(0);
        page.dismiss(ActorId.generate(), "Page reviewed by hand");
        tx.executeWithoutResult(s -> findings.save(page));
        service.plan(trigger(pkg));
        runAll(PipelineStage.REDACT);
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
    }

    private final java.util.Set<com.securedoc.platform.domain.identity.DocumentId> keepsNothing =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Set<com.securedoc.platform.domain.identity.DocumentId> noPlaceFor =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Task 0121 (replaces UnlocatedFindingCreatesIncidentTest, which ran inline): a redaction stopped by a finding
     * without a place is a Support incident of the REDACTION step with its code, the document fails, and so does the
     * case.
     */
    @Test
    void aRedactionStoppedByAFindingWithoutAPlaceIsASupportIncidentWithItsCode() {
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        Document document = documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).get(0);
        noPlaceFor.add(document.id());
        runAll(PipelineStage.REDACT);

        verify(incidents).recordFailure(eq(pkg.tenantId()), eq(pkg.id()), eq(document.id()),
                eq(com.securedoc.platform.domain.processing.ProcessingStage.REDACTION),
                org.mockito.ArgumentMatchers.argThat(e -> e instanceof com.securedoc.platform.application.exception.TechnicalDependencyException t
                        && t.failureCode() == com.securedoc.platform.application.exception.TechnicalFailureCode.REDACTION_LOCATION_MISSING),
                any(), eq("Document redaction failed"), any());
        assertEquals(DocumentStatus.FAILED, documents.findByIdAndTenantId(document.id(), pkg.tenantId()).orElseThrow().status());
        assertEquals(PackageStatus.FAILED, status(pkg));
        assertTrue(audits.stream().anyMatch(a -> a.action() == AuditAction.DOCUMENT_PROCESSING_FAILED
                && a.detail().contains("code=LV-RED-001, detail=REDACTION_LOCATION_MISSING")));
    }

    /** Task 0119: found from CI (intermittent since 0112). */
    @Test
    void twoDocumentsOfACaseFinishingAtOnceNeverStopTheCase() throws Exception {
        // The CI fault seen since 0112: the gate read a document still waiting, the other server then saved it (its job
        // and its result together), the gate read its job as finished and stopped a good case (LV-PRC-011). Here the
        // other server's step is saved exactly at the gate's read of the case's jobs.
        DocumentPackage pkg = submittedCase(2);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        PipelineJob first = service.claimNext(PipelineStage.REDACT, "server-a/redact-1").orElseThrow();
        PipelineJob second = service.claimNext(PipelineStage.REDACT, "server-b/redact-1").orElseThrow();
        StagedProcessingService serverB = service;
        JdbcPipelineJobRepository real = jobs;
        JdbcPipelineJobRepository watched = org.mockito.Mockito.spy(real);
        java.util.concurrent.atomic.AtomicBoolean armed = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.ExecutorService other = java.util.concurrent.Executors.newSingleThreadExecutor();
        List<java.util.concurrent.Future<StagedProcessingService.Outcome>> otherRun = new ArrayList<>();
        org.mockito.Mockito.doAnswer(call -> {
            boolean fromTheGate = java.util.Arrays.stream(Thread.currentThread().getStackTrace())
                    .anyMatch(frame -> frame.getMethodName().equals("decide"));
            if (fromTheGate && armed.compareAndSet(true, false)) {
                otherRun.add(other.submit(() -> serverB.run(second)));
                long until = System.currentTimeMillis() + 20_000;
                while (jobsOf(pkg).stream().noneMatch(j -> j.id().equals(second.id())
                        && j.status() == PipelineJobStatus.DONE) && System.currentTimeMillis() < until) {
                    Thread.sleep(20);
                }
            }
            return call.callRealMethod();
        }).when(watched).findByTenantIdAndPackageId(any(), any());
        StagedProcessingService serverA;
        jobs = watched;
        try {
            serverA = serviceWith.apply(new StagedProcessingSettings(PipelineMode.STAGED, Duration.ofSeconds(30), 3, 1,
                    1, 1, Duration.ofMillis(200)));
        } finally {
            jobs = real;
        }
        try {
            assertEquals(StagedProcessingService.Outcome.DONE, serverA.run(first));
            assertEquals(StagedProcessingService.Outcome.DONE, otherRun.get(0).get(30, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            other.shutdownNow();
        }
        assertFalse(armed.get(), "the other server's step was saved during the gate");
        assertEquals(PackageStatus.PROCESSING, status(pkg), "never stopped: Ready for export");
        verify(exports, org.mockito.Mockito.atLeastOnce()).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any()); // the queue keeps one
    }

    /**
     * Task 0112: the review's own path. The person checks the page the final check held; the review moves the case to
     * PROCESSING first (FocusedReviewService), then triggers it. The finished redaction runs again, with its final
     * check, and the case ends in its export. It stayed PROCESSING for ever before.
     */
    @Test
    void aPageTheFinalCheckHeldAndAPersonCheckedRunsTheRedactionAgainAndTheCaseFinishes() {
        DocumentPackage pkg = submittedCase(2);
        var documentIds = documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .map(Document::id).toList();
        secondCheckFinds.add(documentIds.get(0));
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PENDING_REVIEW, status(pkg));
        assertTrue(jobsOf(pkg).stream().anyMatch(j -> j.stage() == PipelineStage.REDACT
                && StagedProcessingService.HELD_FOR_A_PERSON.equals(j.lastDetail())), "the held run says so");

        Finding page = findings.findByDocumentIdAndTenantId(documentIds.get(0), pkg.tenantId()).get(0);
        page.dismiss(ActorId.generate(), "Page reviewed by hand");
        tx.executeWithoutResult(s -> {
            findings.save(page);
            DocumentPackage loaded = packages.findByIdAndTenantId(pkg.id(), pkg.tenantId()).orElseThrow();
            loaded.resumeProcessingAfterReview();
            packages.save(loaded);
        });
        service.plan(trigger(pkg));
        assertTrue(jobsOf(pkg).stream().anyMatch(j -> j.stage() == PipelineStage.REDACT
                && j.status() == PipelineJobStatus.READY), "the held document is redacted again");
        runAll(PipelineStage.REDACT);
        assertEquals(DocumentStatus.PROCESSED, documents.findByIdAndTenantId(documentIds.get(0), pkg.tenantId())
                .orElseThrow().status());
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
        assertEquals(2, count(pkg, PipelineStage.REDACT), "the same job ran again; nothing was added");
    }

    /** Task 0112: held again after the person's check, it goes back to Review, never to export. */
    @Test
    void heldAgainAfterThePersonsCheckTheCaseGoesBackToReview() {
        DocumentPackage pkg = submittedCase(1);
        DocumentId documentId = document(pkg).id();
        secondCheckFinds.add(documentId);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        for (int round = 0; round < 2; round++) {
            assertEquals(PackageStatus.PENDING_REVIEW, status(pkg));
            Finding page = findings.findByDocumentIdAndTenantId(documentId, pkg.tenantId()).stream()
                    .filter(f -> f.status() == com.securedoc.platform.domain.finding.FindingStatus.DETECTED)
                    .findFirst().orElseThrow();
            page.dismiss(ActorId.generate(), "Page reviewed by hand");
            if (round == 0) secondCheckFinds.add(documentId);
            tx.executeWithoutResult(s -> {
                findings.save(page);
                DocumentPackage loaded = packages.findByIdAndTenantId(pkg.id(), pkg.tenantId()).orElseThrow();
                loaded.resumeProcessingAfterReview();
                packages.save(loaded);
            });
            service.plan(trigger(pkg));
            runAll(PipelineStage.REDACT);
            if (round == 0) {
                verify(exports, times(0)).queueCaseExport(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any());
            }
        }
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
    }

    /**
     * Task 0112 guard: a case in PROCESSING whose document waits for redaction, its run finished and nothing planned,
     * stops with LV-PRC-011 (shown as Stopped) instead of staying stuck in silence. Nothing is exported.
     */
    @Test
    void aCaseWithNothingPlannedStopsWithPrc011() {
        DocumentPackage pkg = submittedCase(1);
        DocumentId documentId = document(pkg).id();
        keepsNothing.add(documentId);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.FAILED, status(pkg));
        assertTrue(audits.stream().anyMatch(a -> a.action() == AuditAction.PACKAGE_PROCESSING_RECOVERY_EXHAUSTED
                && a.detail().contains("LV-PRC-011")));
        verify(incidents).recordNothingPlanned(eq(pkg.tenantId()), eq(pkg.id()), any());
        verify(exports, times(0)).queueCaseExport(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any());
        assertEquals(Optional.empty(), service.claimNext(PipelineStage.REDACT, "server-b/redact-worker-1"));
    }

    @Test
    void anAiServerOutageMakesTheWorkWaitAndItGoesOnByItselfWhenTheServerIsBack() throws Exception {
        // Task 0116 (owner: outages wait, they never stop a case). The AI server stops mid-run.
        java.util.concurrent.atomic.AtomicBoolean down = new java.util.concurrent.atomic.AtomicBoolean(true);
        service.withAiOutage(new AiServerOutage(down::get, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        DocumentPackage pkg = submittedCase(2);
        java.util.concurrent.atomic.AtomicInteger aiCalls = new java.util.concurrent.atomic.AtomicInteger();
        onFind = document -> {
            aiCalls.incrementAndGet();
            if (down.get()) {
                throw new com.securedoc.platform.application.exception.TechnicalDependencyException(
                        com.securedoc.platform.application.exception.TechnicalDependency.AI,
                        com.securedoc.platform.application.exception.TechnicalFailureCode.AI_UNAVAILABLE, true,
                        "The AI server can't be reached");
            }
        };
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        PipelineJob first = service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1").orElseThrow();
        assertEquals(StagedProcessingService.Outcome.DONE, service.run(first));

        PipelineJob waiting = jobsOf(pkg).stream().filter(j -> j.id().equals(first.id())).findFirst().orElseThrow();
        assertEquals(PipelineJobStatus.WAITING_RETRY, waiting.status(), "it waits");
        assertEquals(AiServerOutage.WAITING_FOR_AI_SERVER, waiting.lastDetail());
        assertEquals(first.attempts(), waiting.attempts(), "no try is used");
        assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .noneMatch(d -> d.status() == DocumentStatus.FAILED), "nothing failed");
        assertEquals(PackageStatus.PROCESSING, status(pkg), "never Stopped");
        verify(incidents, never()).recordFailure(any(), any(), any(), any(), any(), any(), any(), any());
        assertTrue(service.aiWorkPausedSince().isPresent());
        assertEquals(1, jobs.countCasesWaiting(pkg.tenantId(), AiServerOutage.WAITING_FOR_AI_SERVER));
        Thread.sleep(20);
        int before = aiCalls.get();
        assertTrue(service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1").isEmpty(),
                "no AI job is taken for any case while the servers are down");
        assertEquals(before, aiCalls.get());

        down.set(false);
        service.probeAiServers();
        assertTrue(service.aiWorkPausedSince().isEmpty(), "back");
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PROCESSING, status(pkg), "Ready for export: it went on by itself");
        verify(exports, org.mockito.Mockito.atLeastOnce()).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1),
                any());
        assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .allMatch(d -> d.status() == DocumentStatus.PROCESSED));
        service.withAiOutage(AiServerOutage.never());
    }

    /** Task 0270: the Python reading did not read a page, as the OCR adapter says it with the fallback off. */
    private static RuntimeException pageNotRead() {
        return new com.securedoc.platform.application.exception.TechnicalDependencyException(
                com.securedoc.platform.application.exception.TechnicalDependency.OCR,
                com.securedoc.platform.application.exception.TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, false,
                "The reading service did not read the page");
    }

    @Test
    void task0270_aReadingServiceOutageMakesTheWorkWait_restartIsAsked_andItGoesOnByItselfWhenTheServiceIsBack()
            throws Exception {
        // Task 0270 (owner 6 Dec 23:43, "Python reader only"): no page is read the standard way; the case waits.
        java.util.concurrent.atomic.AtomicBoolean down = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicInteger restarts = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger backs = new java.util.concurrent.atomic.AtomicInteger();
        service.withReadingOutage(new ReadingOutage(down::get, java.time.Clock.systemUTC(), Duration.ofMillis(1))
                .withRestart(new ReadingOutage.Restart() {
                    @Override public void whileDown() { restarts.incrementAndGet(); }
                    @Override public void back() { backs.incrementAndGet(); }
                }));
        DocumentPackage pkg = submittedCase(2);
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        onFind = document -> {
            reads.incrementAndGet();
            if (down.get()) throw pageNotRead();
        };
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        PipelineJob first = service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1").orElseThrow();
        assertEquals(StagedProcessingService.Outcome.DONE, service.run(first));

        PipelineJob waiting = jobsOf(pkg).stream().filter(j -> j.id().equals(first.id())).findFirst().orElseThrow();
        assertEquals(PipelineJobStatus.WAITING_RETRY, waiting.status(), "it waits");
        assertEquals(ReadingOutage.WAITING_FOR_READING, waiting.lastDetail());
        assertEquals(first.attempts(), waiting.attempts(), "no try is used");
        assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .noneMatch(d -> d.status() == DocumentStatus.FAILED), "nothing failed");
        assertEquals(PackageStatus.PROCESSING, status(pkg), "never Stopped");
        verify(incidents, never()).recordFailure(any(), any(), any(), any(), any(), any(), any(), any());
        assertTrue(service.readingWorkPausedSince().isPresent());
        assertEquals(1, restarts.get(), "a restart is asked when the outage starts");
        Thread.sleep(20);
        int before = reads.get();
        for (PipelineStage stage : List.of(PipelineStage.TEXT, PipelineStage.FIND, PipelineStage.VISION, PipelineStage.REDACT)) {
            assertTrue(service.claimNext(stage, "server-a/" + stage + "-worker-1").isEmpty(),
                    "no " + stage + " job is taken for any case while the service is down");
        }
        assertEquals(before, reads.get());
        service.probeAiServers(); // the workers' maintenance probes the reading service too
        assertEquals(2, restarts.get(), "asked again while it is down (it decides itself whether to try)");

        Thread.sleep(5);
        down.set(false);
        service.probeAiServers();
        assertTrue(service.readingWorkPausedSince().isEmpty(), "back");
        assertEquals(1, backs.get());
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .allMatch(d -> d.status() == DocumentStatus.PROCESSED), "it went on by itself");
        service.withReadingOutage(ReadingOutage.never());
    }

    @Test
    void task0270_aPageNotReadWhileTheServiceAnswers_isThisDocumentsFailure_notAWait() throws Exception {
        service.withReadingOutage(new ReadingOutage(() -> false, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        DocumentPackage pkg = submittedCase(1);
        onFind = document -> {
            throw pageNotRead();
        };
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        PipelineJob first = service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1").orElseThrow();
        service.run(first);
        PipelineJob after = jobsOf(pkg).stream().filter(j -> j.id().equals(first.id())).findFirst().orElseThrow();
        org.junit.jupiter.api.Assertions.assertNotEquals(ReadingOutage.WAITING_FOR_READING, after.lastDetail(), "not a wait: the service answers");
        assertTrue(service.readingWorkPausedSince().isEmpty());
        service.withReadingOutage(ReadingOutage.never());
    }

    /** Task 0297: the FIND job of a one-document case, run again until it is no longer waiting (at most {@code runs}). */
    private PipelineJob findJobAfter(DocumentPackage pkg, UUID jobId) {
        return jobsOf(pkg).stream().filter(j -> j.id().equals(jobId)).findFirst().orElseThrow();
    }

    private PipelineJob runFindAgain(DocumentPackage pkg, UUID jobId) throws Exception {
        for (int i = 0; i < 200; i++) {
            var next = service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1");
            if (next.isPresent()) {
                assertEquals(jobId, next.get().id());
                service.run(next.get());
                return findJobAfter(pkg, jobId);
            }
            Thread.sleep(10);
        }
        throw new AssertionError("the waiting FIND job was never due again");
    }

    @Test
    void task0297_aPageNotReadWhileTheServiceAnswers_waitsWithoutATry_thenFailsClosedAsTooBusy() throws Exception {
        service.withReadingOutage(new ReadingOutage(() -> false, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        service.withReadingBusyWait(new ReadingBusyWait(true, List.of(Duration.ofMillis(1), Duration.ofMillis(1))));
        try {
            DocumentPackage pkg = submittedCase(1);
            onFind = document -> {
                throw pageNotRead();
            };
            service.plan(trigger(pkg));
            runAll(PipelineStage.TEXT);
            PipelineJob first = service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1").orElseThrow();
            assertEquals(StagedProcessingService.Outcome.DONE, service.run(first));

            PipelineJob waiting = findJobAfter(pkg, first.id());
            assertEquals(PipelineJobStatus.WAITING_RETRY, waiting.status(), "it waits");
            assertEquals("WAITING_FOR_BUSY_READING wait=1 of=2", waiting.lastDetail());
            assertEquals(first.attempts(), waiting.attempts(), "no try is used");
            assertTrue(service.readingWorkPausedSince().isEmpty(), "not an outage: other cases go on");
            assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                    .noneMatch(d -> d.status() == DocumentStatus.FAILED), "nothing failed yet");

            PipelineJob second = runFindAgain(pkg, first.id());
            assertEquals("WAITING_FOR_BUSY_READING wait=2 of=2", second.lastDetail());
            assertEquals(first.attempts(), second.attempts(), "still no try used");

            PipelineJob last = runFindAgain(pkg, first.id());
            assertEquals("LV-PRC-012", last.lastLvCode(), "after the last wait: fails closed, told apart as too busy");
            assertFalse(last.lastDetail().startsWith(ReadingBusyWait.WAITING_FOR_BUSY_READING), "no more waits");
            assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                    .anyMatch(d -> d.status() == DocumentStatus.FAILED), "the document failed, nothing went on unread");
        } finally {
            service.withReadingOutage(ReadingOutage.never());
            service.withReadingBusyWait(ReadingBusyWait.off());
        }
    }

    @Test
    void task0297_theServiceReadsAgainAfterAWait_theCaseGoesOnByItself() throws Exception {
        service.withReadingOutage(new ReadingOutage(() -> false, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        service.withReadingBusyWait(new ReadingBusyWait(true, List.of(Duration.ofMillis(1))));
        try {
            DocumentPackage pkg = submittedCase(1);
            java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean(true);
            onFind = document -> {
                if (busy.get()) throw pageNotRead();
            };
            service.plan(trigger(pkg));
            runAll(PipelineStage.TEXT);
            PipelineJob first = service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1").orElseThrow();
            service.run(first);
            assertEquals("WAITING_FOR_BUSY_READING wait=1 of=1", findJobAfter(pkg, first.id()).lastDetail());

            busy.set(false);
            PipelineJob after = runFindAgain(pkg, first.id());
            assertEquals(PipelineJobStatus.DONE, after.status(), "read on the next run: the case goes on");
            assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                    .noneMatch(d -> d.status() == DocumentStatus.FAILED));
        } finally {
            service.withReadingOutage(ReadingOutage.never());
            service.withReadingBusyWait(ReadingBusyWait.off());
        }
    }

    @Test
    void task0297_switchedOff_aPageNotReadWhileTheServiceAnswersFailsAtOnce_asBefore() throws Exception {
        service.withReadingOutage(new ReadingOutage(() -> false, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        service.withReadingBusyWait(ReadingBusyWait.of(false, "30s"));
        try {
            DocumentPackage pkg = submittedCase(1);
            onFind = document -> {
                throw pageNotRead();
            };
            service.plan(trigger(pkg));
            runAll(PipelineStage.TEXT);
            PipelineJob first = service.claimNext(PipelineStage.FIND, "server-a/FIND-worker-1").orElseThrow();
            service.run(first);
            PipelineJob after = findJobAfter(pkg, first.id());
            assertEquals("LV-PRC-005", after.lastLvCode(), "as before 0297");
            assertFalse(after.lastDetail() != null && after.lastDetail().startsWith(ReadingBusyWait.WAITING_FOR_BUSY_READING));
        } finally {
            service.withReadingOutage(ReadingOutage.never());
        }
    }

    /** Task 0142: a storage refusal as the storage adapter gives it. */
    private static RuntimeException storageRefusal(com.securedoc.platform.application.exception.TechnicalFailureCode code,
                                                   boolean retryable) {
        return new com.securedoc.platform.application.exception.TechnicalDependencyException(
                com.securedoc.platform.application.exception.TechnicalDependency.STORAGE, code, retryable,
                "Processing storage root is not writable");
    }

    /** Task 0142: storage refuses during the case's TEXT steps while {@code out} is set, then works again. */
    private DocumentPackage caseThroughAStorageOutage(java.util.concurrent.atomic.AtomicBoolean out,
                                                      com.securedoc.platform.application.exception.TechnicalFailureCode code,
                                                      String expectedLvCode) throws Exception {
        service.withStorageOutage(new StorageOutage(tenant -> !out.get(), java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        DocumentPackage pkg = submittedCase(2);
        afterTextSaved = document -> {
            if (out.get()) throw storageRefusal(code, true);
        };
        service.plan(trigger(pkg));
        PipelineJob first = service.claimNext(PipelineStage.TEXT, "server-a/TEXT-worker-1").orElseThrow();
        assertEquals(StagedProcessingService.Outcome.DONE, service.run(first));

        PipelineJob waiting = jobsOf(pkg).stream().filter(j -> j.id().equals(first.id())).findFirst().orElseThrow();
        assertEquals(PipelineJobStatus.WAITING_RETRY, waiting.status(), "it waits");
        assertEquals(StorageOutage.WAITING_FOR_STORAGE, waiting.lastDetail());
        assertEquals(expectedLvCode, waiting.lastLvCode());
        assertEquals(first.attempts(), waiting.attempts(), "no try is used");
        assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .noneMatch(d -> d.status() == DocumentStatus.FAILED), "nothing failed");
        assertEquals(PackageStatus.PROCESSING, status(pkg), "never Stopped");
        verify(incidents, never()).recordFailure(any(), any(), any(), any(), any(), any(), any(), any());
        assertTrue(service.storageWorkPausedSince().isPresent());
        assertEquals(expectedLvCode, service.storageOutageCode());
        assertEquals(1, jobs.countCasesWaiting(pkg.tenantId(), StorageOutage.WAITING_FOR_STORAGE));
        Thread.sleep(20);
        for (PipelineStage stage : List.of(PipelineStage.TEXT, PipelineStage.FIND, PipelineStage.VISION, PipelineStage.REDACT)) {
            assertTrue(service.claimNext(stage, "server-a/" + stage + "-worker-1").isEmpty(),
                    "no staged job is taken for any case while the storage is out: " + stage);
        }
        service.probeStorage();
        assertTrue(service.storageWorkPausedSince().isPresent(), "still out: the probe finds it unusable");

        out.set(false);
        Thread.sleep(5);
        service.probeStorage();
        assertTrue(service.storageWorkPausedSince().isEmpty(), "back");
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PROCESSING, status(pkg), "Ready for export: it went on by itself");
        verify(exports, org.mockito.Mockito.atLeastOnce()).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
        assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .allMatch(d -> d.status() == DocumentStatus.PROCESSED));
        return pkg;
    }

    @Test
    void aStorageOutageMakesTheWorkWaitAndItGoesOnByItselfWhenTheStorageIsBack() throws Exception {
        // Task 0142 (owner Q6: a storage outage waits and resumes, like an AI outage). The storage folder goes away mid-run.
        caseThroughAStorageOutage(new java.util.concurrent.atomic.AtomicBoolean(true),
                com.securedoc.platform.application.exception.TechnicalFailureCode.STORAGE_IO, "LV-SYS-002");
    }

    @Test
    void theSecondsAfterARestartAreAStorageWaitToo() throws Exception {
        // Task 0142: a server stopped a moment ago and still counts (LV-SYS-016, task 0125): the work waits, then goes on.
        caseThroughAStorageOutage(new java.util.concurrent.atomic.AtomicBoolean(true),
                com.securedoc.platform.application.exception.TechnicalFailureCode.STORAGE_NODES_SETTLING, "LV-SYS-016");
    }

    @Test
    void aStorageRefusalThatCannotPassStillFailsTheDocument() {
        // Task 0142: a wrong setting (not retryable) is not an outage: it fails as before, and nothing waits.
        service.withStorageOutage(new StorageOutage(tenant -> true, java.time.Clock.systemUTC(), Duration.ofMillis(1)));
        DocumentPackage pkg = submittedCase(1);
        afterTextSaved = document -> {
            throw storageRefusal(com.securedoc.platform.application.exception.TechnicalFailureCode.STORAGE_IO, false);
        };
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        assertTrue(service.storageWorkPausedSince().isEmpty(), "no outage");
        assertTrue(documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).stream()
                .allMatch(d -> d.status() == DocumentStatus.FAILED), "the document failed, as before");
        assertEquals(0, jobs.countCasesWaiting(pkg.tenantId(), StorageOutage.WAITING_FOR_STORAGE));
    }

    @Test
    void aFailingStepFailsItsDocumentAndTheGateFailsTheCaseAsInline() {
        DocumentPackage pkg = submittedCase(2);
        List<DocumentId> failOnce = new ArrayList<>();
        onFind = document -> {
            if (failOnce.isEmpty()) {
                failOnce.add(document.id());
                throw new IllegalStateException("synthetic detection failure");
            }
        };
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        assertEquals(DocumentStatus.FAILED, documents.findByIdAndTenantId(failOnce.get(0), pkg.tenantId())
                .orElseThrow().status());
        assertEquals(PackageStatus.FAILED, status(pkg), "a failed document fails the case, as inline");
        verify(incidents, times(1)).recordFailure(any(), any(), eq(failOnce.get(0)), any(), any(), any(), any(), any());
        PipelineJob failed = jobsOf(pkg).stream().filter(j -> j.stage() == PipelineStage.FIND
                && j.documentId().equals(failOnce.get(0))).findFirst().orElseThrow();
        assertEquals(PipelineJobStatus.DONE, failed.status());
        assertTrue(failed.lastLvCode() != null && failed.lastLvCode().startsWith("LV-"), "the job keeps its code");
        assertEquals(0, count(pkg, PipelineStage.REDACT));
        verify(exports, never()).queueCaseExport(any(), any(), anyInt(), any());
    }

    /** #342: a worker that lost its claim (paused, cut off) saves nothing, and its stored file is deleted. */
    @Test
    void aLateSaveFromAWorkerThatLostItsClaimIsRefusedAndNothingOfTheStepCounts() {
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        PipelineJob mine = service.claimNext(PipelineStage.TEXT, "server-a/text-worker-1").orElseThrow();
        // While this worker works, its claim runs out and another worker takes the job (a new claim number). Done from
        // another connection, as another server would.
        JdbcTemplate otherServer = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        afterTextSaved = document -> otherServer.update("UPDATE pipeline_jobs SET claim_token = claim_token + 1,"
                + " claim_owner = 'server-b/text-worker-1' WHERE id = ?", mine.id());

        assertEquals(StagedProcessingService.Outcome.CLAIM_LOST, service.run(mine));

        Document document = documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).get(0);
        assertEquals(DocumentStatus.UPLOADED, document.status(), "the step's own writes were rolled back");
        assertEquals(0, count(pkg, PipelineStage.FIND), "no next job from a refused result");
        PipelineJob now = jobs.findByTenantIdAndId(pkg.tenantId(), mine.id()).orElseThrow();
        assertEquals(PipelineJobStatus.RUNNING, now.status(), "the newer worker's claim is untouched");
        assertEquals(mine.claimToken() + 1, now.claimToken());
        assertEquals(1, deleted.size(), "the file the refused step stored is deleted");
        assertFalse(jobs.finish(mine.id(), mine.claimToken(), new com.securedoc.platform.application.port.out
                .PipelineJobRepository.Finish(PipelineJobStatus.DONE, 0, null, null, null, false, false, false)),
                "a stale claim number never saves");
    }

    /** A server stopped mid-job: the claim runs out, the job is queued again (one attempt); after 3, LV-PRC-008. */
    @Test
    void claimsThatRunOutRequeueTheJobAndAfterThreeTheCaseStopsWithPrc008() {
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        for (int attempt = 1; attempt <= 3; attempt++) {
            PipelineJob claimed = service.claimNext(PipelineStage.TEXT, "server-a/text-worker-1").orElseThrow();
            jdbc.update("UPDATE pipeline_jobs SET claim_until = clock_timestamp() - interval '1 second' WHERE id = ?",
                    claimed.id());
            assertEquals(1, service.releaseExpiredClaims());
            PipelineJob after = jobs.findByTenantIdAndId(pkg.tenantId(), claimed.id()).orElseThrow();
            assertEquals(attempt, after.attempts(), "a lost run counts as an attempt");
            assertEquals(attempt < 3 ? PipelineJobStatus.READY : PipelineJobStatus.NEEDS_IT, after.status());
        }
        assertEquals("LV-PRC-008", jobsOf(pkg).get(0).lastLvCode());
        assertEquals(PackageStatus.FAILED, status(pkg), "the case stops, as task 0023");
        assertTrue(audits.stream().anyMatch(a -> a.action() == AuditAction.PACKAGE_PROCESSING_RECOVERY_EXHAUSTED
                && a.detail().contains("LV-PRC-008")));
        assertEquals(Optional.empty(), service.claimNext(PipelineStage.TEXT, "server-b/text-worker-1"));
    }

    /**
     * Task 0301 (F2): the server stopped with two jobs running (claims of one process that ran out together). The jobs go
     * back using no attempt, three times over without stopping the case, and the retry frees the lost run's document lock.
     */
    @Test
    void claimsThatRanOutWithTheirServerUseNoAttemptAndTheRetryFreesTheDocumentLock() {
        DocumentPackage pkg = submittedCase(2);
        service.plan(trigger(pkg));
        for (int stop = 1; stop <= 3; stop++) {
            PipelineJob a = service.claimNext(PipelineStage.TEXT, "server-a/text-worker-1/p" + stop).orElseThrow();
            PipelineJob b = service.claimNext(PipelineStage.TEXT, "server-a/text-worker-2/p" + stop).orElseThrow();
            jdbc.update("UPDATE pipeline_jobs SET claim_until = clock_timestamp() - interval '1 second' WHERE id IN (?, ?)",
                    a.id(), b.id());
            assertEquals(2, service.releaseExpiredClaims());
            for (PipelineJob claimed : List.of(a, b)) {
                PipelineJob after = jobs.findByTenantIdAndId(pkg.tenantId(), claimed.id()).orElseThrow();
                assertEquals(PipelineJobStatus.READY, after.status(), "stop " + stop);
                assertEquals(0, after.attempts(), "a server that stopped costs the job no attempt");
                assertEquals("CLAIM_EXPIRED_WITH_SERVER:" + stop, after.lastDetail());
            }
        }
        assertNotEquals(PackageStatus.FAILED, status(pkg), "three server stops do not stop the case");
        PipelineJob again = service.claimNext(PipelineStage.TEXT, "server-b/text-worker-1/p9").orElseThrow();
        service.run(again);
        verify(locks).forceRelease("doc-processing:" + again.documentId().value());
        assertEquals(PipelineJobStatus.DONE, jobs.findByTenantIdAndId(pkg.tenantId(), again.id()).orElseThrow().status());
    }

    @Test
    void aStoppedCaseStopsItsRemainingJobs() {
        DocumentPackage pkg = submittedCase(2);
        service.plan(trigger(pkg));
        tx.executeWithoutResult(s -> {
            DocumentPackage loaded = packages.findByIdAndTenantId(pkg.id(), pkg.tenantId()).orElseThrow();
            loaded.cancel();
            packages.save(loaded);
        });
        runAll(PipelineStage.TEXT);
        assertTrue(jobsOf(pkg).stream().allMatch(j -> j.status() == PipelineJobStatus.STOPPED
                && "CASE_NOT_OPEN".equals(j.lastDetail())));
        documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId())
                .forEach(d -> assertEquals(DocumentStatus.UPLOADED, d.status()));
    }

    /**
     * Task 0121: staged only. A case an older version was running inline when it stopped (PROCESSING, no stage jobs,
     * a document left half read) is not lost: the half-done document starts again from the kept original and the case
     * finishes as jobs.
     */
    @Test
    void aCaseLeftByAnInlineRunIsRewoundAndFinishesAsJobs() {
        DocumentPackage pkg = submittedCase(2);
        tx.executeWithoutResult(s -> {
            DocumentPackage loaded = packages.findByIdAndTenantId(pkg.id(), pkg.tenantId()).orElseThrow();
            loaded.startProcessing();
            packages.save(loaded);
            Document first = documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).get(0);
            first.startExtraction(); // UPLOADED -> EXTRACTING, as an inline run that stopped while reading it
            documents.save(first);
        });
        assertEquals(0, jobsOf(pkg).size(), "no stage job: it was an inline run");

        service.execute(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);

        documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId())
                .forEach(d -> assertEquals(DocumentStatus.PROCESSED, d.status()));
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any()); // Ready for export
        assertTrue(audits.stream().anyMatch(a -> a.action() == AuditAction.PACKAGE_PROCESSING_RECOVERED));
    }

    /**
     * Task 0121 addendum: the race behind the intermittent CI failure (0119 fixed it in the gate), repeated in staged
     * mode with export jobs: three cases of two documents, two workers per stage finishing together, 50 runs. Every case
     * ends in exactly one export job, none is stopped, and LV-PRC-011 is never recorded.
     */
    @Test
    void fiftyRunsOfTwoDocumentsFinishingTogetherNeverStopAGoodCase() throws Exception {
        var deliveryPort = mock(com.securedoc.platform.application.port.out.DeliveryPort.class);
        when(deliveryPort.describe(any())).thenReturn(
                new com.securedoc.platform.application.port.out.DeliveryPort.DeliveryDescriptor("LOCAL_FOLDER", null, null));
        scheduler = new com.securedoc.platform.application.pipeline.ExportJobQueue(jobs, deliveryPort,
                new AuditService(audits::add), com.securedoc.platform.application.pipeline.ExportJobSettings.defaults(
                com.securedoc.platform.application.pipeline.ExportMode.JOB), java.time.Clock.systemUTC());
        wire();
        StagedProcessingService twoEach = serviceWith.apply(new StagedProcessingSettings(PipelineMode.STAGED,
                Duration.ofSeconds(30), 3, 2, 2, 2, Duration.ofMillis(100)));
        var workers = new com.securedoc.platform.api.processing.StageJobWorkers(twoEach, "test");
        workers.start();
        try {
            for (int run = 0; run < 50; run++) {
                List<DocumentPackage> cases = new ArrayList<>();
                for (int i = 0; i < 3; i++) {
                    DocumentPackage pkg = submittedCase(2);
                    twoEach.plan(trigger(pkg));
                    cases.add(pkg);
                }
                long until = System.currentTimeMillis() + 30_000;
                while (cases.stream().anyMatch(pkg -> count(pkg, PipelineStage.EXPORT) == 0)
                        && System.currentTimeMillis() < until) Thread.sleep(50);
                for (DocumentPackage pkg : cases) {
                    assertEquals(PackageStatus.PROCESSING, status(pkg), "run " + run + ": Ready for export, not stopped");
                    assertEquals(1, count(pkg, PipelineStage.EXPORT), "run " + run + ": one export job");
                }
            }
        } finally {
            workers.stop();
        }
        org.mockito.Mockito.verify(incidents, org.mockito.Mockito.never()).recordNothingPlanned(any(), any(), any());
    }

    // ------------------------------------------------------------------------------- page batches (task 0049)

    @Test
    void aLargeDocumentIsSplitIntoBatchesThatRunInParallelAndIsGatheredOnceBeforeRedact() throws Exception {
        pages = 500;
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        assertEquals(25, count(pkg, PipelineStage.TEXT), "500 pages, 20 per batch");

        runWithWorkers(PipelineStage.TEXT, 4);
        assertEquals(25, batchesRun.size());
        assertEquals(1, gathered.size(), "one gathering, by the last batch");
        assertTrue(gathered.get(0).startsWith("TEXT [1-20, 21-40,") && gathered.get(0).endsWith("481-500]"));
        assertEquals(DocumentStatus.DETECTING, document(pkg).status());
        assertEquals(28, count(pkg, PipelineStage.FIND), "2 pages shared with the next batch");
        assertEquals(0, count(pkg, PipelineStage.REDACT));

        runWithWorkers(PipelineStage.FIND, 4);
        assertEquals(2, gathered.size());
        assertTrue(gathered.get(1).startsWith("FIND [1-20, 19-38,"));
        assertEquals(DocumentStatus.REDACTING, document(pkg).status());
        assertEquals(1, count(pkg, PipelineStage.REDACT), "Redact is one job for the document");
        assertTrue(jobsOf(pkg).stream().filter(j -> j.stage() != PipelineStage.REDACT)
                .allMatch(j -> j.status() == PipelineJobStatus.DONE && j.lastDetail() == null));
        long owners = audits.stream().filter(a -> a.action() == AuditAction.PIPELINE_JOB_STATUS_CHANGED
                && a.detail().contains("pages=")).count();
        assertEquals(53, owners, "every batch's status change is audited with its pages");
        runAll(PipelineStage.REDACT);
        verify(exports, times(1)).queueCaseExport(eq(pkg.tenantId()), eq(pkg.id()), eq(1), any());
    }

    @Test
    void twoLastBatchesFinishingAtTheSameMomentGatherOnce() throws Exception {
        pages = 40;
        for (int round = 0; round < 5; round++) {
            gathered.clear();
            DocumentPackage pkg = submittedCase(1);
            service.plan(trigger(pkg));
            java.util.concurrent.CyclicBarrier both = new java.util.concurrent.CyclicBarrier(2);
            inBatch = command -> {
                try {
                    both.await(20, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            runWithWorkers(PipelineStage.TEXT, 2);
            assertEquals(1, gathered.size(), "round " + round);
            assertEquals(DocumentStatus.DETECTING, document(pkg).status());
            inBatch = command -> { };
            runAll(PipelineStage.FIND);
            runAll(PipelineStage.REDACT);
        }
    }

    @Test
    void aDocumentUpToTheBatchSizeIsOneJob() {
        pages = 20;
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        assertEquals(List.of(), batchesRun);
        assertEquals(3, jobsOf(pkg).size());
        assertTrue(jobsOf(pkg).stream().noneMatch(PipelineJob::isPageBatch));
    }

    @Test
    void aBatchWhoseClaimWasLostSavesNothingAndItsRetryGathersTheDocument() {
        pages = 40;
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runOne(PipelineStage.TEXT);
        PipelineJob last = service.claimNext(PipelineStage.TEXT, "server-a/text-worker-1").orElseThrow();
        // Another server's write: its own connection, not the step's transaction.
        inBatch = command -> {
            try (Connection other = DriverManager.getConnection(url, user, password);
                 Statement s = other.createStatement()) {
                s.execute("UPDATE pipeline_jobs SET status = 'READY', claim_token = claim_token + 1,"
                        + " claim_owner = NULL, claim_until = NULL WHERE id = '" + command.batch().jobId() + "'");
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
        };
        assertEquals(StagedProcessingService.Outcome.CLAIM_LOST, service.run(last));
        assertEquals(DocumentStatus.UPLOADED, document(pkg).status(), "the gathering of the late worker does not count");
        assertEquals(0, count(pkg, PipelineStage.FIND));
        assertFalse(deleted.isEmpty(), "the files it stored are deleted");
        inBatch = command -> { };
        runOne(PipelineStage.TEXT);
        assertEquals(DocumentStatus.DETECTING, document(pkg).status());
        assertEquals(3, count(pkg, PipelineStage.FIND), "40 pages: 1-20, 19-38, 37-40");
    }

    @Test
    void aBatchThatFailsFailsTheDocumentAndNothingIsGathered() {
        pages = 60;
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        inBatch = command -> {
            if (command.batch().from() == 21) throw new IllegalStateException("test failure");
        };
        runAll(PipelineStage.TEXT);
        assertEquals(List.of(), gathered);
        assertEquals(DocumentStatus.FAILED, document(pkg).status());
        assertEquals(PackageStatus.FAILED, status(pkg));
        assertTrue(jobsOf(pkg).stream().noneMatch(j -> j.status() == PipelineJobStatus.READY
                || j.status() == PipelineJobStatus.RUNNING));
    }

    @Test
    void aTechnicalRetryInTheSameCaseRunStartsOverAlsoWithOtherBatchSettings() {
        pages = 60;
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        inBatch = command -> {
            if (command.batch().from() == 21) throw new IllegalStateException("test failure");
        };
        runAll(PipelineStage.TEXT);
        assertEquals(PackageStatus.FAILED, status(pkg));
        tx.executeWithoutResult(s -> {
            Document d = document(pkg);
            d.prepareForTechnicalRetry();
            documents.save(d);
            DocumentPackage p = packages.findByIdAndTenantId(pkg.id(), pkg.tenantId()).orElseThrow();
            p.prepareForTechnicalRetry();
            packages.save(p);
        });
        inBatch = command -> { };
        batchSettings = new PageBatchSettings(30, 3);
        service.plan(trigger(pkg));
        assertEquals(2, count(pkg, PipelineStage.TEXT), "the retry's own batches: 1-30, 31-60");
        // Queuing again while it runs keeps the batches it was split into.
        batchSettings = new PageBatchSettings(10, 1);
        service.plan(trigger(pkg));
        assertEquals(2, count(pkg, PipelineStage.TEXT));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        assertEquals(DocumentStatus.PROCESSED, document(pkg).status());
    }

    // --------------------------------------------------------------- switching back to inline (task 0049, step 4)

    /** Task 0052: Find batches share pages only when one AI request may cover several pages. */
    @Test
    void withOnePagePerAiRequestNoPageIsInTwoFindBatches() {
        pages = 500;
        severalPagesPerAiRequest = false;
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        List<PipelineJob> find = jobsOf(pkg).stream().filter(j -> j.stage() == PipelineStage.FIND)
                .sorted(java.util.Comparator.comparingInt(PipelineJob::pageFrom)).toList();
        assertEquals(25, find.size());
        for (int i = 0; i < find.size(); i++) {
            assertEquals(i * 20 + 1, find.get(i).pageFrom());
            assertEquals(i * 20 + 20, find.get(i).pageTo());
        }
        runAll(PipelineStage.FIND);
        assertEquals(1, gathered.stream().filter(g -> g.startsWith("FIND")).count());
        runAll(PipelineStage.REDACT);
        assertEquals(DocumentStatus.PROCESSED, document(pkg).status());

        severalPagesPerAiRequest = true;
        DocumentPackage shared = submittedCase(1);
        service.plan(trigger(shared));
        runAll(PipelineStage.TEXT);
        assertEquals(28, count(shared, PipelineStage.FIND), "several pages in one request: the stored overlap of 2");
        assertEquals(2, batchSettings.overlap(), "the stored setting is as it was");
    }

    /** Task 0064: one VISION job per routed page, alongside Find; the last of both gathers the document, once. */
    @Test
    void routedPagesAreTheirOwnJobsAndTheLastSearchOrVisionJobGathersTheDocument() throws Exception {
        pages = 5;
        visionPages = List.of(2, 5);
        for (boolean visionLast : new boolean[]{true, false}) {
            gathered.clear();
            DocumentPackage pkg = submittedCase(1);
            service.plan(trigger(pkg));
            runAll(PipelineStage.TEXT);
            assertEquals(1, count(pkg, PipelineStage.FIND), "a small document is still one search job");
            assertEquals(List.of(2, 5), jobsOf(pkg).stream().filter(j -> j.stage() == PipelineStage.VISION)
                    .map(PipelineJob::pageFrom).sorted().toList());
            runAll(visionLast ? PipelineStage.FIND : PipelineStage.VISION);
            assertEquals(DocumentStatus.DETECTING, document(pkg).status(), "the other half is still open");
            assertTrue(gathered.stream().noneMatch(g -> g.startsWith("FIND")));
            assertEquals(0, count(pkg, PipelineStage.REDACT));
            runAll(visionLast ? PipelineStage.VISION : PipelineStage.FIND);
            assertEquals(1, gathered.stream().filter(g -> g.equals("FIND [1-5]")).count());
            assertEquals(1, gathered.stream().filter(g -> g.equals("VISION [2, 5]")).count());
            assertEquals(1, count(pkg, PipelineStage.REDACT), "the gate moved the case on");
            runAll(PipelineStage.REDACT);
            assertEquals(DocumentStatus.PROCESSED, document(pkg).status());
        }
        assertTrue(readInTransaction.stream().noneMatch(Boolean::booleanValue),
                "no database connection is held while the model works");
        for (int round = 0; round < 5; round++) {
            gathered.clear();
            DocumentPackage pkg = submittedCase(1);
            service.plan(trigger(pkg));
            runAll(PipelineStage.TEXT);
            runAll(PipelineStage.FIND);
            runWithWorkers(PipelineStage.VISION, 2);
            assertEquals(1, gathered.stream().filter(g -> g.startsWith("FIND")).count(), "two at the same moment");
            runAll(PipelineStage.REDACT);
        }
    }

    /** Task 0064: a worker whose VISION job was taken by another server saves nothing. */
    @Test
    void aLostVisionClaimSavesNothingAndDeletesItsFile() {
        pages = 3;
        visionPages = List.of(1);
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        inBatch = command -> jdbc.update("UPDATE pipeline_jobs SET claim_token = claim_token + 1 WHERE id = ?",
                command.batch().jobId());
        PipelineJob job = service.claimNext(PipelineStage.VISION, "late").orElseThrow();
        int deletedBefore = deleted.size();
        assertEquals(StagedProcessingService.Outcome.CLAIM_LOST, service.run(job));
        assertEquals(deletedBefore + 1, deleted.size(), "the page's result file is deleted");
        assertEquals(DocumentStatus.DETECTING, document(pkg).status());
        assertTrue(gathered.stream().noneMatch(g -> g.startsWith("VISION")) || document(pkg).status()
                == DocumentStatus.DETECTING, "nothing of it counts");
        inBatch = command -> { };
        jdbc.update("UPDATE pipeline_jobs SET status = 'READY' WHERE id = ?", job.id());
        gathered.clear();
        runAll(PipelineStage.VISION);
        assertEquals(1, gathered.stream().filter(g -> g.equals("VISION [1]")).count());
        assertEquals(1, count(pkg, PipelineStage.REDACT));
        runAll(PipelineStage.REDACT);
    }

    @Test
    void aServerThatStopsBetweenAJobsResultAndTheGateLeavesNoCaseBehind() {
        DocumentPackage pkg = submittedCase(1);
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        // As if the server stopped after FIND was saved: its gate's REDACT job never came to be.
        jdbc.update("DELETE FROM pipeline_jobs WHERE package_id = ? AND stage = 'REDACT'", pkg.id().value());
        assertEquals(0, missed(pkg), "a gate that may still run is left alone for a claim lease");
        jdbc.update("UPDATE pipeline_jobs SET updated_at = updated_at - interval '1 hour' WHERE package_id = ?",
                pkg.id().value());
        assertEquals(1, missed(pkg));
        service.runMissedGates();
        assertEquals(1, count(pkg, PipelineStage.REDACT));
        assertEquals(0, missed(pkg), "nothing is missed while a job is open");
    }

    private static long missed(DocumentPackage pkg) {
        return jobs.findCasesWaitingForTheirGate(Duration.ofSeconds(30), 1000).stream()
                .filter(c -> c.packageId().equals(pkg.id())).count();
    }

    // ----------------------------------------------------------------------------------------------- helpers

    private Document document(DocumentPackage pkg) {
        return documents.findByPackageIdAndTenantId(pkg.id(), pkg.tenantId()).get(0);
    }

    /** Several workers on one stage, as on one or two servers. */
    private void runWithWorkers(PipelineStage stage, int workers) throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(workers);
        try {
            List<java.util.concurrent.Future<?>> running = new ArrayList<>();
            for (int w = 1; w <= workers; w++) {
                String owner = "server-" + (w % 2 == 0 ? "a" : "b") + "/worker-" + w;
                running.add(pool.submit(() -> {
                    Optional<PipelineJob> job;
                    while ((job = service.claimNext(stage, owner)).isPresent()) {
                        assertEquals(StagedProcessingService.Outcome.DONE, service.run(job.get()));
                    }
                }));
            }
            for (var r : running) r.get(120, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private void runOne(PipelineStage stage) {
        PipelineJob job = service.claimNext(stage, "server-a/" + stage + "-worker-1").orElseThrow(
                () -> new AssertionError("no " + stage + " job due"));
        assertEquals(StagedProcessingService.Outcome.DONE, service.run(job));
    }

    private void runAll(PipelineStage stage) {
        Optional<PipelineJob> job;
        while ((job = service.claimNext(stage, "server-a/" + stage + "-worker-1")).isPresent()) {
            service.run(job.get());
        }
    }

    private DocumentPackage submittedCase(int documentCount) {
        DocumentPackage pkg = DocumentPackage.create(tenant.id(), PackageType.MANUAL_UPLOAD, ActorId.generate(),
                PackageMetadata.empty());
        List<Document> docs = new ArrayList<>();
        for (int i = 0; i < documentCount; i++) {
            Document d = Document.create(tenant.id(), pkg.id(), FileName.of("doc-" + i + ".pdf"), MimeType.pdf(), 64,
                    Checksum.sha256("a".repeat(64)), DocumentType.PDF);
            pkg.addDocument(d);
            docs.add(d);
        }
        pkg.submit();
        tx.executeWithoutResult(s -> {
            packages.save(pkg);
            docs.forEach(documents::save);
        });
        return pkg;
    }

    private static TriggerPackageProcessingCommand trigger(DocumentPackage pkg) {
        return TriggerPackageProcessingCommand.of(pkg.id(), pkg.tenantId(), ActorId.generate(), CorrelationId.generate());
    }

    private static PackageStatus status(DocumentPackage pkg) {
        return packages.findByIdAndTenantId(pkg.id(), pkg.tenantId()).orElseThrow().status();
    }

    private static List<PipelineJob> jobsOf(DocumentPackage pkg) {
        return jobs.findByTenantIdAndPackageId(pkg.tenantId(), pkg.id());
    }

    private static long count(DocumentPackage pkg, PipelineStage stage) {
        return jobsOf(pkg).stream().filter(j -> j.stage() == stage).count();
    }

    /** The JPA part of the application: the entities, the Spring Data repositories, one transaction manager. */
    @Configuration
    @EnableJpaRepositories(basePackageClasses = SpringDataDocumentPackageRepository.class)
    static class JpaSetup {
        static String url;

        @Bean
        DataSource dataSource() {
            return TestDatabasePool.of(url, user, password); // task 0127: reuse connections, not one per query
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPackagesToScan("com.securedoc.platform.infrastructure.persistence.entity");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of(
                    "hibernate.hbm2ddl.auto", "none",
                    "hibernate.physical_naming_strategy",
                    "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
                    "hibernate.implicit_naming_strategy",
                    "org.springframework.boot.hibernate.SpringImplicitNamingStrategy"));
            return factory;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
            return new JpaTransactionManager(entityManagerFactory);
        }
    }
}
