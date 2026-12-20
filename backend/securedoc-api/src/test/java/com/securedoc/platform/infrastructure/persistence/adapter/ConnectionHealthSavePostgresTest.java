package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.api.testsupport.TestDatabasePool;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationHealthStatus;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentPackageRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataIntegrationConnectionRepository;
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

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A send (main or split), a polling run or a connection test reads the connection at its start and records how it went
 * at its end. IT may disable the connection, or change its address or secret, in between. Recording the outcome must
 * write the health only, and only while the connection is still at the configuration version that was used; it never
 * writes back the settings it read.
 *
 * <p>Real PostgreSQL and the real JPA adapter. Creates its own database ({@code lv_t_conn_<random>}) on the throwaway
 * server named by {@code LEXAVAULT_TEST_PG_URL}, {@code LEXAVAULT_TEST_PG_USER} and {@code LEXAVAULT_TEST_PG_PASSWORD},
 * runs the master changelog into it and drops it afterwards.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class ConnectionHealthSavePostgresTest {

    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static JpaIntegrationConnectionRepositoryAdapter connections;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_conn_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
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
        connections = new JpaIntegrationConnectionRepositoryAdapter(context.getBean(SpringDataIntegrationConnectionRepository.class));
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
    void aSendThatEndsAfterITDisabledTheConnectionLeavesItDisabled() {
        TenantId tenant = newTenant("Disabled during a send");
        IntegrationConnection readAtStart = destination(tenant, "https://store.example.test/in");
        connections.save(readAtStart);

        // IT disables it while the send runs.
        IntegrationConnection disabled = readAtStart.setEnabled(false, Instant.now());
        connections.save(disabled);

        // The send ends and records its success on the copy it read at the start.
        boolean recorded = connections.saveHealth(readAtStart.recordOperationalSuccess(Instant.now()));

        IntegrationConnection now = connections.findByTenantIdAndId(tenant, readAtStart.id()).orElseThrow();
        assertFalse(now.enabled(), "IT's disable stands");
        assertEquals(disabled.configurationVersion(), now.configurationVersion());
        assertEquals(IntegrationHealthStatus.DISABLED, now.healthStatus());
        assertFalse(recorded, "the outcome is about a configuration that is gone, so it is not recorded");
    }

    @Test
    void aSendThatEndsAfterITChangedTheAddressAndSecretKeepsTheNewOnes() {
        TenantId tenant = newTenant("Changed during a send");
        IntegrationConnection readAtStart = destination(tenant, "https://old.example.test/in");
        connections.save(readAtStart);

        IntegrationConnection changed = readAtStart.updateConfiguration(readAtStart.name(), readAtStart.description(),
                readAtStart.purpose(), readAtStart.direction(), readAtStart.providerType(), readAtStart.authenticationType(),
                readAtStart.clientPrincipal(), "https://new.example.test/in", readAtStart.fileShareRoot(),
                "env:LEXAVAULT_SECRET_NEW", false, readAtStart.timeoutSeconds(), readAtStart.retryMaxAttempts(),
                readAtStart.incompleteWindowHours(), readAtStart.maxDocumentsPerIntake(), readAtStart.maxPdfSizeBytes(),
                readAtStart.maxPdfPages(), readAtStart.pollingScheduleType(), readAtStart.pollingIntervalMinutes(),
                readAtStart.pollingLocalTime(), readAtStart.pollingTimeZone(), readAtStart.pollingBatchLimit(),
                readAtStart.acknowledgementMode(), Instant.now());
        connections.save(changed);

        connections.saveHealth(readAtStart.recordOperationalFailure("DELIVERY_IO", Instant.now()));

        IntegrationConnection now = connections.findByTenantIdAndId(tenant, readAtStart.id()).orElseThrow();
        assertEquals("https://new.example.test/in", now.endpoint());
        assertEquals("env:LEXAVAULT_SECRET_NEW", now.secretReference());
        assertNull(now.lastFailureCategory(), "a failure against the old address is not put on the new one");
    }

    @Test
    void anUnchangedConnectionGetsItsHealthAndNothingElse() {
        TenantId tenant = newTenant("Unchanged");
        IntegrationConnection readAtStart = destination(tenant, "https://store.example.test/in");
        connections.save(readAtStart);
        String settingsBefore = settingsRow(readAtStart);

        Instant failedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        assertTrue(connections.saveHealth(readAtStart.recordOperationalFailure("DELIVERY_IO", failedAt)));
        IntegrationConnection failed = connections.findByTenantIdAndId(tenant, readAtStart.id()).orElseThrow();
        assertEquals(IntegrationHealthStatus.DEGRADED, failed.healthStatus());
        assertEquals("DELIVERY_IO", failed.lastFailureCategory());
        assertEquals(failedAt, failed.lastFailureAt().truncatedTo(ChronoUnit.MILLIS));

        Instant okAt = failedAt.plusSeconds(5);
        assertTrue(connections.saveHealth(failed.recordOperationalSuccess(okAt)));
        IntegrationConnection ok = connections.findByTenantIdAndId(tenant, readAtStart.id()).orElseThrow();
        assertEquals(IntegrationHealthStatus.HEALTHY, ok.healthStatus());
        assertNull(ok.lastFailureCategory());
        assertEquals(okAt, ok.lastSuccessAt().truncatedTo(ChronoUnit.MILLIS));
        assertEquals(settingsBefore, settingsRow(readAtStart), "no setting column is written");
    }

    @Test
    void anotherEntitysConnectionIsNeverTouched() {
        TenantId owner = newTenant("Owner");
        TenantId other = newTenant("Other");
        IntegrationConnection theirs = destination(owner, "https://store.example.test/in");
        connections.save(theirs);

        IntegrationConnection forged = destination(other, "https://store.example.test/in");
        // Same id, another entity: a health save names its entity and must find no row.
        IntegrationConnection sameIdOtherEntity = new IntegrationConnection(theirs.id(), other, forged.name(),
                forged.description(), forged.purpose(), forged.direction(), forged.providerType(), forged.authenticationType(),
                forged.clientPrincipal(), forged.endpoint(), forged.fileShareRoot(), forged.secretReference(),
                forged.timeoutSeconds(), forged.retryMaxAttempts(), forged.incompleteWindowHours(),
                forged.maxDocumentsPerIntake(), forged.maxPdfSizeBytes(), forged.maxPdfPages(), forged.pollingScheduleType(),
                forged.pollingIntervalMinutes(), forged.pollingLocalTime(), forged.pollingTimeZone(), forged.pollingBatchLimit(),
                forged.acknowledgementMode(), forged.enabled(), theirs.configurationVersion(), IntegrationHealthStatus.DEGRADED,
                null, Instant.now(), "FORGED", forged.createdAt(), forged.updatedAt(), null, java.util.Set.of());

        assertFalse(connections.saveHealth(sameIdOtherEntity));
        assertNull(connections.findByTenantIdAndId(owner, theirs.id()).orElseThrow().lastFailureCategory());
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static IntegrationConnection destination(TenantId tenant, String endpoint) {
        return IntegrationConnection.create(tenant, "Store " + UUID.randomUUID().toString().substring(0, 6), null,
                IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
                IntegrationAuthenticationType.API_KEY, null, endpoint, null, "env:LEXAVAULT_SECRET_OLD", 5, 1, 24, 10,
                10_000_000L, 100, IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
    }

    private static String settingsRow(IntegrationConnection c) {
        return jdbc.queryForObject("SELECT concat_ws('|', name, endpoint, secret_reference, enabled, configuration_version,"
                + " allowed_hosts, destination_settings, updated_at) FROM integration_connections WHERE id = ?",
                String.class, c.id().value());
    }

    private static TenantId newTenant(String name) {
        TenantId id = TenantId.generate();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug, status, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
                id.value(), name, "conn-" + id.value().toString().substring(0, 8), now, now);
        return id;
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
