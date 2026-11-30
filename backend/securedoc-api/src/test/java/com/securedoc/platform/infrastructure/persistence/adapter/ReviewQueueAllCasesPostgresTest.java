package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.api.testsupport.TestDatabasePool;
import com.securedoc.platform.application.intake.CasePriorityService;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.review.result.ReviewItemSummary;
import com.securedoc.platform.application.review.result.ReviewQueueResult;
import com.securedoc.platform.application.review.service.FocusedReviewService;
import com.securedoc.platform.application.review.service.ReviewFoundTextReader;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Task 0135 (REGISTER LV-001, critical): the Review queue lists every case waiting in Review. It used to read the
 * entity's first 250 cases of any status, in no order, and keep the review ones, so with more cases a case in Review
 * could be missing from the queue and from the top-bar count ({@code totalItems}).
 *
 * <p>Real PostgreSQL, the real JPA adapters, the real priority repository and the real review service; only audit,
 * dispatch, the policy and the found-text reader are stand-ins. Creates its own database ({@code lv_t_reviewq_<random>})
 * on the throwaway server named by {@code LEXAVAULT_TEST_PG_URL}, {@code LEXAVAULT_TEST_PG_USER} and
 * {@code LEXAVAULT_TEST_PG_PASSWORD}, runs the master changelog into it and drops it afterwards.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class ReviewQueueAllCasesPostgresTest {

    private static final Instant BASE = Instant.parse("2026-01-01T08:00:00Z");

    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static JpaPackageRepositoryAdapter packages;
    private static JpaDocumentRepositoryAdapter documents;
    private static JpaFindingRepositoryAdapter findings;
    private static JdbcCasePriorityRepository priorities;
    private static FocusedReviewService review;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_reviewq_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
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
        findings = new JpaFindingRepositoryAdapter(context.getBean(SpringDataFindingRepository.class));
        priorities = new JdbcCasePriorityRepository(new NamedParameterJdbcTemplate(dataSource));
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

    @Test
    void aCaseInReviewAfter300FinishedCasesIsListedAndCounted() {
        TenantId tenant = newTenant("Many cases");
        for (int i = 0; i < 300; i++) {
            caseAt(tenant, PackageStatus.COMPLETED, BASE.plusSeconds(i), 0);
        }
        PackageId waiting = caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(10_000), 2);

        ReviewQueueResult queue = review.execute(tenant, Optional.empty(), 100);

        assertEquals(2, queue.totalItems(), "the top-bar count includes the case in Review");
        assertEquals(2, queue.items().size());
        assertTrue(queue.items().stream().allMatch(item -> item.packageId().equals(waiting)),
                "the queue lists the case in Review created after 300 finished cases");
        assertEquals(List.of(waiting), packages.findInReview(tenant).stream().map(DocumentPackage::id).toList(),
                "only cases in Review are read");
    }

    @Test
    void bothReviewStatusesAreListedAndOtherStatusesAreNot() {
        TenantId tenant = newTenant("Statuses");
        PackageId pending = caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(1), 1);
        PackageId inReview = caseAt(tenant, PackageStatus.IN_REVIEW, BASE.plusSeconds(2), 1);
        for (PackageStatus other : List.of(PackageStatus.PROCESSING, PackageStatus.PENDING_FINAL_APPROVAL,
                PackageStatus.COMPLETED, PackageStatus.REJECTED, PackageStatus.FAILED)) {
            caseAt(tenant, other, BASE.plusSeconds(3), 1);
        }

        ReviewQueueResult queue = review.execute(tenant, Optional.empty(), 100);

        assertEquals(2, queue.totalItems());
        assertEquals(List.of(pending, inReview), queue.items().stream().map(ReviewItemSummary::packageId).toList());
    }

    @Test
    void urgentCasesComeFirstThenTheOldestCaseFirst() {
        TenantId tenant = newTenant("Order");
        PackageId lowOldest = caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(1), 1);
        PackageId normalOld = caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(2), 1);
        PackageId normalNew = caseAt(tenant, PackageStatus.IN_REVIEW, BASE.plusSeconds(3), 1);
        PackageId urgentNewest = caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(4), 1);
        priorities.saveNew(tenant, lowOldest, PipelinePriority.LOW, null);
        priorities.saveNew(tenant, urgentNewest, PipelinePriority.URGENT, null);

        assertEquals(List.of(lowOldest, normalOld, normalNew, urgentNewest),
                packages.findInReview(tenant).stream().map(DocumentPackage::id).toList(), "SQL: oldest case first");
        assertEquals(List.of(urgentNewest, normalOld, normalNew, lowOldest),
                review.execute(tenant, Optional.empty(), 100).items().stream().map(ReviewItemSummary::packageId).toList(),
                "queue: Urgent, Normal, Low; the oldest case first within each");
    }

    @Test
    void anotherEntitysCasesInReviewAreNotListed() {
        TenantId mine = newTenant("Mine");
        TenantId other = newTenant("Other");
        PackageId myCase = caseAt(mine, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(1), 1);
        caseAt(other, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(2), 1);

        ReviewQueueResult queue = review.execute(mine, Optional.empty(), 100);

        assertEquals(1, queue.totalItems());
        assertEquals(myCase, queue.items().get(0).packageId());
    }

    @Test
    void theReturnedItemsStayCappedAt100WhileTheCountHasThemAll() {
        TenantId tenant = newTenant("Cap");
        for (int i = 0; i < 3; i++) {
            caseAt(tenant, PackageStatus.PENDING_REVIEW, BASE.plusSeconds(i), 40);
        }

        ReviewQueueResult queue = review.execute(tenant, Optional.empty(), 500);

        assertEquals(100, queue.items().size());
        assertEquals(120, queue.totalItems());
    }

    private static TenantId newTenant(String name) {
        TenantId id = TenantId.generate();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                id.value(), name, "reviewq-" + id.value().toString().substring(0, 8), now, now);
        return id;
    }

    /** A case with one document and {@code openItems} findings still waiting for a person, at the given status and time. */
    private static PackageId caseAt(TenantId tenant, PackageStatus status, Instant createdAt, int openItems) {
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(), PackageMetadata.empty());
        packages.save(pkg);
        if (openItems > 0) {
            Instant at = createdAt.truncatedTo(ChronoUnit.MICROS);
            Document document = Document.reconstitute(DocumentId.generate(), tenant, pkg.id(), FileName.of("loan.pdf"),
                    MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF, at,
                    DocumentStatus.PROCESSED, List.of(), at);
            documents.save(document);
            for (int i = 0; i < openItems; i++) {
                findings.save(Finding.create(tenant, document.id(), EntityType.SSN,
                        FindingLocation.withBounds(1 + i, 0, 9, FindingLocation.BoundingBox.of(0.1, 0.2, 0.3, 0.04)),
                        Confidence.of(0.62), DetectorSource.of("test")));
            }
        }
        jdbc.update("UPDATE document_packages SET status = ?, created_at = ? WHERE id = ?",
                status.name(), Timestamp.from(createdAt), pkg.id().value());
        return pkg.id();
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
