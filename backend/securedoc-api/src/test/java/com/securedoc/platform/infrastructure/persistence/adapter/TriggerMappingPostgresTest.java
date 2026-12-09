package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.api.testsupport.TestDatabasePool;
import com.securedoc.platform.application.intake.watched.IntakeObservation;
import com.securedoc.platform.application.intake.watched.IntakeObservationStatus;
import com.securedoc.platform.application.intake.watched.trigger.StoredTriggerMapping;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.application.port.out.TriggerMappingRepository;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataIntakeObservationRepository;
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
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0293: migration 108 and the mapping store on real PostgreSQL: versions insert only, the version in use on
 * {@code watched_folder_settings} (the folder's level kept), and each drop's version on {@code intake_observations}.
 * Creates its own database on the throwaway server named by {@code LEXAVAULT_TEST_PG_URL} and drops it afterwards.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class TriggerMappingPostgresTest {
    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static TriggerMappingRepository mappings;
    private static JpaIntakeObservationRepositoryAdapter observations;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_trigger_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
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
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        mappings = context.getBean(TriggerMappingRepository.class);
        observations = new JpaIntakeObservationRepositoryAdapter(context.getBean(SpringDataIntakeObservationRepository.class));
    }

    @AfterAll
    static void stop() throws Exception {
        if (context != null) context.close();
        if (dbName == null) return;
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
        }
    }

    private static TenantId newTenant() {
        TenantId id = TenantId.generate();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                id.value(), "Trigger", "trigger-" + id.value().toString().substring(0, 8), now, now);
        return id;
    }

    private static final TriggerFileRule XML = new TriggerFileRule(Format.XML, "*.xml",
            Map.of("contract_number", "/Package/Number"), "/Package/Documents/Document", "File", "Id", null,
            "/Package/Handling", Map.of("RUSH", "URGENT"), "/Package/Class", Map.of("Restricted", "CONFIDENTIAL"),
            "/Package/Entity", "NORTH");

    @Test
    void versionsAreAddedReadBackAndTheFolderUsesTheNewest() {
        TenantId tenant = newTenant();
        ActorId actor = ActorId.of(UUID.randomUUID());
        Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        assertTrue(mappings.active(tenant, "connection:a").isEmpty());

        StoredTriggerMapping first = mappings.add(tenant, "connection:a", XML, null, actor, at);
        StoredTriggerMapping marker = mappings.add(tenant, "connection:a", new TriggerFileRule(Format.MARKER, "*.lck",
                null, null, null, null, null, null, null, null, null, null, null), null, actor, at);
        StoredTriggerMapping back = mappings.add(tenant, "connection:a", XML, 1, actor, at);
        assertEquals(List.of(1, 2, 3), List.of(first.version(), marker.version(), back.version()));

        StoredTriggerMapping active = mappings.active(tenant, "connection:a").orElseThrow();
        assertEquals(3, active.version());
        assertEquals(XML, active.rule(), "the rule reads back exactly");
        assertEquals(1, active.restoredFrom());
        assertEquals(actor, active.createdBy());
        assertEquals(at, active.createdAt());
        assertEquals(List.of(3, 2, 1), mappings.versions(tenant, "connection:a").stream().map(StoredTriggerMapping::version).toList());
        assertEquals(Format.MARKER, mappings.version(tenant, "connection:a", 2).orElseThrow().rule().format());
        assertTrue(mappings.active(newTenant(), "connection:a").isEmpty(), "a folder belongs to one entity");
        assertTrue(mappings.active(tenant, "connection:b").isEmpty());
    }

    @Test
    void task0304LayoutAndReadinessReadBackInTheSameColumn() {
        TenantId tenant = newTenant();
        TriggerFileRule fixed = new TriggerFileRule(Format.FIXED_WIDTH, "*.txt",
                Map.of("contract_number", "characters 1-10"), "characters 12-40", null, null, null, null, Map.of(), null,
                Map.of(), null, null, new TriggerFileRule.Layout(null, true, TriggerFileRule.Rows.PER_DOCUMENT, ";"),
                new TriggerFileRule.Readiness(TriggerFileRule.ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 120));
        mappings.add(tenant, "connection:d", fixed, null, null, Instant.now());
        assertEquals(fixed, mappings.active(tenant, "connection:d").orElseThrow().rule());
        assertEquals("FIXED_WIDTH", jdbc.queryForObject(
                "SELECT format FROM watched_folder_trigger_mappings WHERE tenant_id = ? AND folder_key = 'connection:d'",
                String.class, tenant.value()));
    }

    @Test
    void task0304TheFormatColumnsCommentNamesTheFormatsSetUpFromAnExample() {
        String comment = jdbc.queryForObject("SELECT col_description('watched_folder_trigger_mappings'::regclass, "
                + "(SELECT attnum FROM pg_attribute WHERE attrelid = 'watched_folder_trigger_mappings'::regclass "
                + "AND attname = 'format'))", String.class);
        assertNotNull(comment);
        for (Format f : Format.values()) {
            assertTrue(comment.contains(f.name()), "comment names " + f);
        }
    }

    @Test
    void theFoldersLevelIsKeptAndANewRowGetsTheDefault() {
        TenantId tenant = newTenant();
        new JpaWatchedFolderSettingsRepositoryAdapterAccess(context).save(tenant, "connection:c", SensitivityLevel.HIGHLY_CONFIDENTIAL);
        mappings.add(tenant, "connection:c", XML, null, null, Instant.now());
        assertEquals("HIGHLY_CONFIDENTIAL", jdbc.queryForObject(
                "SELECT sensitivity_level FROM watched_folder_settings WHERE tenant_id = ? AND folder_key = 'connection:c'",
                String.class, tenant.value()));
        mappings.add(tenant, "connection:d", XML, null, null, Instant.now());
        assertEquals("STANDARD", jdbc.queryForObject(
                "SELECT sensitivity_level FROM watched_folder_settings WHERE tenant_id = ? AND folder_key = 'connection:d'",
                String.class, tenant.value()));
    }

    @Test
    void theMappingIsStoredAsItsPaths() {
        TenantId tenant = newTenant();
        mappings.add(tenant, "connection:e", XML, null, null, Instant.now());
        String stored = jdbc.queryForObject("SELECT mapping FROM watched_folder_trigger_mappings WHERE tenant_id = ?",
                String.class, tenant.value());
        assertTrue(stored.contains("/Package/Number"));
    }

    @Test
    void aDropKeepsTheVersionItWasReadWith() {
        TenantId tenant = newTenant();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        IntakeObservation o = new IntakeObservation(UUID.randomUUID(), tenant, "connection:x/abc",
                IntakeObservationStatus.ACCEPTED, null, null, null, now, now, now).withTriggerMappingVersion(5);
        observations.save(o);
        assertEquals(5, observations.findByTenantAndSource(tenant, "connection:x/abc").orElseThrow().triggerMappingVersion());
        IntakeObservation plain = new IntakeObservation(UUID.randomUUID(), tenant, "connection:x/def",
                IntakeObservationStatus.ACCEPTED, null, null, null, now, now, now);
        observations.save(plain);
        assertNull(observations.findByTenantAndSource(tenant, "connection:x/def").orElseThrow().triggerMappingVersion());
    }

    /** The settings adapter as the app has it (its own transactions). */
    private record JpaWatchedFolderSettingsRepositoryAdapterAccess(AnnotationConfigApplicationContext context) {
        void save(TenantId tenant, String key, SensitivityLevel level) {
            context.getBean(com.securedoc.platform.application.port.out.WatchedFolderSettingsRepository.class).saveSensitivityLevel(tenant, key, level, null, Instant.now());
        }
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = SpringDataIntakeObservationRepository.class)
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

        @Bean
        JpaTriggerMappingRepositoryAdapter triggerMappings() {
            return new JpaTriggerMappingRepositoryAdapter();
        }

        @Bean
        JpaWatchedFolderSettingsRepositoryAdapter folderSettings() {
            return new JpaWatchedFolderSettingsRepositoryAdapter();
        }
    }
}
