package com.securedoc.install;

import com.documentplatform.integration.credential.CredentialChange;
import com.documentplatform.integration.credential.CredentialSource;
import com.documentplatform.integration.credential.CredentialState;
import com.documentplatform.integration.credential.KeystoreRef;
import com.documentplatform.integration.credential.StoredCredential;
import com.documentplatform.integration.store.IntegrationStore;
import com.documentplatform.notifications.secret.SecretRef;
import com.documentplatform.outbound.CertificateInfo;
import com.securedoc.platform.infrastructure.certificates.JdbcClientCertificateStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.OutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0309 (changelog 117): the client certificate store over LexaVault's own tables, as the app's runtime user (DML
 * only): one CURRENT and one NEXT at most, numbered changes, a stale change refused, a retired one never changed, and
 * no column that could hold a key or a password's value. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class ClientCertificateStorePostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_cc_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static JdbcClientCertificateStore store;
    private static final UUID TENANT = UUID.randomUUID();

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("certs");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + TENANT
                    + "', 'Certs', 'certs', 'ACTIVE', now(), now())");
        }
        store = new JdbcClientCertificateStore(new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @Test
    void addSwitchAndRetireAreKeptWithTheirHistory() throws SQLException {
        UUID connection = connection();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        StoredCredential first = row(connection, CredentialState.CURRENT, "aa", null, null, now);
        store.save(0, change(connection, 1, CredentialChange.Kind.KEYSTORE_SET, first, now), List.of(first));
        StoredCredential next = row(connection, CredentialState.NEXT, "bb", now.plusSeconds(3600), null, now);
        store.save(1, change(connection, 2, CredentialChange.Kind.KEYSTORE_SET, next, now), List.of(next));
        assertEquals(2, store.version(connection));
        assertEquals(2, store.active().stream().filter(r -> r.integrationId().equals(connection)).count());

        // A change numbered from a stale read is refused.
        assertThrows(IntegrationStore.Conflict.class, () -> store.save(1,
                change(connection, 2, CredentialChange.Kind.SWITCHED, next, now), List.of(next)));

        StoredCredential retired = row(connection, CredentialState.RETIRED, "aa", null, now, now, first.id());
        StoredCredential current = row(connection, CredentialState.CURRENT, "bb", null, null, now, next.id());
        store.save(2, change(connection, 3, CredentialChange.Kind.SWITCHED, current, now), List.of(current, retired));
        List<StoredCredential> all = store.list(connection);
        StoredCredential wasFirst = all.stream().filter(r -> r.id().equals(first.id())).findFirst().orElseThrow();
        StoredCredential wasNext = all.stream().filter(r -> r.id().equals(next.id())).findFirst().orElseThrow();
        assertEquals(CredentialState.RETIRED, wasFirst.state());
        assertEquals(now, wasFirst.retiredAt());
        assertEquals(CredentialState.CURRENT, wasNext.state());
        assertNull(wasNext.switchAt());
        assertTrue(wasFirst.keystore().path().endsWith("file-" + connection));
        assertEquals("int/" + TENANT + "/env:LEXAVAULT_SECRET_X_PASS", wasFirst.keystore().password().value());
        assertEquals(List.of(CredentialChange.Kind.KEYSTORE_SET, CredentialChange.Kind.KEYSTORE_SET,
                CredentialChange.Kind.SWITCHED), store.history(connection).stream().map(CredentialChange::kind).toList());
        assertEquals(TENANT, store.history(connection).get(0).entity());

        // A retired certificate never changes again.
        StoredCredential revived = row(connection, CredentialState.NEXT, "aa", null, null, now, first.id());
        assertThrows(IntegrationStore.Conflict.class, () -> store.save(3,
                change(connection, 4, CredentialChange.Kind.KEYSTORE_SET, revived, now), List.of(revived)));
        assertEquals(3, store.version(connection));
    }

    @Test
    void thereIsNeverASecondCurrentCertificate() throws SQLException {
        UUID connection = connection();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        StoredCredential first = row(connection, CredentialState.CURRENT, "cc", null, null, now);
        store.save(0, change(connection, 1, CredentialChange.Kind.KEYSTORE_SET, first, now), List.of(first));
        StoredCredential second = row(connection, CredentialState.CURRENT, "dd", null, null, now);
        assertThrows(IntegrationStore.Conflict.class, () -> store.save(1,
                change(connection, 2, CredentialChange.Kind.KEYSTORE_SET, second, now), List.of(second)));
        assertEquals(1, store.list(connection).size());
    }

    @Test
    void noColumnCanHoldACertificateKeyOrPasswordValue() throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement();
             var rs = s.executeQuery("select column_name from information_schema.columns where table_name in "
                     + "('integration_client_certificates', 'integration_client_certificate_changes')")) {
            while (rs.next()) {
                String column = rs.getString(1);
                assertTrue(!column.contains("sealed") && !column.equals("password") && !column.contains("private")
                        && !column.equals("pem"), column);
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private static UUID connection() throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into integration_connections (id, tenant_id, name, purpose, direction, provider_type,"
                    + " authentication_type, endpoint, timeout_seconds, retry_max_attempts, acknowledgement_mode, enabled,"
                    + " configuration_version, health_status, created_at, updated_at) values ('" + id + "', '" + TENANT
                    + "', 'Store " + id + "', 'DOCUMENT_STORE_DELIVERY', 'OUTBOUND', 'HTTP_API', 'MTLS',"
                    + " 'https://store.example.test', 60, 2, 'SUBMISSION_ACK', false, 1, 'DISABLED', now(), now())");
        }
        return id;
    }

    private static StoredCredential row(UUID connection, CredentialState state, String sha, Instant switchAt,
                                        Instant retiredAt, Instant now) {
        return row(connection, state, sha, switchAt, retiredAt, now, UUID.randomUUID());
    }

    private static StoredCredential row(UUID connection, CredentialState state, String sha, Instant switchAt,
                                        Instant retiredAt, Instant now, UUID id) {
        return new StoredCredential(id, connection, TENANT, "LEXAVAULT", state, CredentialSource.KEYSTORE,
                new CertificateInfo("CN=client-" + sha, "CN=ca", "0" + sha, sha.repeat(32), now.minusSeconds(60),
                        now.plusSeconds(86400 * 30L)),
                null, new KeystoreRef(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "file-" + connection)
                        .toAbsolutePath().toString(), SecretRef.of("int/" + TENANT + "/env:LEXAVAULT_SECRET_X_PASS"), "client"),
                switchAt, "it-admin", now, retiredAt);
    }

    private static CredentialChange change(UUID connection, int version, CredentialChange.Kind kind, StoredCredential about,
                                           Instant now) {
        return new CredentialChange(connection, TENANT, "LEXAVAULT", version, kind, about.id(), about.info().sha256(),
                "it-admin", now);
    }
}
