package com.securedoc.install;

import com.securedoc.platform.application.port.out.SenderCertificateStore;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.certificates.JdbcSenderCertificateStore;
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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0309b part 2 (changelog 122): the sender certificates a receiving connection accepts, as the app's runtime user
 * (DML only). The switch is off for every connection; one CURRENT and one NEXT at most; a next one is accepted from its
 * switch time; switches and discards keep their numbered history; the job switches at the time; no column can hold a
 * certificate, a key or a name. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class SenderCertificateStorePostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_sc_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static JdbcSenderCertificateStore store;
    private static final TenantId TENANT = TenantId.of(UUID.randomUUID());
    private static final TenantId OTHER = TenantId.of(UUID.randomUUID());
    private static final String A = "a".repeat(64), B = "b".repeat(64), C = "c".repeat(64);

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("senders");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            for (TenantId t : List.of(TENANT, OTHER)) {
                s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + t.value()
                        + "', 'Senders', 'senders-" + t.value() + "', 'ACTIVE', now(), now())");
            }
        }
        store = new JdbcSenderCertificateStore(new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @Test
    void offByDefaultAndNothingIsAskedUntilSwitchedOn() throws SQLException {
        IntegrationConnectionId connection = connection();
        Instant now = now();
        assertFalse(store.required(TENANT, connection));
        store.add(TENANT, connection, A, now.minusSeconds(60), now.plus(Duration.ofDays(90)), null, "it", now);
        assertNull(store.acceptedIfRequired(TENANT, connection, now), "switch off: nothing asked");
        assertTrue(store.setRequired(TENANT, connection, true, "it", now));
        assertEquals(Set.of(A), store.acceptedIfRequired(TENANT, connection, now));
        // Another entity sees nothing and changes nothing.
        assertFalse(store.required(OTHER, connection));
        assertFalse(store.setRequired(OTHER, connection, false, "it", now));
        assertNull(store.acceptedIfRequired(OTHER, connection, now));
        assertTrue(store.list(OTHER, connection).isEmpty());
        assertTrue(store.history(OTHER, connection).isEmpty());
        assertTrue(store.setRequired(TENANT, connection, true, "it", now), "no change, no new history row");
        assertEquals(List.of("ADDED", "REQUIRED"), kinds(connection));
    }

    @Test
    void theNextIsAcceptedFromItsSwitchTimeAndTheJobMakesItCurrent() throws SQLException {
        IntegrationConnectionId connection = connection();
        Instant now = now();
        Instant at = now.plus(Duration.ofHours(2));
        store.add(TENANT, connection, A, now.minusSeconds(60), now.plus(Duration.ofDays(90)), null, "it", now);
        store.setRequired(TENANT, connection, true, "it", now);
        SenderCertificateStore.View next = store.add(TENANT, connection, B, now.minusSeconds(60), now.plus(Duration.ofDays(400)),
                at, "it", now);
        assertEquals("NEXT", next.state());
        assertEquals(at, next.switchAt());
        assertEquals(Set.of(A), store.acceptedIfRequired(TENANT, connection, now));
        assertEquals(Set.of(A, B), store.acceptedIfRequired(TENANT, connection, at), "from its time, before the job runs");

        // A third is refused while a next one waits; the same fingerprint twice is refused.
        assertEquals("NEXT_EXISTS", assertThrows(SenderCertificateStore.Refused.class, () -> store.add(TENANT, connection, C,
                now, now.plus(Duration.ofDays(9)), null, "it", now)).reason());
        assertEquals("ALREADY_ACCEPTED", assertThrows(SenderCertificateStore.Refused.class, () -> store.add(TENANT, connection, A,
                now, now.plus(Duration.ofDays(9)), null, "it", now)).reason());

        assertTrue(store.switchDue(now).stream().noneMatch(v -> v.id().equals(next.id())));
        List<SenderCertificateStore.View> switched = store.switchDue(at);
        assertTrue(switched.stream().anyMatch(v -> v.id().equals(next.id()) && "CURRENT".equals(v.state())));
        assertEquals(Set.of(B), store.acceptedIfRequired(TENANT, connection, at));
        assertTrue(store.list(TENANT, connection).stream().anyMatch(v -> v.sha256().equals(A) && "RETIRED".equals(v.state())
                && v.retiredAt().equals(at)));
        assertEquals(List.of("ADDED", "REQUIRED", "ADDED", "SWITCH_SCHEDULED", "SWITCHED_AT_TIME"), kinds(connection));
        assertEquals(JdbcSenderCertificateStore.BY_JOB, store.history(TENANT, connection).get(4).by());
    }

    @Test
    void switchByHandScheduleAndDiscard() throws SQLException {
        IntegrationConnectionId connection = connection();
        Instant now = now();
        store.add(TENANT, connection, A, now.minusSeconds(60), now.plus(Duration.ofDays(90)), null, "it", now);
        assertEquals("NO_NEXT", assertThrows(SenderCertificateStore.Refused.class,
                () -> store.switchNow(TENANT, connection, "it", now)).reason());
        store.add(TENANT, connection, B, now.minusSeconds(60), now.plus(Duration.ofDays(90)), null, "it", now);
        assertEquals("SWITCH_IN_PAST", assertThrows(SenderCertificateStore.Refused.class,
                () -> store.scheduleSwitch(TENANT, connection, now.minusSeconds(1), "it", now)).reason());
        assertNotNull(store.scheduleSwitch(TENANT, connection, now.plusSeconds(600), "it", now).switchAt());
        SenderCertificateStore.View discarded = store.discardNext(TENANT, connection, "it", now);
        assertEquals("RETIRED", discarded.state());
        assertNull(discarded.switchAt());
        store.add(TENANT, connection, C, now.minusSeconds(60), now.plus(Duration.ofDays(90)), null, "it", now);
        SenderCertificateStore.View current = store.switchNow(TENANT, connection, "it", now);
        assertEquals(C, current.sha256());
        assertEquals("CURRENT", current.state());
        assertEquals(1, store.list(TENANT, connection).stream().filter(v -> "CURRENT".equals(v.state())).count());
        assertEquals(List.of("ADDED", "ADDED", "SWITCH_SCHEDULED", "NEXT_DISCARDED", "ADDED", "SWITCHED"), kinds(connection));
        assertEquals(List.of(1, 2, 3, 4, 5, 6), store.history(TENANT, connection).stream().map(SenderCertificateStore.Change::version).toList());
    }

    @Test
    void endedCertificatesAreRefusedAndNotAccepted() throws SQLException {
        IntegrationConnectionId connection = connection();
        Instant now = now();
        assertEquals("ENDED", assertThrows(SenderCertificateStore.Refused.class, () -> store.add(TENANT, connection, A,
                now.minus(Duration.ofDays(9)), now.minusSeconds(1), null, "it", now)).reason());
        store.add(TENANT, connection, A, now.minusSeconds(60), now.plus(Duration.ofDays(2)), null, "it", now);
        store.setRequired(TENANT, connection, true, "it", now);
        assertEquals(Set.of(), store.acceptedIfRequired(TENANT, connection, now.plus(Duration.ofDays(3))),
                "ended: required but nothing accepted");
        List<SenderCertificateStore.Expiring> soon = store.expiring(now).stream()
                .filter(e -> e.connectionId().equals(connection.value())).toList();
        assertEquals(1, soon.size());
        assertEquals(7, soon.get(0).threshold());
        assertFalse(soon.get(0).expired());
        assertTrue(store.expiring(now.plus(Duration.ofDays(3))).stream()
                .anyMatch(e -> e.connectionId().equals(connection.value()) && e.expired()));
    }

    @Test
    void thereIsNeverASecondCurrentCertificate() throws SQLException {
        IntegrationConnectionId connection = connection();
        store.add(TENANT, connection, A, now().minusSeconds(60), now().plus(Duration.ofDays(9)), null, "it", now());
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate("insert into integration_sender_certificates (id, "
                    + "connection_id, tenant_id, state, sha256, valid_from, valid_to, added_by, added_at) values ('"
                    + UUID.randomUUID() + "', '" + connection.value() + "', '" + TENANT.value() + "', 'CURRENT', '" + B
                    + "', now(), now() + interval '1 day', 'it', now())"));
        }
    }

    @Test
    void noColumnCanHoldACertificateKeyOrName() throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement();
             var rs = s.executeQuery("select column_name from information_schema.columns where table_name in "
                     + "('integration_sender_certificates', 'integration_sender_certificate_changes')")) {
            int n = 0;
            while (rs.next()) {
                n++;
                String column = rs.getString(1);
                assertTrue(!column.contains("pem") && !column.contains("key") && !column.contains("subject")
                        && !column.contains("issuer") && !column.contains("password") && !column.contains("serial"), column);
            }
            assertEquals(18, n);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static List<String> kinds(IntegrationConnectionId connection) {
        return store.history(TENANT, connection).stream().map(SenderCertificateStore.Change::kind).toList();
    }

    private static IntegrationConnectionId connection() throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into integration_connections (id, tenant_id, name, purpose, direction, provider_type,"
                    + " authentication_type, endpoint, timeout_seconds, retry_max_attempts, acknowledgement_mode, enabled,"
                    + " configuration_version, health_status, created_at, updated_at) values ('" + id + "', '"
                    + TENANT.value() + "', 'Sender " + id + "', 'INGESTION_SOURCE', 'INBOUND', 'PUSH_API', 'NONE',"
                    + " null, 60, 2, 'NONE', true, 1, 'HEALTHY', now(), now())");
        }
        return IntegrationConnectionId.of(id);
    }
}
