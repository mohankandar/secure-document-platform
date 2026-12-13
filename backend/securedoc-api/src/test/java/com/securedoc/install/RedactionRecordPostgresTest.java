package com.securedoc.install;

import com.securedoc.platform.application.record.RedactionRecord;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcRedactionRecordRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.OutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0294 (R7, migration 109) on a real PostgreSQL: after the schema step the app's own account may add and read
 * redaction records, never change or delete one; one record per document and delivery cycle; the three decision
 * columns are on findings. Throwaway server only (LEXAVAULT_TEST_PG_URL); the database and roles are made and dropped here.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class RedactionRecordPostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_rr_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static JdbcRedactionRecordRepository repo;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("record");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        repo = new JdbcRedactionRecordRepository(new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    private static RedactionRecord record(UUID tenant, UUID document, int cycle) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return new RedactionRecord(UUID.randomUUID(), tenant, UUID.randomUUID(), document, cycle, 3, "ab".repeat(32),
                "SHA-256", 1234L, "LOCAL_FOLDER", now, RedactionRecord.FORMAT_VERSION, "{\"format\":1,\"items\":[]}",
                "cd".repeat(32), now);
    }

    private static void asApp(String sql) throws SQLException {
        try (Connection c = db.connectAs(RUNTIME_USER, PASSWORD); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    @Test
    void theAppAddsAndReadsARecordOfItsOwnEntityOnly() {
        UUID tenant = UUID.randomUUID();
        UUID document = UUID.randomUUID();
        RedactionRecord r = record(tenant, document, 1);
        repo.add(r);
        assertTrue(repo.exists(tenant, document, 1));
        assertFalse(repo.exists(tenant, document, 2));
        List<RedactionRecord> found = repo.ofDocument(tenant, document);
        assertEquals(1, found.size());
        assertEquals(r, found.get(0));
        assertEquals(List.of(r), repo.ofCase(tenant, r.packageId()));
        assertTrue(repo.ofDocument(UUID.randomUUID(), document).isEmpty(), "another entity finds nothing");
        assertFalse(repo.exists(UUID.randomUUID(), document, 1));
    }

    @Test
    void task0362TheLeakPlaybookFindsAnEntitysRecordsByDeclaredDocumentType() {
        // Leak playbook step 2 (GAP 2b): "which documents of this type were delivered", from the record body only.
        UUID tenant = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID loan = UUID.randomUUID();
        UUID payslip = UUID.randomUUID();
        UUID untyped = UUID.randomUUID();
        UUID otherEntity = UUID.randomUUID();
        for (Object[] row : new Object[][] {{tenant, loan, "{\"format\":1,\"documentType\":\"Loan File\",\"items\":[]}"},
                {tenant, payslip, "{\"format\":1,\"documentType\":\"Payslip\",\"items\":[]}"},
                {tenant, untyped, "{\"format\":1,\"items\":[]}"},
                {UUID.randomUUID(), otherEntity, "{\"format\":1,\"documentType\":\"Loan File\",\"items\":[]}"}}) {
            repo.add(new RedactionRecord(UUID.randomUUID(), (UUID) row[0], UUID.randomUUID(), (UUID) row[1], 1, 3,
                    "ab".repeat(32), "SHA-256", 1234L, "LOCAL_FOLDER", now, RedactionRecord.FORMAT_VERSION,
                    (String) row[2], "cd".repeat(32), now));
        }
        NamedParameterJdbcTemplate app = new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD));
        List<UUID> found = app.queryForList("select document_id from document_redaction_records"
                        + " where tenant_id = :tenant and body::jsonb ->> 'documentType' = :type",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("tenant", tenant).addValue("type", "Loan File"),
                UUID.class);
        assertEquals(List.of(loan), found, "this entity's Loan File only; no untyped record, no other entity's");
    }

    @Test
    void aSecondRecordForTheSameDeliveryIsRefusedAndARedeliveryGetsItsOwn() {
        UUID tenant = UUID.randomUUID();
        UUID document = UUID.randomUUID();
        repo.add(record(tenant, document, 1));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> repo.add(record(tenant, document, 1)));
        repo.add(record(tenant, document, 2));
        assertEquals(List.of(2, 1), repo.ofDocument(tenant, document).stream().map(RedactionRecord::exportCycle).toList());
    }

    @Test
    void theAppsAccountCanNeverChangeDeleteOrEmptyARecord() {
        UUID tenant = UUID.randomUUID();
        UUID document = UUID.randomUUID();
        repo.add(record(tenant, document, 1));
        for (String sql : List.of(
                "update document_redaction_records set body = '{}' where document_id = '" + document + "'",
                "delete from document_redaction_records where document_id = '" + document + "'",
                "truncate document_redaction_records")) {
            SQLException refused = assertThrows(SQLException.class, () -> asApp(sql), sql);
            assertEquals("42501", refused.getSQLState(), sql); // insufficient privilege
        }
        assertTrue(repo.exists(tenant, document, 1));
    }

    @Test
    void findingsCarryTheThreeDecisionColumnsEmptyForOldRows() throws SQLException {
        Set<String> columns = new TreeSet<>();
        try (Connection c = db.connect(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("select column_name from information_schema.columns where table_name = 'findings'"
                     + " and column_name in ('decided_by', 'decided_at', 'held_reason')")) {
            while (rs.next()) columns.add(rs.getString(1));
        }
        assertEquals(new TreeSet<>(Set.of("decided_at", "decided_by", "held_reason")), columns);
    }
}
