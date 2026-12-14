package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.api.testsupport.TestDatabasePool;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.lifecycle.command.PurgeDueRetentionCommand;
import com.securedoc.platform.application.lifecycle.service.EmptyCaseExpiryService;
import com.securedoc.platform.application.lifecycle.service.ExportCopyRetention;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.pipeline.ExportJobService;
import com.securedoc.platform.application.pipeline.ExportJobSettings;
import com.securedoc.platform.application.pipeline.ExportMode;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.CasePrimaryIdentifierLookup;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.PackageDashboardVisibilityPort;
import com.securedoc.platform.application.port.out.PackageExportRecordRepository;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.PackageLifecycle;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentPackageRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataPackageLifecycleRepository;
import com.securedoc.platform.infrastructure.pipeline.JdbcPipelineJobRepository;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0137 (REGISTER LV-003, LV-023, LV-024): a fixed cap no longer hides work. Each test first builds the state that
 * stalled the old code (the skipped rows in front, more than the cap), then checks that the work behind them is done
 * and counted.
 *
 * <p>Real PostgreSQL, the real JPA and JDBC adapters and the real services; audit, erasure, dashboard and the other
 * collaborators are stand-ins. Creates its own database ({@code lv_t_caps_<random>}) on the throwaway server named by
 * {@code LEXAVAULT_TEST_PG_URL}, {@code LEXAVAULT_TEST_PG_USER} and {@code LEXAVAULT_TEST_PG_PASSWORD}, runs the master
 * changelog into it and drops it afterwards.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class CapsHideWorkPostgresTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final ActorId SYSTEM = ActorId.of(new UUID(0L, 0L));

    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static JpaPackageRepositoryAdapter packages;
    private static JpaDocumentRepositoryAdapter documents;
    private static JpaPackageLifecycleRepositoryAdapter lifecycles;
    private static JdbcPipelineJobRepository jobs;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_caps_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("CREATE DATABASE " + dbName);
        }
        String url = adminUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + dbName + "$1");
        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            new Liquibase("db/changelog/db.changelog-master.xml", new ClassLoaderResourceAccessor(),
                    DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection)))
                    .update(new Contexts());
        }
        JpaSetup.url = url;
        context = new AnnotationConfigApplicationContext(JpaSetup.class);
        DataSource dataSource = context.getBean(DataSource.class);
        jdbc = new JdbcTemplate(dataSource);
        packages = new JpaPackageRepositoryAdapter(
                context.getBean(SpringDataDocumentPackageRepository.class), context.getBean(SpringDataDocumentRepository.class));
        documents = new JpaDocumentRepositoryAdapter(context.getBean(SpringDataDocumentRepository.class));
        lifecycles = new JpaPackageLifecycleRepositoryAdapter(context.getBean(SpringDataPackageLifecycleRepository.class));
        jobs = new JdbcPipelineJobRepository(new NamedParameterJdbcTemplate(dataSource));
    }

    @AfterAll
    static void stop() throws Exception {
        if (context != null) context.close();
        if (dbName == null) return;
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
        }
    }

    // ---------------------------------------------------------------- LV-003 retention purge

    @Test
    void theFinalPurgeReachesAPurgeableCaseBehind150SkippedButDueCases() {
        TenantId tenant = newTenant("Purge final");
        Set<PackageId> exportOpen = new HashSet<>();
        // 100 due cases still being worked on (the old in-memory skip), then 50 finished ones with an export job open.
        for (int i = 0; i < 100; i++) dueForFinal(tenant, PackageStatus.PROCESSING, i);
        for (int i = 100; i < 150; i++) exportOpen.add(dueForFinal(tenant, PackageStatus.COMPLETED, i));
        PackageId purgeable = dueForFinal(tenant, PackageStatus.FAILED, 1_000);

        var result = purgeService(exportOpen).execute(new PurgeDueRetentionCommand(NOW, 100, SYSTEM, CorrelationId.generate()));

        assertEquals(1, result.packagesFullyPurged(), "the case behind the 150 skipped ones is purged");
        assertTrue(lifecycles.findByPackageIdAndTenantId(purgeable, tenant).orElseThrow().purgedAt().isPresent());
        assertEquals(150, jdbc.queryForObject("SELECT count(*) FROM package_lifecycles WHERE tenant_id = ? AND purged_at IS NULL",
                Integer.class, tenant.value()), "the skipped cases are left as they are");
        // Only cases the purge may touch come from SQL.
        assertTrue(lifecycles.findDueFinalPurgeAfter(NOW, null, 500).stream()
                .noneMatch(l -> l.tenantId().equals(tenant) && !exportOpen.contains(l.packageId())));
    }

    @Test
    void theRedactedPurgeReachesACaseBehind150WithTheMasterExportOpen() {
        TenantId tenant = newTenant("Purge redacted");
        Set<PackageId> exportOpen = new HashSet<>();
        for (int i = 0; i < 150; i++) exportOpen.add(dueForRedacted(tenant, PackageStatus.COMPLETED, i));
        for (int i = 150; i < 160; i++) dueForRedacted(tenant, PackageStatus.PROCESSING, i);
        PackageId purgeable = dueForRedacted(tenant, PackageStatus.COMPLETED, 1_000);

        var result = purgeService(exportOpen).execute(new PurgeDueRetentionCommand(NOW, 100, SYSTEM, CorrelationId.generate()));

        assertEquals(1, result.redactedCachesPurged());
        assertTrue(lifecycles.findByPackageIdAndTenantId(purgeable, tenant).orElseThrow().redactedPurgedAt().isPresent());
    }

    // ---------------------------------------------------------------- task 0361 held cases

    @Test
    void task0361TheKeysetWalkReachesEveryWaitingCaseOfEveryEntityOnce() {
        TenantId one = newTenant("Held one");
        TenantId two = newTenant("Held two");
        java.util.Set<PackageId> waiting = new HashSet<>();
        for (int i = 0; i < 5; i++) waiting.add(caseWithStatus(i % 2 == 0 ? one : two, PackageStatus.PENDING_FINAL_APPROVAL));
        caseWithStatus(one, PackageStatus.PROCESSING);

        java.util.List<PackageId> walked = new java.util.ArrayList<>();
        PackageId after = null;
        while (true) {
            var page = packages.findByStatusAfter(PackageStatus.PENDING_FINAL_APPROVAL, after, 2);
            page.forEach(p -> walked.add(p.id()));
            if (page.size() < 2) break;
            after = page.get(page.size() - 1).id();
        }

        assertTrue(walked.containsAll(waiting), "every waiting case of both entities");
        assertEquals(walked.size(), new HashSet<>(walked).size(), "each once");
        for (int i = 1; i < walked.size(); i++) {
            assertTrue(walked.get(i - 1).value().compareTo(walked.get(i).value()) != 0);
        }
        assertTrue(walked.stream().allMatch(id -> status(id) == PackageStatus.PENDING_FINAL_APPROVAL));
    }

    // ---------------------------------------------------------------- LV-023 empty-case expiry

    @Test
    void anEmptyCaseBehind150OldCasesWithDocumentsIsClosed() {
        TenantId tenant = newTenant("Empty cases");
        for (int i = 0; i < 150; i++) createdCase(tenant, PackageType.MANUAL_UPLOAD, NOW.minus(Duration.ofDays(60)).plusSeconds(i), true);
        PackageId api = createdCase(tenant, PackageType.API_SUBMISSION, NOW.minus(Duration.ofDays(59)), false);
        PackageId empty = createdCase(tenant, PackageType.MANUAL_UPLOAD, NOW.minus(Duration.ofDays(50)), false);
        EmptyCaseExpiryService service = new EmptyCaseExpiryService(packages, mock(PackageDashboardVisibilityPort.class),
                mock(AuditService.class), Duration.ofDays(30));

        service.expireDue(NOW, 100, SYSTEM, CorrelationId.generate());

        assertEquals(PackageStatus.CANCELLED, status(empty), "the empty case behind 150 cases with files is closed");
        assertEquals(PackageStatus.CREATED, status(api), "an API submission is never closed as empty");
        assertEquals(150, jdbc.queryForObject("SELECT count(*) FROM document_packages WHERE tenant_id = ? AND status = 'CREATED'"
                + " AND package_type = 'MANUAL_UPLOAD'", Integer.class, tenant.value()), "cases with files stay");
    }

    @Test
    void casesNotYetDueForTheirEntityDoNotStopAnotherEntitysEmptyCase() {
        TenantId patient = newTenant("Longer time");
        TenantId quick = newTenant("Shorter time");
        for (int i = 0; i < 150; i++) createdCase(patient, PackageType.MANUAL_UPLOAD, NOW.minus(Duration.ofDays(40)).plusSeconds(i), false);
        PackageId due = createdCase(quick, PackageType.MANUAL_UPLOAD, NOW.minus(Duration.ofDays(35)), false);
        EmptyCaseExpiryService service = new EmptyCaseExpiryService(packages, mock(PackageDashboardVisibilityPort.class),
                mock(AuditService.class), t -> t.equals(patient) ? Duration.ofDays(90) : Duration.ofDays(30),
                () -> Duration.ofDays(30));

        service.expireDue(NOW, 100, SYSTEM, CorrelationId.generate());

        assertEquals(PackageStatus.CANCELLED, status(due), "the run pages past the 150 cases not yet due");
        assertEquals(150, jdbc.queryForObject("SELECT count(*) FROM document_packages WHERE tenant_id = ? AND status = 'CREATED'",
                Integer.class, patient.value()));
    }

    // ---------------------------------------------------------------- LV-024 export lists

    @Test
    void sixHundredJobsWaitingForItAreCountedAndRetriedAsOneGroup() {
        TenantId tenant = newTenant("Export");
        IntegrationConnectionId destination = IntegrationConnectionId.of(UUID.randomUUID());
        PackageId pkg = createdCase(tenant, PackageType.MANUAL_UPLOAD, NOW, false);
        for (int i = 0; i < 600; i++) {
            assertTrue(jobs.enqueue(PipelineJob.ready(tenant, PipelineStage.EXPORT, pkg, null, destination, UUID.randomUUID(),
                    1, NOW)));
        }
        jdbc.update("UPDATE pipeline_jobs SET status = 'NEEDS_IT', last_lv_code = 'LV-DLV-007' WHERE tenant_id = ?", tenant.value());
        // Another code of the same destination: its own group, untouched by the retry.
        PipelineJob other = PipelineJob.ready(tenant, PipelineStage.EXPORT, pkg, null, destination, UUID.randomUUID(), 1, NOW);
        jobs.enqueue(other);
        jdbc.update("UPDATE pipeline_jobs SET status = 'NEEDS_IT', last_lv_code = 'LV-DLV-005' WHERE id = ?", other.id());
        ExportJobService service = exportService();

        List<ExportJobService.ItGroup> groups = service.needsItGroups(tenant);
        ExportJobService.ItGroup big = groups.stream().filter(g -> g.lvCode().equals("LV-DLV-007")).findFirst().orElseThrow();
        assertEquals(600, big.count(), "the count has every job, not the first 500");
        assertEquals(500, big.jobs().size(), "the list stays at 500 (the screen shows 500 of 600)");
        assertEquals(1, groups.stream().filter(g -> g.lvCode().equals("LV-DLV-005")).findFirst().orElseThrow().count());

        List<ExportJobService.JobResult> retried = service.retryGroup(tenant, destination, "LV-DLV-007", SYSTEM,
                CorrelationId.generate());

        assertEquals(600, retried.size(), "Retry group acts on every job of the group");
        assertEquals(600, jdbc.queryForObject("SELECT count(*) FROM pipeline_jobs WHERE tenant_id = ? AND status = 'READY'",
                Integer.class, tenant.value()));
        assertEquals("NEEDS_IT", jdbc.queryForObject("SELECT status FROM pipeline_jobs WHERE id = ?", String.class, other.id()));
    }

    @Test
    void sixHundredJobsWaitingForYouAreCountedPerCode() {
        TenantId tenant = newTenant("Waiting");
        IntegrationConnectionId destination = IntegrationConnectionId.of(UUID.randomUUID());
        PackageId pkg = createdCase(tenant, PackageType.MANUAL_UPLOAD, NOW, false);
        for (int i = 0; i < 600; i++) {
            jobs.enqueue(PipelineJob.ready(tenant, PipelineStage.EXPORT, pkg, null, destination, UUID.randomUUID(), 1, NOW));
        }
        jdbc.update("UPDATE pipeline_jobs SET status = 'WAITING_FOR_YOU', last_lv_code = CASE WHEN queue_seq % 3 = 0"
                + " THEN 'LV-DLV-004' ELSE 'LV-DLV-003' END WHERE tenant_id = ?", tenant.value());

        List<ExportJobService.WaitingGroup> groups = exportService().waitingForYou(tenant);

        assertEquals(1, groups.size());
        assertEquals(600, groups.get(0).total());
        assertEquals(600, groups.get(0).countsByCode().values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(500, groups.get(0).jobs().size());
    }

    // ---------------------------------------------------------------- helpers

    private static PackageLifecycleService purgeService(Set<PackageId> exportOpen) {
        ExportCopyRetention retention = mock(ExportCopyRetention.class);
        when(retention.masterExportOpen(any(), any())).thenAnswer(a -> exportOpen.contains(a.getArgument(1)));
        when(retention.anyExportOpen(any(), any())).thenAnswer(a -> exportOpen.contains(a.getArgument(1)));
        TenantLifecyclePolicyRepository policies = mock(TenantLifecyclePolicyRepository.class);
        when(policies.findByTenantId(any())).thenReturn(Optional.empty());
        return new PackageLifecycleService(policies, lifecycles, mock(PackageExportRecordRepository.class), packages,
                mock(PackageDashboardVisibilityPort.class), documents, mock(ArtifactRepository.class), mock(ErasurePort.class),
                mock(AuditService.class), ProcessingIncidentService.noop(), ProductTelemetryService.noop(), retention);
    }

    private static ExportJobService exportService() {
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        when(connections.findByTenantIdAndId(any(), any())).thenReturn(Optional.empty());
        CasePrimaryIdentifierLookup numbers = mock(CasePrimaryIdentifierLookup.class);
        when(numbers.findByPackageIds(any(), any())).thenReturn(Map.of());
        return new ExportJobService(jobs, mock(com.securedoc.platform.application.port.out.ExportDestinationStateRepository.class),
                mock(com.securedoc.platform.application.port.out.ExportReachabilityAlertRepository.class),
                mock(com.securedoc.platform.application.port.in.ExportPackageDocumentsUseCase.class),
                mock(com.securedoc.platform.application.port.in.RebuildPackageExportUseCase.class),
                mock(com.securedoc.platform.application.routing.service.DerivedDeliveryService.class), packages,
                mock(PackageLifecycleService.class), mock(com.securedoc.platform.application.pipeline.MasterExportCompletion.class),
                ProcessingIncidentService.noop(), mock(AuditService.class),
                mock(com.securedoc.platform.application.port.out.ExportDestinationProbePort.class), connections,
                mock(com.securedoc.platform.application.pipeline.ExportJobQueue.class),
                ExportJobSettings.defaults(ExportMode.JOB), Clock.systemUTC(), numbers);
    }

    private static TenantId newTenant(String name) {
        TenantId id = TenantId.generate();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                id.value(), name, "caps-" + id.value().toString().substring(0, 8), now, now);
        return id;
    }

    /** A case at the status with a lifecycle whose final purge is due (never exported, hold ended); older for a lower {@code order}. */
    private static PackageId dueForFinal(TenantId tenant, PackageStatus status, int order) {
        PackageId id = caseWithStatus(tenant, status);
        Instant at = NOW.minus(Duration.ofDays(10)).plusSeconds(order).truncatedTo(ChronoUnit.MICROS);
        lifecycles.save(PackageLifecycle.reconstitute(id, tenant, 0, null, null, null, NOW.minus(Duration.ofDays(1)),
                null, null, null, false, at));
        return id;
    }

    /** A case at the status with a lifecycle whose redacted-copy purge is due; earlier for a lower {@code order}. */
    private static PackageId dueForRedacted(TenantId tenant, PackageStatus status, int order) {
        PackageId id = caseWithStatus(tenant, status);
        Instant due = NOW.minus(Duration.ofDays(5)).plusSeconds(order).truncatedTo(ChronoUnit.MICROS);
        lifecycles.save(PackageLifecycle.reconstitute(id, tenant, 1, due.minus(Duration.ofDays(1)),
                NOW.plus(Duration.ofDays(30)), due, null, null, null, null, false, due));
        return id;
    }

    private static PackageId caseWithStatus(TenantId tenant, PackageStatus status) {
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(), PackageMetadata.empty());
        packages.save(pkg);
        jdbc.update("UPDATE document_packages SET status = ? WHERE id = ?", status.name(), pkg.id().value());
        return pkg.id();
    }

    /** A CREATED case opened at the time, with one document or none. */
    private static PackageId createdCase(TenantId tenant, PackageType type, Instant createdAt, boolean withDocument) {
        DocumentPackage pkg = DocumentPackage.create(tenant, type, ActorId.generate(), PackageMetadata.empty());
        packages.save(pkg);
        if (withDocument) {
            Instant at = createdAt.truncatedTo(ChronoUnit.MICROS);
            documents.save(Document.reconstitute(DocumentId.generate(), tenant, pkg.id(), FileName.of("file.pdf"),
                    MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF, at,
                    DocumentStatus.UPLOADED, List.of(), at));
        }
        jdbc.update("UPDATE document_packages SET status = 'CREATED', created_at = ? WHERE id = ?",
                Timestamp.from(createdAt), pkg.id().value());
        return pkg.id();
    }

    private static PackageStatus status(PackageId id) {
        return PackageStatus.valueOf(jdbc.queryForObject("SELECT status FROM document_packages WHERE id = ?", String.class,
                id.value()));
    }

    /** The JPA part of the application, without the rest of it: the entities, the Spring Data repositories, one transaction manager. */
    @Configuration
    @EnableJpaRepositories(basePackageClasses = SpringDataDocumentPackageRepository.class)
    static class JpaSetup {
        static String url;

        @Bean
        DataSource dataSource() {
            return TestDatabasePool.of(url, user, password);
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
