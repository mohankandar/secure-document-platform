package com.securedoc.install;

import com.securedoc.platform.api.lifecycle.ClientCertificateScheduler;
import com.securedoc.platform.api.platform.RunOnce;
import com.securedoc.platform.application.port.out.ClientCertificatePort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditRecord;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0309: the client certificate job against the real audit table. A switch the library made at its set time is
 * audited as the system in the certificate's entity; a certificate near its end is recorded once per threshold, however
 * often the job runs, and a new threshold is recorded again. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class ClientCertificateSchedulerPostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_ccs_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final UUID TENANT = UUID.randomUUID();
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("certjob");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + TENANT
                    + "', 'Cert job', 'cert-job', 'ACTIVE', now(), now())");
        }
        jdbc = new JdbcTemplate(new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @Test
    void aTimedSwitchIsAuditedAsTheSystemInItsEntity() throws SQLException {
        UUID connection = connection();
        UUID certificate = certificate(connection);
        List<ClientCertificatePort.View> due = List.of(new ClientCertificatePort.View(certificate, "CURRENT", "CN=c",
                "CN=ca", "01", "ab".repeat(32), Instant.now().minusSeconds(60), Instant.now().plusSeconds(86400),
                "file:LEXAVAULT_SECRET_X_KS", "1", null, "it", Instant.now(), null));
        job(due, List.of()).clientCertificates();

        List<String> details = jdbc.queryForList("select detail from audit_records where tenant_id = ? and action = ?"
                + " and resource_id = ? and actor_id = '00000000-0000-0000-0000-000000000000'", String.class, TENANT,
                "INTEGRATION_CLIENT_CERTIFICATE_CHANGED", connection.toString());
        assertEquals(1, details.size());
        assertTrue(details.get(0).startsWith("change=switched-at-time,state=CURRENT,sha256=" + "ab".repeat(32)),
                details.get(0));
    }

    @Test
    void anEndingCertificateIsRecordedOncePerThreshold() throws SQLException {
        UUID connection = connection();
        String sha = "cd".repeat(32);
        Instant end = Instant.now().plusSeconds(86400L * 6);
        var at7 = new ClientCertificatePort.Expiring(connection, TENANT, "CURRENT", sha, end, 7, 6, false);
        job(List.of(), List.of(at7)).clientCertificates();
        job(List.of(), List.of(at7)).clientCertificates();
        assertEquals(1, expiring(connection));

        // The next threshold, and the end itself, are each told once more.
        var at1 = new ClientCertificatePort.Expiring(connection, TENANT, "CURRENT", sha, end, 1, 1, false);
        var ended = new ClientCertificatePort.Expiring(connection, TENANT, "CURRENT", sha, end, 0, 0, true);
        job(List.of(), List.of(at7, at1, ended)).clientCertificates();
        job(List.of(), List.of(at7, at1, ended)).clientCertificates();
        assertEquals(3, expiring(connection));

        // Another certificate on the same connection has its own records.
        var other = new ClientCertificatePort.Expiring(connection, TENANT, "NEXT", "ef".repeat(32), end, 7, 6, false);
        job(List.of(), List.of(other)).clientCertificates();
        assertEquals(4, expiring(connection));
    }

    /**
     * Task 0309b part 2: the sender certificates go through the same round, marked certificate=sender, told once per
     * threshold; a failing client-certificate side never holds them up.
     */
    @Test
    void senderCertificatesAreSwitchedAndToldInTheSameRoundEvenWhenTheOtherSideFails() throws SQLException {
        UUID connection = connection();
        String sha = "5e".repeat(32);
        Instant end = Instant.now().plusSeconds(86400L * 20);
        var switched = new com.securedoc.platform.application.port.out.SenderCertificateStore.View(UUID.randomUUID(),
                connection, TENANT, "CURRENT", sha, Instant.now().minusSeconds(60), end, null, "it", Instant.now(), null);
        var at30 = new com.securedoc.platform.application.port.out.SenderCertificateStore.Expiring(connection, TENANT,
                "CURRENT", sha, end, 30, 20, false);
        com.securedoc.platform.application.port.out.SenderCertificateStore senders =
                (com.securedoc.platform.application.port.out.SenderCertificateStore) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {com.securedoc.platform.application.port.out.SenderCertificateStore.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "switchDue" -> List.of(switched);
                            case "expiring" -> List.of(at30);
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
        ClientCertificatePort failing = (ClientCertificatePort) Proxy.newProxyInstance(
                ClientCertificatePort.class.getClassLoader(), new Class<?>[] {ClientCertificatePort.class},
                (proxy, method, args) -> {
                    throw new IllegalStateException("client side down");
                });
        for (int run = 0; run < 2; run++) {
            ClientCertificateScheduler job = new ClientCertificateScheduler(failing,
                    new AuditService(ClientCertificateSchedulerPostgresTest::insert), jdbc, RunOnce.everyServer());
            job.setSenders(senders);
            job.clientCertificates();
        }
        List<String> changed = jdbc.queryForList("select detail from audit_records where tenant_id = ? and action = ?"
                + " and resource_id = ?", String.class, TENANT, "INTEGRATION_CLIENT_CERTIFICATE_CHANGED", connection.toString());
        assertEquals(2, changed.size(), "a switch is told each time the store says it switched one");
        assertTrue(changed.get(0).startsWith("certificate=sender,change=switched-at-time,state=CURRENT,sha256=" + sha));
        assertEquals(1, expiring(connection), "the 30-day warning once");
        assertTrue(jdbc.queryForObject("select detail from audit_records where tenant_id = ? and action = ? and resource_id = ?",
                String.class, TENANT, "INTEGRATION_CLIENT_CERTIFICATE_EXPIRING", connection.toString())
                .startsWith("certificate=sender,state=CURRENT,sha256=" + sha + ",threshold=30,"));
    }

    // ---------------------------------------------------------------- helpers

    private static ClientCertificateScheduler job(List<ClientCertificatePort.View> due,
                                                  List<ClientCertificatePort.Expiring> expiring) {
        ClientCertificatePort port = (ClientCertificatePort) Proxy.newProxyInstance(
                ClientCertificatePort.class.getClassLoader(), new Class<?>[] {ClientCertificatePort.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "switchDue" -> due;
                    case "expiring" -> expiring;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return new ClientCertificateScheduler(port, new AuditService(ClientCertificateSchedulerPostgresTest::insert),
                jdbc, RunOnce.everyServer());
    }

    /** What the app's audit adapter writes, as the runtime user. */
    private static void insert(AuditRecord r) {
        jdbc.update("insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome,"
                        + " correlation_id, detail, occurred_at, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())",
                r.id(), r.tenantId().value(), r.actorId().value(), r.action().name(), r.resourceType(), r.resourceId(),
                r.outcome().name(), r.correlationId().value(), r.detail(), Timestamp.from(r.timestamp()));
    }

    private static long expiring(UUID connection) {
        return jdbc.queryForObject("select count(*) from audit_records where tenant_id = ? and action = ?"
                + " and resource_id = ?", Long.class, TENANT, "INTEGRATION_CLIENT_CERTIFICATE_EXPIRING", connection.toString());
    }

    private static UUID connection() throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into integration_connections (id, tenant_id, name, purpose, direction, provider_type,"
                    + " authentication_type, endpoint, timeout_seconds, retry_max_attempts, acknowledgement_mode, enabled,"
                    + " configuration_version, health_status, created_at, updated_at) values ('" + id + "', '" + TENANT
                    + "', 'Job " + id + "', 'DOCUMENT_STORE_DELIVERY', 'OUTBOUND', 'HTTP_API', 'MTLS',"
                    + " 'https://store.example.test', 60, 2, 'SUBMISSION_ACK', false, 1, 'DISABLED', now(), now())");
        }
        return id;
    }

    private static UUID certificate(UUID connection) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into integration_client_certificates (id, connection_id, tenant_id, product, state,"
                    + " subject, issuer, serial, sha256, valid_from, valid_to, keystore_path, keystore_password_ref,"
                    + " keystore_alias, added_by, added_at) values ('" + id + "', '" + connection + "', '" + TENANT
                    + "', 'LEXAVAULT', 'CURRENT', 'CN=c', 'CN=ca', '01', '" + "ab".repeat(32) + "', now(),"
                    + " now() + interval '1 day', '/secrets/ks', 'int/" + TENANT + "/env:LEXAVAULT_SECRET_X_PASS', '1', 'it',"
                    + " now())");
        }
        return id;
    }
}
