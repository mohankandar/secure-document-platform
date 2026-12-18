package com.securedoc.platform.api.support;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.controller.SupportIncidentController;
import com.securedoc.platform.api.security.ProductAuthorizationPolicy;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.lifecycle.command.PurgeDueRetentionCommand;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.operations.model.DashboardPage;
import com.securedoc.platform.application.operations.model.DashboardStage;
import com.securedoc.platform.application.operations.service.OperationsQueryService;
import com.securedoc.platform.application.pipeline.ExportJobScheduler;
import com.securedoc.platform.application.pipeline.PipelineMode;
import com.securedoc.platform.application.pipeline.StagedProcessingSettings;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.port.in.ExtractDocumentTextUseCase;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.in.StartDocumentProcessingUseCase;
import com.securedoc.platform.application.port.in.StartPackageProcessingUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.ProcessingFingerprintProvider;
import com.securedoc.platform.application.port.out.ProcessingLockPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TransactionPort;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.processing.result.ProcessingWorkItem;
import com.securedoc.platform.application.processing.result.StartDocumentProcessingResult;
import com.securedoc.platform.application.processing.result.StartPackageProcessingResult;
import com.securedoc.platform.application.processing.service.PackageProcessingRecoveryService;
import com.securedoc.platform.application.processing.service.StagedProcessingService;
import com.securedoc.platform.application.processing.service.TriggerPackageProcessingService;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.support.model.SupportIncidentDetail;
import com.securedoc.platform.application.support.service.SupportIncidentActionService;
import com.securedoc.platform.application.support.service.SupportIncidentQueryService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.application.technical.service.RetryTechnicalFailureService;
import com.securedoc.platform.application.technical.service.TechnicalExceptionQueryService;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.processing.ProcessingIncident;
import com.securedoc.platform.domain.processing.ProcessingIncidentStatus;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.infrastructure.operations.JpaOperationsReadAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaDocumentRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaFindingRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaPackageDashboardVisibilityAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaPackageExportRecordRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaPackageLifecycleRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaPackageRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaProcessingIncidentRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.adapter.JpaTenantLifecyclePolicyRepositoryAdapter;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentExportRecordRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentPackageRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataFindingRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataPackageExportRecordRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataPackageLifecycleRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataProcessingIncidentEventRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataProcessingIncidentRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataTenantLifecyclePolicyRepository;
import com.securedoc.platform.infrastructure.pipeline.JdbcPipelineJobRepository;
import com.securedoc.platform.infrastructure.support.JdbcSupportIncidentSearchRepository;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.HttpServletRequest;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import com.securedoc.platform.api.testsupport.TestDatabasePool;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
 * The seven operational-continuity behaviours the old screen checks proved (deleted in task 0117), as backend tests
 * (owner 2026-11-28, round 3). The old checks drove the retired screens against a running app; these drive the same
 * behaviours through the code the product runs today: the staged job queue (task 0121, staged only), the real
 * incident, lifecycle (retention and holds), support-action and report code, the Support API controller with the real
 * authorization policy, all on real PostgreSQL. Only the document steps (read, find, redact) are stand-ins that make
 * the same document state changes as the real ones, and the file erasure and export hand-off are recorded, not run.
 *
 * <ol>
 *   <li>A review after a lost worker keeps the count of lost runs (a review never gives a fresh budget).</li>
 *   <li>Lost runs used up: the case stops in technical attention (FAILED, LV-PRC-008, an open incident, a hold).</li>
 *   <li>"Reprocess after fix" gives the case a fresh budget and keeps its history.</li>
 *   <li>No investigation hold (task 0115): "Preserve for investigation" is refused; "Release hold" never keeps files longer.</li>
 *   <li>Technical-attention retention: the case leaves the dashboard, its incident closes, its history stays.</li>
 *   <li>Support dispositions (resolve without reprocess, superseded, duplicate) close the incident for good.</li>
 *   <li>Retention never changes the reports: the stopped case is still counted after its files are deleted.</li>
 * </ol>
 *
 * <p>Its own database on the throwaway server named by {@code LEXAVAULT_TEST_PG_URL}, dropped afterwards. Each test
 * uses its own entity, so counts never mix. Synthetic data only.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class OperationalContinuityPostgresTest {
    private static final int MAX_LOST_RUNS = 3;
    private static final String TENANT_IT = "TENANT_IT_ADMIN";

    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate tx;
    private static TransactionPort transactions;
    private static JpaPackageRepositoryAdapter packages;
    private static JpaDocumentRepositoryAdapter documents;
    private static JpaFindingRepositoryAdapter findings;
    private static JdbcPipelineJobRepository jobs;
    private static JpaProcessingIncidentRepositoryAdapter incidentRepository;
    private static JpaPackageLifecycleRepositoryAdapter lifecycleRepository;
    private static JpaTenantLifecyclePolicyRepositoryAdapter policyRepository;
    private static JpaPackageExportRecordRepositoryAdapter exportRecords;
    private static JpaPackageDashboardVisibilityAdapter dashboardVisibility;
    private static JdbcSupportIncidentSearchRepository supportSearch;
    private static OperationsQueryService operations;

    private final List<AuditRecord> audits = new CopyOnWriteArrayList<>();
    private final ExportJobScheduler exports = mock(ExportJobScheduler.class);
    private final ErasurePort erasure = mock(ErasurePort.class);
    private final ArtifactRepository artifacts = mock(ArtifactRepository.class);
    private final RequestContextResolver requestContext = mock(RequestContextResolver.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final ProductAuthorizationPolicy authorization = new ProductAuthorizationPolicy();
    /** Each test's own entity. */
    private TenantId tenant;
    /** The stand-in FIND step marks the first document of a case for a person when this is set. */
    private boolean findForAPerson;
    /** Task 0150: the stand-in FIND step writes a finding the database refuses (22001, value too long) when this is set. */
    private boolean findWritesTooLong;
    private PackageLifecycleService lifecycle;
    private StagedProcessingService service;
    private SupportIncidentController support;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_continuity_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("CREATE DATABASE " + dbName);
        }
        String url = adminUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + dbName + "$1");
        // As the install's schema step: platform-core's case-field tables first (the dashboard, Support and the reports
        // read them), then the app's changelog.
        org.flywaydb.core.Flyway.configure(OperationalContinuityPostgresTest.class.getClassLoader())
                .dataSource(url, user, password)
                .locations(com.documentplatform.fields.jdbc.FieldSchema.LOCATION)
                .table(com.documentplatform.fields.jdbc.FieldSchema.HISTORY_TABLE)
                .baselineOnMigrate(true).baselineVersion("0").cleanDisabled(true).createSchemas(false)
                .load().migrate();
        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            new Liquibase("db/changelog/db.changelog-master.xml", new ClassLoaderResourceAccessor(),
                    DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection)))
                    .update(new Contexts());
        }
        Setup.url = url;
        context = new AnnotationConfigApplicationContext(Setup.class);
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
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(dataSource);
        documents = new JpaDocumentRepositoryAdapter(context.getBean(SpringDataDocumentRepository.class));
        packages = new JpaPackageRepositoryAdapter(context.getBean(SpringDataDocumentPackageRepository.class),
                context.getBean(SpringDataDocumentRepository.class));
        findings = new JpaFindingRepositoryAdapter(context.getBean(SpringDataFindingRepository.class));
        jobs = new JdbcPipelineJobRepository(named, manager);
        incidentRepository = new JpaProcessingIncidentRepositoryAdapter(
                context.getBean(SpringDataProcessingIncidentRepository.class),
                context.getBean(SpringDataProcessingIncidentEventRepository.class));
        lifecycleRepository = new JpaPackageLifecycleRepositoryAdapter(
                context.getBean(SpringDataPackageLifecycleRepository.class));
        policyRepository = new JpaTenantLifecyclePolicyRepositoryAdapter(
                context.getBean(SpringDataTenantLifecyclePolicyRepository.class));
        exportRecords = new JpaPackageExportRecordRepositoryAdapter(
                context.getBean(SpringDataPackageExportRecordRepository.class),
                context.getBean(SpringDataDocumentExportRecordRepository.class));
        dashboardVisibility = new JpaPackageDashboardVisibilityAdapter(
                context.getBean(SpringDataDocumentPackageRepository.class));
        supportSearch = new JdbcSupportIncidentSearchRepository(named);
        operations = new OperationsQueryService(context.getBean(JpaOperationsReadAdapter.class));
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
        tenant = TenantId.of(UUID.randomUUID());
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                tenant.value(), "Continuity entity", "continuity-" + tenant.value().toString().substring(0, 8), now, now);

        AuditService audit = new AuditService(audits::add);
        ProductTelemetryService telemetry = ProductTelemetryService.noop();
        ProcessingIncidentService incidents = new ProcessingIncidentService(incidentRepository,
                ProcessingFingerprintProvider.empty(), telemetry);
        lifecycle = new PackageLifecycleService(policyRepository, lifecycleRepository, exportRecords, packages,
                dashboardVisibility, documents, artifacts, erasure, audit, incidents, telemetry);
        PackageProcessingRecoveryService recovery = new PackageProcessingRecoveryService(packages, lifecycle,
                incidents, audit, telemetry);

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
        when(storage.storeForPackage(any(), any(), anyString(), any(), anyLong(), anyString()))
                .thenAnswer(i -> ArtifactStorageReference.local("t/p/d/EXTRACTED_TEXT/" + UUID.randomUUID()));
        ExtractDocumentTextUseCase extract = command -> {
            Document d = documents.findByIdAndTenantId(command.documentId(), command.tenantId()).orElseThrow();
            d.completeExtraction(List.of(Page.of(1, 612, 792)));
            documents.save(d);
            return null;
        };
        DetectSensitiveDataUseCase detect = command -> {
            Document d = documents.findByIdAndTenantId(command.documentId(), command.tenantId()).orElseThrow();
            if (findWritesTooLong) {
                // As D21: a finding whose detector version is longer than the column, in the step's transaction.
                jdbc.update("INSERT INTO findings (id, tenant_id, document_id, entity_type, page_number, start_offset,"
                        + " end_offset, confidence, detector_name, detector_version, status, detected_at, updated_at,"
                        + " version) VALUES (?, ?, ?, 'SSN', 1, 0, 11, 0.9, 'ai', ?, 'DETECTED', now(), now(), 0)",
                        UUID.randomUUID(), d.tenantId().value(), d.id().value(),
                        "v".repeat(DetectorSource.MAX_VERSION_LENGTH + 1));
            }
            if (findForAPerson) {
                findForAPerson = false;
                findings.save(Finding.create(d.tenantId(), d.id(), EntityType.SSN, FindingLocation.textOnly(1, 0, 11),
                        Confidence.of(0.5), DetectorSource.of("test")));
            }
            d.startRedaction();
            documents.save(d);
            return null;
        };
        RedactDocumentUseCase redact = command -> {
            Document d = documents.findByIdAndTenantId(command.documentId(), command.tenantId()).orElseThrow();
            d.completeProcessing();
            documents.save(d);
            return null;
        };
        TriggerPackageProcessingService inline = new TriggerPackageProcessingService(packages, documents, findings,
                artifacts, mock(ProcessingLockPort.class), lifecycle, audit, incidents, exports);
        service = new StagedProcessingService(new StagedProcessingSettings(PipelineMode.STAGED, Duration.ofSeconds(30),
                MAX_LOST_RUNS, 1, 1, 1, Duration.ofMillis(200)), jobs, packages, documents,
                mock(ProcessingLockPort.class), startPackage, startDocument, extract, detect, redact, lifecycle,
                incidents, recovery, audit, telemetry, inline, transactions, storage)
                // Find and Redact as the product wires them; their own files in memory.
                .withFindAndRedact(com.securedoc.platform.application.find.MemoryFiles.findAndRedact(detect, redact,
                        findings))
                .withSearchRecords(com.securedoc.platform.application.find.MemoryFiles.searchRecords(),
                        t -> com.securedoc.platform.application.find.MemoryFiles.SEARCH_RECORD);

        // The Support API as the product wires it, with the real authorization policy; the "Reprocess after fix" redrive
        // goes to the staged pipeline as the dispatcher sends it.
        RetryTechnicalFailureService retry = new RetryTechnicalFailureService(
                new TechnicalExceptionQueryService(packages, documents, lifecycleRepository, artifacts,
                        mock(AuditQueryPort.class), incidentRepository),
                packages, documents, findings, artifacts, lifecycle, command -> service.plan(command), audit, incidents);
        SupportIncidentActionService actions = new SupportIncidentActionService(incidentRepository, lifecycle, incidents,
                retry, audit, telemetry);
        support = new SupportIncidentController(
                new SupportIncidentQueryService(supportSearch, incidentRepository, lifecycleRepository, documents),
                actions, requestContext, authorization);
        signedInAs(TENANT_IT);
        when(requestContext.resolveCorrelationId(request)).thenAnswer(i -> CorrelationId.generate());
    }

    // --------------------------------------------------------------------------------- 1. review after a lost worker

    /**
     * Old check 1 (recovery-review-preserves-attempt). A worker is lost while the case's redaction checks run; the run
     * is queued again, the case goes to a person, and the reviewer's continue queues the same job again with its count
     * of lost runs kept. The case then finishes with that count unchanged.
     */
    @Test
    void aReviewAfterALostWorkerKeepsTheCountOfLostRunsAndTheCaseFinishes() {
        PackageId pkg = caseGoesToReviewAfterOneLostRedactRun();

        PipelineJob redact = onlyJob(pkg, PipelineStage.REDACT);
        assertEquals(1, redact.claimExpiries(), "before the review: one lost run");

        reviewerContinues(pkg);
        PipelineJob queuedAgain = onlyJob(pkg, PipelineStage.REDACT);
        assertEquals(PipelineJobStatus.READY, queuedAgain.status(), "the reviewer's continue queues the job again");
        assertEquals(1, queuedAgain.claimExpiries(), "the review keeps the count of lost runs");

        runAll(PipelineStage.REDACT);
        assertEquals(1, onlyJob(pkg, PipelineStage.REDACT).claimExpiries(), "at the end: still one lost run");
        verify(exports, times(1)).queueCaseExport(eq(tenant), eq(pkg), eq(1), any());
        assertTrue(incidentRepository.findRecentByPackageIdAndTenantId(pkg, tenant, 20).isEmpty(),
                "a recovered case has no incident");
    }

    /** Old check 1, the other side: the review gave no fresh budget, so two more lost runs (three in all) stop it. */
    @Test
    void aReviewGivesNoFreshBudgetSoTheThirdLostRunStopsTheCase() {
        PackageId pkg = caseGoesToReviewAfterOneLostRedactRun();
        reviewerContinues(pkg);

        loseClaim(pkg, PipelineStage.REDACT);
        assertEquals(PipelineJobStatus.READY, onlyJob(pkg, PipelineStage.REDACT).status(), "two lost runs: queued again");
        loseClaim(pkg, PipelineStage.REDACT);

        PipelineJob stopped = onlyJob(pkg, PipelineStage.REDACT);
        assertEquals(PipelineJobStatus.NEEDS_IT, stopped.status());
        assertEquals(MAX_LOST_RUNS, stopped.claimExpiries(), "one before the review and two after it");
        assertEquals(PackageStatus.FAILED, status(pkg), "stopped after the review, not given a new budget");
        verify(exports, never()).queueCaseExport(any(), any(), anyInt(), any());
    }

    // ------------------------------------------------------------------------- 2. recovery used up: technical attention

    /** Old check 2 (recovery-exhaustion-technical-attention). */
    @Test
    void lostRunsUsedUpStopTheCaseInTechnicalAttentionWithAnOpenIncidentAndAHold() {
        PackageId pkg = stoppedCase();

        assertEquals(PackageStatus.FAILED, status(pkg));
        PipelineJob text = onlyJob(pkg, PipelineStage.TEXT);
        assertEquals(PipelineJobStatus.NEEDS_IT, text.status());
        assertEquals("LV-PRC-008", text.lastLvCode());
        assertEquals(Optional.empty(), service.claimNext(PipelineStage.TEXT, "server-b/text-worker-1"),
                "no fourth run");

        ProcessingIncident incident = incidentOf(pkg);
        assertEquals(ProcessingIncidentStatus.OPEN, incident.status());
        assertEquals("PROCESSING_RECOVERY_EXHAUSTED", incident.reasonCode());
        assertEquals(MAX_LOST_RUNS, incident.attempts());
        assertFalse(incident.retryable(), "never retried by itself");

        assertTrue(lifecycleRepository.findByPackageIdAndTenantId(pkg, tenant).flatMap(l -> l.technicalHoldUntil()).isEmpty(),
                "task 0141 (owner Q2): a stopped case has no deletion time; it waits for IT");
        assertTrue(audits.stream().anyMatch(a -> a.action() == AuditAction.PACKAGE_PROCESSING_RECOVERY_EXHAUSTED
                && a.detail().contains("LV-PRC-008")));

        // What IT sees: the case under Technical attention on the dashboard, the incident in Support with its reason.
        DashboardPage attention = dashboard(DashboardStage.TECHNICAL_ATTENTION);
        assertEquals(1, attention.overview().technicalAttention());
        assertTrue(attention.items().stream().anyMatch(item -> item.packageId().equals(pkg.value())));
        SupportIncidentDetail detail = supportDetail(incident);
        assertEquals("PROCESSING_RECOVERY_EXHAUSTED", detail.reasonCode());
        assertEquals("LV-PRC-008", detail.lvCode());
        assertEquals("FAILED", detail.packageStatus());
        assertTrue(eventTypes(detail).contains("PROCESSING_RECOVERY_EXHAUSTED"));
    }

    // ----------------------------------------------------------------------- 3. reprocess after fix: a fresh budget

    /** Old check 3 (reprocess-after-fix-fresh-budget). */
    @Test
    void reprocessAfterFixStartsAFreshBudgetAndKeepsTheHistory() {
        PackageId pkg = stoppedCase();
        ProcessingIncident incident = incidentOf(pkg);

        var accepted = support.action(incident.id(), null, action("REPROCESS"), request);
        assertEquals(202, accepted.getStatusCode().value());
        assertEquals("ACCEPTED", accepted.getBody().status());

        assertEquals(PackageStatus.PROCESSING, status(pkg), "redriven");
        PipelineJob fresh = onlyJob(pkg, PipelineStage.TEXT);
        assertEquals(PipelineJobStatus.READY, fresh.status());
        assertEquals(0, fresh.claimExpiries(), "a fresh budget: no lost run counted");
        assertEquals(0, fresh.attempts());

        // One lost run of the new budget is only a retry (the old budget would have stopped the case at once).
        loseClaim(pkg, PipelineStage.TEXT);
        assertEquals(PipelineJobStatus.READY, onlyJob(pkg, PipelineStage.TEXT).status());
        assertEquals(PackageStatus.PROCESSING, status(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        runAll(PipelineStage.REDACT);
        verify(exports, times(1)).queueCaseExport(eq(tenant), eq(pkg), eq(1), any());

        ProcessingIncident after = incidentRepository.findByIdAndTenantId(incident.id(), tenant).orElseThrow();
        assertEquals(ProcessingIncidentStatus.RETRY_SCHEDULED, after.status());
        List<String> history = eventTypes(supportDetail(after));
        assertTrue(history.contains("PROCESSING_RECOVERY_EXHAUSTED"), "the failure stays in the history");
        assertTrue(history.contains("RETRY_SCHEDULED"));
        assertTrue(audits.stream().anyMatch(a -> a.action() == AuditAction.PACKAGE_TECHNICAL_RETRY_REQUESTED));
        assertTrue(audits.stream().anyMatch(a -> a.action() == AuditAction.SUPPORT_INCIDENT_ACTION_RECORDED
                && a.detail().contains("action=REPROCESS")));
    }

    // --------------------------------------------------------------------------- 4. preserve and release the hold

    /**
     * Old check 4 (preserve-release-hold), changed by task 0115 and again by task 0141 (owner Q2): a stopped case has no
     * deletion time, so there is nothing to keep longer or release. Both actions are unknown now and change nothing, and
     * the case is not deleted however long it waits.
     */
    @Test
    void aStoppedCaseIsKeptUntilItActsAndHasNoHoldToKeepOrRelease() {
        PackageId pkg = stoppedCase();
        ProcessingIncident incident = incidentOf(pkg);

        for (String gone : List.of("PRESERVE_FOR_INVESTIGATION", "RELEASE_HOLD")) {
            assertThrows(ValidationException.class, () -> support.action(incident.id(), null,
                    new SupportIncidentController.IncidentActionRequest(gone, 7, null), request), gone);
        }
        assertEquals(ProcessingIncidentStatus.OPEN,
                incidentRepository.findByIdAndTenantId(incident.id(), tenant).orElseThrow().status());
        assertTrue(audits.stream().noneMatch(a -> a.action() == AuditAction.RETENTION_HOLD_EXTENDED
                || a.action() == AuditAction.RETENTION_HOLD_RELEASED));

        var result = tx.execute(st -> lifecycle.execute(new PurgeDueRetentionCommand(Instant.now().plus(30, ChronoUnit.DAYS),
                500, ActorId.of(new UUID(0L, 0L)), CorrelationId.generate())));
        assertEquals(0, result.packagesFullyPurged(), "not deleted 30 days later");
        assertEquals(PackageStatus.FAILED, status(pkg));
        assertTrue(dashboardHas(pkg), "still under Technical attention");
    }

    /** Task 0297 (4): the real store finds the cases stopped as too busy since a time; the count takes only those. */
    @Test
    void task0297_casesStoppedAsTooBusySinceATimeAreFoundInTheRealStore() {
        PackageId busy = stoppedCase();
        PackageId other = stoppedCase();
        Instant since = Instant.now().minusSeconds(5);
        incidentRepository.save(ProcessingIncident.open(tenant, busy, null,
                com.securedoc.platform.domain.processing.ProcessingStage.OCR, "OCR", "DEPENDENCY", "READING_SERVICE_BUSY",
                true, 1, CorrelationId.generate(), "A page was not read in time", Map.of(), Map.of(), Instant.now()));

        var found = incidentRepository.findByReasonCodeSince(tenant, "READING_SERVICE_BUSY", since, 1001);
        assertEquals(List.of(busy), found.stream().map(ProcessingIncident::packageId).toList());
        assertTrue(incidentRepository.findByReasonCodeSince(tenant, "READING_SERVICE_BUSY", Instant.now().plusSeconds(60), 1001)
                .isEmpty(), "nothing after the time");
        assertTrue(incidentRepository.findByReasonCodeSince(TenantId.of(UUID.randomUUID()), "READING_SERVICE_BUSY", since, 1001)
                .isEmpty(), "never another entity's");

        var service = new com.securedoc.platform.application.technical.service.ReadingBusyRetryService(incidentRepository,
                packages, command -> { throw new AssertionError("counting retries nothing"); },
                new com.securedoc.platform.application.service.AuditService(audits::add), java.time.Clock.systemUTC());
        var preview = service.preview(tenant, since);
        assertEquals(List.of(busy), preview.cases(), "only the case stopped last as too busy; not " + other);
    }

    // ------------------------------------------------------------- 5. technical-attention retention keeps the history

    /** Old check 5 (technical-attention-retention-history); task 0141: the deletion time starts when Support closes the case. */
    @Test
    void sevenDaysAfterSupportClosesItTheCaseLeavesTheDashboardAndItsHistoryStays() {
        PackageId pkg = stoppedCase();
        ProcessingIncident incident = incidentOf(pkg);
        assertTrue(dashboardHas(pkg));

        holdRunsOutAndRetentionRuns(pkg);

        assertFalse(dashboardHas(pkg), "gone from the dashboard");
        assertEquals(0, dashboard(DashboardStage.ALL).overview().technicalAttention());
        assertNotNull(lifecycleRepository.findByPackageIdAndTenantId(pkg, tenant).orElseThrow().purgedAt().orElse(null));
        verify(erasure).eraseCaseFiles(eq(tenant), eq(pkg), any());
        assertEquals(PackageStatus.FAILED, status(pkg), "the case record stays");

        ProcessingIncident closed = incidentRepository.findByIdAndTenantId(incident.id(), tenant).orElseThrow();
        assertEquals(ProcessingIncidentStatus.RESOLVED, closed.status(), "closed by Support");
        SupportIncidentDetail detail = supportDetail(closed);
        assertEquals("PROCESSING_RECOVERY_EXHAUSTED", detail.reasonCode(), "still found in Support with its reason");
        assertTrue(eventTypes(detail).containsAll(List.of("PROCESSING_RECOVERY_EXHAUSTED", "RESOLVED_NO_REPROCESS")),
                eventTypes(detail).toString());
        assertThrows(ValidationException.class, () -> support.action(incident.id(), null, action("REPROCESS"), request),
                "a closed incident offers no action");
    }

    // ----------------------------------------------------------------------------- 6. support incident dispositions

    /** Old check 6 (support-incident-disposition), one stopped case per disposition. */
    @ParameterizedTest
    @ValueSource(strings = {"RESOLVE_NO_REPROCESS", "SUPERSEDED", "DUPLICATE"})
    void aDispositionResolvesTheIncidentForGoodAndTheCaseStaysStopped(String disposition) {
        PackageId pkg = stoppedCase();
        ProcessingIncident incident = incidentOf(pkg);

        var accepted = support.action(incident.id(), null, action(disposition), request);
        assertEquals("ACCEPTED", accepted.getBody().status());

        ProcessingIncident resolved = incidentRepository.findByIdAndTenantId(incident.id(), tenant).orElseThrow();
        assertEquals(ProcessingIncidentStatus.RESOLVED, resolved.status());
        assertNotNull(resolved.resolvedAt());
        String expectedOutcome = "RESOLVE_NO_REPROCESS".equals(disposition) ? "RESOLVED_NO_REPROCESS" : disposition;
        assertEquals(expectedOutcome, resolved.businessOutcome());
        SupportIncidentDetail detail = supportDetail(resolved);
        assertEquals("RESOLVED", detail.status());
        assertTrue(eventTypes(detail).contains("RESOLVE_NO_REPROCESS".equals(disposition)
                ? "RESOLVED_NO_REPROCESS" : "SUPERSEDED"), eventTypes(detail).toString());
        assertEquals("PROCESSING_RECOVERY_EXHAUSTED", detail.reasonCode(), "the reason stays");

        assertEquals(PackageStatus.FAILED, status(pkg), "no reprocess");
        assertTrue(jobs.findByTenantIdAndPackageId(tenant, pkg).stream().noneMatch(j -> j.status() == PipelineJobStatus.READY));
        // Task 0154 (was 7 days in 0141): deleted after the entity's keep setting for originals, counted from Support's close.
        int keep = policyRepository.findByTenantId(tenant).orElseGet(() -> TenantLifecyclePolicy.defaults(tenant))
                .originalRetentionHours();
        assertWithinAMinute(Instant.now().plus(keep, ChronoUnit.HOURS), holdUntil(pkg));
        assertThrows(ValidationException.class, () -> support.action(incident.id(), null, action("REPROCESS"), request),
                "a resolved incident is history: no more actions");
    }

    // ------------------------------------------------------------------------ 7. retention in the reporting history

    /** Old check 7 (retention-reporting-history). */
    @Test
    void retentionLeavesTheReportsUnchangedWhileTheDashboardCountDrops() {
        PackageId pkg = stoppedCase();
        Instant from = Instant.now().minus(1, ChronoUnit.DAYS);
        Instant to = Instant.now().plus(1, ChronoUnit.DAYS);
        long reportedBefore = technicalAttentionReported(from, to);
        assertEquals(1, reportedBefore);
        assertEquals(1, dashboard(DashboardStage.ALL).overview().technicalAttention());

        holdRunsOutAndRetentionRuns(pkg);

        assertEquals(0, dashboard(DashboardStage.ALL).overview().technicalAttention(), "the dashboard count drops");
        assertEquals(reportedBefore, technicalAttentionReported(from, to), "the report still counts the stopped case");
    }

    /** Task 0154 (owner 30 Nov 2026): the report's "Waiting for IT" counts a stopped case until Support closes it. */
    @Test
    void theReportCountsAStoppedCaseAsWaitingForItUntilSupportClosesIt() {
        Instant from = Instant.now().minus(1, ChronoUnit.DAYS);
        Instant to = Instant.now().plus(1, ChronoUnit.DAYS);
        long before = operations.execute(principal(), from, to, "ALL", "ALL").processing().waitingForIt();
        PackageId pkg = stoppedCase();
        var stopped = operations.execute(principal(), from, to, "ALL", "ALL").processing();
        assertEquals(before + 1, stopped.waitingForIt(), "the stopped case waits for IT");
        assertTrue(stopped.waitingForItOldestHours() >= 0);
        assertNull(stopped.waitingScans(), "the scanner's count is not known here: not shown as 0");
        // Task 0154: scans reported by a bridge are added to the line, with their own oldest wait.
        JpaOperationsReadAdapter adapter = context.getBean(JpaOperationsReadAdapter.class);
        adapter.scans(entity -> java.util.Optional.of(new com.securedoc.platform.application.port.out.ScanAttentionPort.Waiting(
                3, Instant.now().minus(2, ChronoUnit.HOURS))));
        try {
            var withScans = operations.execute(principal(), from, to, "ALL", "ALL").processing();
            assertEquals(3L, withScans.waitingScans());
            assertTrue(withScans.waitingScansOldestHours() >= 1.9 && withScans.waitingScansOldestHours() <= 2.1);
            assertEquals(stopped.waitingForIt(), withScans.waitingForIt(), "scans are not cases");
        } finally {
            adapter.scans(com.securedoc.platform.application.port.out.ScanAttentionPort.NOT_KNOWN);
        }
        support.action(incidentOf(pkg).id(), null, action("RESOLVE_NO_REPROCESS"), request);
        assertEquals(before, operations.execute(principal(), from, to, "ALL", "ALL").processing().waitingForIt(),
                "closed by Support: its deletion time runs, it waits for nobody");
        // Its keep time runs out: deleted, so no other test finds a closed case due for deletion.
        tx.execute(st -> lifecycle.execute(new PurgeDueRetentionCommand(Instant.now().plus(8, ChronoUnit.DAYS),
                500, ActorId.of(new UUID(0L, 0L)), CorrelationId.generate())));
    }

    // ------------------------------------------------------------- task 0150: a write the database refused

    /**
     * Task 0150 (D21): the FIND step's write is refused by the database (22001). The step's transaction can no longer be
     * used, so the incident is written once, in a new transaction: exactly one incident, visible in Support, naming the
     * database and LV-SYS-017, not retried automatically, and no PROCESSING_INCIDENT_SAVE_FAILED line. Before the fix
     * the first incident write ran in the aborted transaction (SAVE_FAILED) and the incident said UNKNOWN.
     */
    @Test
    void aWriteTheDatabaseRefusesIsOneIncidentInSupportWithItsCodeAndNoFailedIncidentSave() {
        ch.qos.logback.classic.Logger incidentLog = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
                ProcessingIncidentService.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> lines =
                new ch.qos.logback.core.read.ListAppender<>();
        lines.start();
        incidentLog.addAppender(lines);
        try {
            PackageId pkg = submittedCase();
            service.plan(trigger(pkg));
            runAll(PipelineStage.TEXT);
            findWritesTooLong = true;
            runAll(PipelineStage.FIND);
            findWritesTooLong = false;

            assertEquals(PackageStatus.FAILED, status(pkg), "the case stops");
            assertEquals("LV-SYS-017", onlyJob(pkg, PipelineStage.FIND).lastLvCode());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM findings WHERE tenant_id = ?", Integer.class,
                    tenant.value()), "nothing of the step was kept");

            ProcessingIncident incident = incidentOf(pkg);
            assertEquals("DATABASE", incident.component());
            assertEquals("DATABASE_WRITE_REFUSED", incident.reasonCode());
            assertNotEquals(com.securedoc.platform.domain.processing.ProcessingStage.UNKNOWN, incident.stage(),
                    "the stage is named");
            assertFalse(incident.retryable(), "not retried automatically: it would fail the same way");

            SupportIncidentDetail detail = supportDetail(incident);
            assertEquals("LV-SYS-017", detail.lvCode());
            assertEquals("DATABASE", detail.component());
            assertFalse(detail.retryable());
            assertTrue(lines.list.stream().noneMatch(e -> e.getFormattedMessage().contains("PROCESSING_INCIDENT_SAVE_FAILED")
                            || e.getFormattedMessage().contains("SAVE_FAILED")),
                    "the incident was not first tried in the aborted transaction");
        } finally {
            findWritesTooLong = false;
            incidentLog.detachAppender(lines);
        }
    }

    // ------------------------------------------------------------- task 0152: CASE_FINISHED

    /**
     * Task 0152: when a case leaves processing the staged service writes one CASE_FINISHED line: Review with its reasons
     * as codes; Stopped with its LV code. Counts and times only: no file name.
     */
    @Test
    void aCaseLeavingProcessingWritesOneCaseFinishedLine() {
        ch.qos.logback.classic.Logger staged = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
                StagedProcessingService.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> lines =
                new ch.qos.logback.core.read.ListAppender<>();
        lines.start();
        staged.addAppender(lines);
        try {
            PackageId toReview = submittedCase();
            service.plan(trigger(toReview));
            runAll(PipelineStage.TEXT);
            findForAPerson = true;
            runAll(PipelineStage.FIND);
            runAll(PipelineStage.REDACT);
            assertEquals(PackageStatus.PENDING_REVIEW, status(toReview));

            PackageId toStop = submittedCase();
            service.plan(trigger(toStop));
            runAll(PipelineStage.TEXT);
            findWritesTooLong = true;
            runAll(PipelineStage.FIND);
            findWritesTooLong = false;
            assertEquals(PackageStatus.FAILED, status(toStop));

            List<String> finished = lines.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                    .filter(l -> l.startsWith("CASE_FINISHED")).toList();
            String review = finished.stream().filter(l -> l.contains("case=" + toReview.value())).findFirst().orElseThrow();
            assertTrue(review.contains(" outcome=REVIEW documents=1 pages=1 time=TEXT:wait="), review);
            assertTrue(review.contains("FIND:wait=") && review.endsWith(" reasons=LOW_CONFIDENCE:SSN"), review);
            String stopped = finished.stream().filter(l -> l.contains("case=" + toStop.value())).findFirst().orElseThrow();
            assertTrue(stopped.contains(" outcome=STOPPED documents=1 ") && stopped.contains(" code=LV-SYS-017 ref="), stopped);
            assertEquals(2, finished.size(), "one line per case: " + finished);
            assertTrue(finished.stream().noneMatch(l -> l.contains("doc-1.pdf")), "no file name");
        } finally {
            findForAPerson = false;
            findWritesTooLong = false;
            staged.detachAppender(lines);
        }
    }

    // ----------------------------------------------------------------------------------------------- helpers

    /** A one-document case whose redaction checks lose their worker once, then wait for a person. */
    private PackageId caseGoesToReviewAfterOneLostRedactRun() {
        PackageId pkg = submittedCase();
        findForAPerson = true;
        service.plan(trigger(pkg));
        runAll(PipelineStage.TEXT);
        runAll(PipelineStage.FIND);
        loseClaim(pkg, PipelineStage.REDACT);
        assertEquals(PipelineJobStatus.READY, onlyJob(pkg, PipelineStage.REDACT).status(), "a lost run is queued again");
        runAll(PipelineStage.REDACT);
        assertEquals(PackageStatus.PENDING_REVIEW, status(pkg), "a finding for a person");
        return pkg;
    }

    /** The reviewer confirms the finding and continues, as the review screen does. */
    private void reviewerContinues(PackageId pkg) {
        Document document = documents.findByPackageIdAndTenantId(pkg, tenant).get(0);
        Finding finding = findings.findByDocumentIdAndTenantId(document.id(), tenant).get(0);
        finding.confirm(ActorId.generate(), "reviewed");
        tx.executeWithoutResult(s -> findings.save(finding));
        service.plan(trigger(pkg));
    }

    /** A one-document case stopped by three lost runs of its TEXT job (a server stopping mid-job three times). */
    private PackageId stoppedCase() {
        PackageId pkg = submittedCase();
        service.plan(trigger(pkg));
        for (int lost = 1; lost <= MAX_LOST_RUNS; lost++) loseClaim(pkg, PipelineStage.TEXT);
        assertEquals(PackageStatus.FAILED, status(pkg));
        return pkg;
    }

    /** A worker takes the stage's job and is lost: its claim runs out and the release puts the job back (or stops it). */
    private void loseClaim(PackageId pkg, PipelineStage stage) {
        PipelineJob claimed = service.claimNext(stage, "server-a/" + stage + "-worker-1")
                .orElseThrow(() -> new AssertionError("no " + stage + " job due"));
        assertEquals(pkg, claimed.packageId());
        jdbc.update("UPDATE pipeline_jobs SET claim_until = clock_timestamp() - interval '1 second' WHERE id = ?",
                claimed.id());
        assertEquals(1, service.releaseExpiredClaims());
    }

    /**
     * Task 0141: Support closes the case (its deletion time starts), the deletion time is moved into the past, then the
     * real retention run.
     */
    private void holdRunsOutAndRetentionRuns(PackageId pkg) {
        support.action(incidentOf(pkg).id(), null, action("RESOLVE_NO_REPROCESS"), request);
        jdbc.update("UPDATE package_lifecycles SET technical_hold_until = clock_timestamp() - interval '1 minute'"
                + " WHERE package_id = ?", pkg.value());
        var result = tx.execute(s -> lifecycle.execute(new PurgeDueRetentionCommand(Instant.now(), 500,
                ActorId.of(new UUID(0L, 0L)), CorrelationId.generate())));
        assertTrue(result.packagesFullyPurged() >= 1, "the case's files are deleted");
    }

    private void runAll(PipelineStage stage) {
        Optional<PipelineJob> job;
        while ((job = service.claimNext(stage, "server-a/" + stage + "-worker-1")).isPresent()) {
            service.run(job.get());
        }
    }

    private PackageId submittedCase() {
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(),
                PackageMetadata.empty());
        Document d = Document.create(tenant, pkg.id(), FileName.of("doc-1.pdf"), MimeType.pdf(), 64,
                Checksum.sha256("a".repeat(64)), DocumentType.PDF);
        pkg.addDocument(d);
        pkg.submit();
        tx.executeWithoutResult(s -> {
            packages.save(pkg);
            documents.save(d);
        });
        assertEquals(DocumentStatus.UPLOADED, d.status());
        return pkg.id();
    }

    private TriggerPackageProcessingCommand trigger(PackageId pkg) {
        return TriggerPackageProcessingCommand.of(pkg, tenant, ActorId.generate(), CorrelationId.generate());
    }

    private PackageStatus status(PackageId pkg) {
        return packages.findByIdAndTenantId(pkg, tenant).orElseThrow().status();
    }

    private PipelineJob onlyJob(PackageId pkg, PipelineStage stage) {
        List<PipelineJob> of = jobs.findByTenantIdAndPackageId(tenant, pkg).stream()
                .filter(j -> j.stage() == stage).toList();
        assertEquals(1, of.size(), "one " + stage + " job");
        return of.get(0);
    }

    private ProcessingIncident incidentOf(PackageId pkg) {
        List<ProcessingIncident> of = incidentRepository.findRecentByPackageIdAndTenantId(pkg, tenant, 20);
        assertEquals(1, of.size(), "one incident for the stopped case");
        return of.get(0);
    }

    private Instant holdUntil(PackageId pkg) {
        return lifecycleRepository.findByPackageIdAndTenantId(pkg, tenant).orElseThrow().technicalHoldUntil()
                .orElseThrow();
    }

    private SupportIncidentDetail supportDetail(ProcessingIncident incident) {
        var response = support.detail(incident.id(), null, request);
        assertEquals(200, response.getStatusCode().value());
        return response.getBody();
    }

    private static List<String> eventTypes(SupportIncidentDetail detail) {
        return detail.events().stream().map(SupportIncidentDetail.Event::eventType).toList();
    }

    private static SupportIncidentController.IncidentActionRequest action(String name) {
        return new SupportIncidentController.IncidentActionRequest(name, null, null);
    }

    private void signedInAs(String role) {
        when(requestContext.resolvePrincipal(request)).thenReturn(AuthenticatedPrincipal.of(
                ActorId.generate(), tenant, role.toLowerCase(), Set.of(role)));
    }

    private DashboardPage dashboard(DashboardStage stage) {
        return operations.execute(principal(), stage, "", 0, 100, "receivedAt", true);
    }

    private boolean dashboardHas(PackageId pkg) {
        return dashboard(DashboardStage.ALL).items().stream().anyMatch(item -> item.packageId().equals(pkg.value()));
    }

    private long technicalAttentionReported(Instant from, Instant to) {
        return operations.execute(principal(), from, to, "ALL", "ALL").processing().technicalAttention();
    }

    private AuthenticatedPrincipal principal() {
        return AuthenticatedPrincipal.of(ActorId.generate(), tenant, "report-viewer", Set.of("REPORT_VIEWER"));
    }

    private static void assertWithinAMinute(Instant expected, Instant actual) {
        assertTrue(Duration.between(expected, actual).abs().compareTo(Duration.ofMinutes(1)) < 0,
                "expected about " + expected + ", was " + actual);
    }

    /** The JPA part of the application (entities, Spring Data repositories, one transaction manager) and the report reader. */
    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = SpringDataDocumentPackageRepository.class)
    static class Setup {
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

        @Bean
        JpaOperationsReadAdapter operationsReadAdapter() {
            return new JpaOperationsReadAdapter();
        }
    }
}
