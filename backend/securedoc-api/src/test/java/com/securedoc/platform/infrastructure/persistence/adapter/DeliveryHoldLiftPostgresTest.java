package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.api.testsupport.TestDatabasePool;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHold;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHoldService;
import com.securedoc.platform.application.lifecycle.hold.HeldCaseRelease;
import com.securedoc.platform.application.lifecycle.service.ExportCopyRetention;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.PackageDashboardVisibilityPort;
import com.securedoc.platform.application.port.out.PackageExportRecordRepository;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.application.telemetry.ProductTelemetryService;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentPackageRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataPackageLifecycleRepository;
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
import java.time.Instant;
import java.util.ArrayList;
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
 * End to end on PostgreSQL: holds set through the service land in {@code delivery_holds}, are still in
 * force after a restart (a new store and service on the same database), and lifting one releases, once, exactly the
 * waiting cases no hold covers any more. Real store, JPA case repository and lifecycle service; audit and the dispatcher
 * are stand-ins. Own database ({@code lv_t_hold_<random>}) on the throwaway server named by {@code LEXAVAULT_TEST_PG_URL},
 * dropped afterwards.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class DeliveryHoldLiftPostgresTest {

    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static AnnotationConfigApplicationContext context;
    private static DataSource dataSource;
    private static JdbcTemplate jdbc;
    private static JpaPackageRepositoryAdapter packages;
    private static JpaDocumentRepositoryAdapter documents;
    private static JpaPackageLifecycleRepositoryAdapter lifecycles;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_hold_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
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
        dataSource = context.getBean(DataSource.class);
        jdbc = new JdbcTemplate(dataSource);
        packages = new JpaPackageRepositoryAdapter(
                context.getBean(SpringDataDocumentPackageRepository.class), context.getBean(SpringDataDocumentRepository.class));
        documents = new JpaDocumentRepositoryAdapter(context.getBean(SpringDataDocumentRepository.class));
        lifecycles = new JpaPackageLifecycleRepositoryAdapter(context.getBean(SpringDataPackageLifecycleRepository.class));
    }

    @AfterAll
    static void stop() throws Exception {
        if (context != null) context.close();
        if (dbName == null) return;
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
        }
    }

    /** One running app: the real store, hold service and lifecycle on the database; the release on lift. */
    private record App(DeliveryHoldService holds, List<PackageId> dispatched) {
    }

    private static App app() {
        List<PackageId> dispatched = new ArrayList<>();
        AuditService audit = new AuditService(r -> { });
        DeliveryHoldService holds = new DeliveryHoldService(
                new JdbcDeliveryHoldStore(new NamedParameterJdbcTemplate(dataSource)),
                (t, p, key) -> Optional.empty(), audit, Clock.systemUTC());
        TenantLifecyclePolicyRepository policies = mock(TenantLifecyclePolicyRepository.class);
        when(policies.findByTenantId(any())).thenReturn(Optional.empty());
        PackageLifecycleService lifecycle = new PackageLifecycleService(policies, lifecycles,
                mock(PackageExportRecordRepository.class), packages, mock(PackageDashboardVisibilityPort.class), documents,
                mock(ArtifactRepository.class), mock(ErasurePort.class), audit, ProcessingIncidentService.noop(),
                ProductTelemetryService.noop(), mock(ExportCopyRetention.class)).withDeliveryHolds(holds);
        holds.onLift(new HeldCaseRelease(packages, lifecycle, command -> dispatched.add(command.packageId()), audit));
        return new App(holds, dispatched);
    }

    @Test
    void holdsOutliveARestartAndALiftReleasesOnlyTheCasesNoHoldCoversOnce() {
        TenantId entityA = newTenant("hold-a");
        TenantId entityB = newTenant("hold-b");
        PackageId a1 = caseWithStatus(entityA, PackageStatus.PENDING_FINAL_APPROVAL);
        PackageId a2 = caseWithStatus(entityA, PackageStatus.PENDING_FINAL_APPROVAL);
        PackageId b1 = caseWithStatus(entityB, PackageStatus.PENDING_FINAL_APPROVAL);
        PackageId aWorking = caseWithStatus(entityA, PackageStatus.PROCESSING);
        ActorId operator = ActorId.generate();

        App before = app();
        DeliveryHold onA = before.holds().set(DeliveryHold.Scope.ENTITY, entityA, null, null, null, DeliveryHold.Setter.PLATFORM_OPERATIONS,
                DeliveryHold.Reason.SUSPECTED_LEAK, entityA, operator, "ops", CorrelationId.generate());
        DeliveryHold onB = before.holds().set(DeliveryHold.Scope.ENTITY, entityB, null, null, null, DeliveryHold.Setter.PLATFORM_OPERATIONS,
                DeliveryHold.Reason.SUSPECTED_LEAK, entityA, operator, "ops", CorrelationId.generate());

        App after = app(); // restart: nothing kept in memory
        assertTrue(after.holds().covers(entityA, a1));
        assertTrue(after.holds().covers(entityB, b1));

        assertTrue(after.holds().lift(onA.id(), Set.of(DeliveryHold.Setter.PLATFORM_OPERATIONS), DeliveryHold.Reason.OTHER, entityA, operator,
                "ops", CorrelationId.generate()));
        assertEquals(Set.of(a1, a2), Set.copyOf(after.dispatched()));
        assertEquals(2, after.dispatched().size(), "each released case is sent once");
        assertEquals(PackageStatus.PROCESSING, status(a1));
        assertEquals(PackageStatus.PROCESSING, status(a2));
        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, status(b1), "entity B is still held");
        assertEquals(PackageStatus.PROCESSING, status(aWorking));

        assertTrue(after.holds().lift(onB.id(), Set.of(DeliveryHold.Setter.PLATFORM_OPERATIONS), DeliveryHold.Reason.OTHER, entityA, operator,
                "ops", CorrelationId.generate()));
        assertEquals(List.of(a1, a2, b1).size(), after.dispatched().size());
        assertEquals(b1, after.dispatched().get(2), "the second lift sends only entity B's case");
        assertEquals(PackageStatus.PROCESSING, status(b1));

        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM delivery_holds WHERE id IN (?, ?) AND lifted_at IS NOT NULL"
                + " AND lifted_by = 'ops'", Integer.class, onA.id(), onB.id()), "lifted holds keep their rows");
    }

    private static TenantId newTenant(String name) {
        TenantId id = TenantId.generate();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                id.value(), name, name + "-" + id.value().toString().substring(0, 8), now, now);
        return id;
    }

    private static PackageId caseWithStatus(TenantId tenant, PackageStatus status) {
        DocumentPackage pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(), PackageMetadata.empty());
        packages.save(pkg);
        jdbc.update("UPDATE document_packages SET status = ? WHERE id = ?", status.name(), pkg.id().value());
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
