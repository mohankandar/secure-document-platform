package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.api.testsupport.TestDatabasePool;
import com.securedoc.platform.application.intake.CasePriorityService;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.ReviewCaseQueue;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.review.result.ReviewItemSummary;
import com.securedoc.platform.application.review.result.ReviewQueueResult;
import com.securedoc.platform.application.review.service.FocusedReviewService;
import com.securedoc.platform.application.review.service.ReviewCasesService;
import com.securedoc.platform.application.review.service.ReviewFoundTextReader;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentPackageRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataFindingRepository;
import com.securedoc.platform.infrastructure.pipeline.JdbcCasePriorityRepository;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Task 0186 (with 0158, REGISTER LV-025): Review lists cases, 50 a page, ordered, counted and paged in SQL. Before it,
 * the Review screen read at most 100 findings in all, so with 10,000 findings over 500 cases only the first few cases
 * could be reached and the per-case counts were the counts of those 100.
 *
 * <p>Real PostgreSQL (the throwaway server named by {@code LEXAVAULT_TEST_PG_URL}, {@code LEXAVAULT_TEST_PG_USER},
 * {@code LEXAVAULT_TEST_PG_PASSWORD}; its own database, dropped afterwards), the master changelog (no new index: those of
 * migrations 001, 003 and 011 serve every query),
 * the real queue and the real review service.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class Task0186ReviewByCasePostgresTest {

    private static final Instant BASE = Instant.parse("2026-01-01T08:00:00Z");
    private static final int CASES = 500;
    private static final int FINDINGS_PER_CASE = 20;

    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static JpaPackageRepositoryAdapter packages;
    private static JpaDocumentRepositoryAdapter documents;
    private static JdbcCasePriorityRepository priorities;
    private static JdbcReviewCaseQueue queue;
    private static ReviewCasesService cases;
    private static FocusedReviewService review;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_reviewcases_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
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
        JpaFindingRepositoryAdapter findings = new JpaFindingRepositoryAdapter(context.getBean(SpringDataFindingRepository.class));
        priorities = new JdbcCasePriorityRepository(new NamedParameterJdbcTemplate(dataSource));
        queue = new JdbcReviewCaseQueue(new NamedParameterJdbcTemplate(dataSource));
        cases = new ReviewCasesService(queue);
        AuditService audit = mock(AuditService.class);
        review = new FocusedReviewService(packages, documents, findings, mock(TenantRedactionPolicyRepository.class),
                mock(PackageProcessingDispatcher.class), audit, mock(ReviewFoundTextReader.class))
                .withPriorities(new CasePriorityService(priorities, packages, audit));
    }

    @AfterAll
    static void stop() throws Exception {
        if (context != null) context.close();
        if (dbName == null) return;
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
        }
    }

    /** One case in Review as the test made it. */
    private record Made(PackageId id, PipelinePriority priority, Instant createdAt) {
    }

    @Test
    void tenThousandFindingsOver500CasesAreWalkedInPagesOf50WithTrueCountsAndTheNewestCaseIsReached() {
        TenantId tenant = newTenant("Ten thousand");
        TenantId other = newTenant("Other");
        List<Made> made = new ArrayList<>();
        for (int i = 0; i < CASES; i++) {
            PipelinePriority priority = i % 25 == 0 ? PipelinePriority.URGENT
                    : i % 10 == 3 ? PipelinePriority.LOW : PipelinePriority.NORMAL;
            Instant at = BASE.plusSeconds(i / 2); // two cases share each time: the case id decides between them
            PackageId id = caseAt(tenant, i % 2 == 0 ? PackageStatus.PENDING_REVIEW : PackageStatus.IN_REVIEW, at,
                    FINDINGS_PER_CASE);
            if (priority != PipelinePriority.NORMAL) priorities.saveNew(tenant, id, priority, null);
            made.add(new Made(id, priority, at));
        }
        for (int i = 0; i < 30; i++) {
            caseAt(tenant, PackageStatus.COMPLETED, BASE.plusSeconds(i), 5); // finished: never listed
            caseAt(other, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(i), 5); // another entity's
        }
        Set<PackageId> held = new HashSet<>();
        for (int i = 7; i < CASES; i += 17) {
            fieldCheck(tenant, made.get(i).id(), 0, "HELD");
            held.add(made.get(i).id());
        }
        fieldCheck(tenant, made.get(1).id(), 0, "HELD"); // an older batch's hold, cleared by the newest batch
        fieldCheck(tenant, made.get(1).id(), 1, "CLEAR");
        assertEquals(CASES * FINDINGS_PER_CASE, jdbc.queryForObject("select count(*) from findings f join documents d"
                + " on d.id = f.document_id join document_packages p on p.id = d.package_id where p.tenant_id = ?"
                + " and p.status in ('PENDING_REVIEW','IN_REVIEW')", Integer.class, tenant.value()));

        // Before: the Review screen read at most 100 findings, so only the first five cases could be reached.
        ReviewQueueResult before = review.execute(tenant, Optional.empty(), 500);
        assertEquals(100, before.items().size());
        assertEquals(5, before.items().stream().map(ReviewItemSummary::packageId).distinct().count(),
                "the old list reached 5 of 500 cases");

        List<PackageId> expected = made.stream().sorted(Comparator.<Made>comparingInt(m -> m.priority().rank())
                .thenComparing(Made::createdAt).thenComparing(m -> m.id().value().toString())) // PostgreSQL's uuid order
                .map(Made::id).toList();
        List<PackageId> walked = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        long slowest = 0;
        String cursor = null;
        do {
            long t0 = System.nanoTime();
            ReviewCasesService.ReviewCasesPage page = cases.list(tenant, cursor);
            slowest = Math.max(slowest, (System.nanoTime() - t0) / 1_000_000);
            sizes.add(page.cases().size());
            for (ReviewCaseQueue.ReviewCase c : page.cases()) {
                walked.add(c.packageId());
                assertEquals(FINDINGS_PER_CASE, c.openFindings(), "the case's own count, from SQL");
                assertEquals(held.contains(c.packageId()), c.fieldCheckHeld(), "only the newest batch's hold counts");
            }
            assertEquals(new ReviewCaseQueue.Totals(CASES, CASES * FINDINGS_PER_CASE, held.size()), page.totals());
            cursor = page.next().orElse(null);
        } while (cursor != null);

        assertEquals(List.of(50, 50, 50, 50, 50, 50, 50, 50, 50, 50), sizes, "whole cases, 50 a page");
        assertEquals(expected, walked, "every case once, in the Review order: Urgent, Normal, Low; oldest; case id");
        PackageId newest = made.stream().filter(m -> m.priority() == PipelinePriority.NORMAL)
                .max(Comparator.comparing(Made::createdAt)).orElseThrow().id();
        assertTrue(walked.contains(newest), "the newest case is reached");
        assertTrue(slowest < 2_000, "a page in " + slowest + " ms");
        System.out.println("Task 0186: 500 cases / 10,000 findings, slowest page " + slowest + " ms");

        // The open case: all of its findings, not capped at 100.
        assertEquals(FINDINGS_PER_CASE, review.execute(tenant, Optional.of(newest), 100).items().size());
        PackageId big = caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(9_000), 150);
        assertEquals(150, review.execute(tenant, Optional.of(big), 100).items().size(), "one case is never capped");

        // The Cases list's counts: only cases in Review, only this entity.
        PackageId finished = caseAt(tenant, PackageStatus.COMPLETED, BASE, 3);
        Map<PackageId, Integer> counts = queue.openFindings(tenant, List.of(newest, big, finished));
        assertEquals(Map.of(newest, FINDINGS_PER_CASE, big, 150), counts);
        assertTrue(queue.openFindings(other, List.of(newest)).isEmpty());
    }

    @Test
    void decisionsMadeWhileWalkingNeitherSkipNorRepeatACase() {
        TenantId tenant = newTenant("Walk and decide");
        List<PackageId> made = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            made.add(caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(i), 2));
        }
        ReviewCasesService.ReviewCasesPage first = cases.list(tenant, null);
        assertEquals(made.subList(0, 50), first.cases().stream().map(ReviewCaseQueue.ReviewCase::packageId).toList());

        // Meanwhile: a case on page 1 is finished and leaves Review; a case on page 2 has one finding decided.
        jdbc.update("update document_packages set status = 'PROCESSING' where id = ?", made.get(10).value());
        jdbc.update("update findings set status = 'CONFIRMED' where id = (select f.id from findings f join documents d"
                + " on d.id = f.document_id where d.package_id = ? limit 1)", made.get(60).value());

        ReviewCasesService.ReviewCasesPage second = cases.list(tenant, first.next().orElseThrow());
        assertEquals(made.subList(50, 100), second.cases().stream().map(ReviewCaseQueue.ReviewCase::packageId).toList(),
                "the next page starts right after the last case shown");
        assertEquals(1, second.cases().get(10).openFindings());
        assertEquals(new ReviewCaseQueue.Totals(119, 119 * 2 - 1, 0), second.totals());
        ReviewCasesService.ReviewCasesPage third = cases.list(tenant, second.next().orElseThrow());
        assertEquals(made.subList(100, 120), third.cases().stream().map(ReviewCaseQueue.ReviewCase::packageId).toList());
        assertFalse(third.next().isPresent());
    }

    @Test
    void aCaseWhoseOnlyWaitIsItsFieldCheckIsListedWithNoFindings() {
        TenantId tenant = newTenant("Field check only");
        PackageId onlyCheck = caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE, 0);
        fieldCheck(tenant, onlyCheck, 0, "HELD");

        ReviewCasesService.ReviewCasesPage page = cases.list(tenant, null);
        assertEquals(1, page.cases().size());
        assertEquals(0, page.cases().get(0).openFindings());
        assertTrue(page.cases().get(0).fieldCheckHeld());
        assertEquals(new ReviewCaseQueue.Totals(1, 0, 1), page.totals());
    }

    private static TenantId newTenant(String name) {
        TenantId id = TenantId.generate();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                id.value(), name, "reviewcases-" + id.value().toString().substring(0, 8), now, now);
        return id;
    }

    /** A case with one document and {@code open} findings waiting for a person (one per page), written in one statement. */
    private static PackageId caseAt(TenantId tenant, PackageStatus status, Instant createdAt, int open) {
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(), PackageMetadata.empty());
        packages.save(pkg);
        if (open > 0) {
            Instant at = createdAt.truncatedTo(ChronoUnit.MICROS);
            Document document = Document.reconstitute(DocumentId.generate(), tenant, pkg.id(), FileName.of("loan.pdf"),
                    MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF, at,
                    DocumentStatus.PROCESSED, List.of(), at);
            documents.save(document);
            jdbc.update("""
                    insert into findings (id, tenant_id, document_id, entity_type, page_number, start_offset, end_offset,
                                          confidence, detector_name, status, detected_at, updated_at,
                                          bbox_left, bbox_top, bbox_width, bbox_height)
                    select gen_random_uuid(), ?, ?, 'SSN', n, 0, 9, 0.62, 'test', 'DETECTED', now(), now(),
                           0.1, 0.2, 0.3, 0.04
                    from generate_series(1, ?) n
                    """, tenant.value(), document.id().value(), open);
        }
        jdbc.update("UPDATE document_packages SET status = ?, created_at = ? WHERE id = ?",
                status.name(), Timestamp.from(createdAt), pkg.id().value());
        return pkg.id();
    }

    private static void fieldCheck(TenantId tenant, PackageId pkg, int batch, String state) {
        jdbc.update("insert into case_field_checks (id, tenant_id, package_id, batch_number, state, outcomes, checked_at)"
                + " values (?, ?, ?, ?, ?, 'loan_number=DIFFERENT', now())", UUID.randomUUID(), tenant.value(),
                pkg.value(), batch, state);
    }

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
