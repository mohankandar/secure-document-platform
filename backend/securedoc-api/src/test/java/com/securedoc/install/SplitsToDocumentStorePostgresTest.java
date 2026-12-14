package com.securedoc.install;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.OutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Task 0312 (changelog 118, expand only): a rule's "Also send to the document store" is off for every rule; a case and
 * cycle still have at most one main submission, and may have one SPLITS submission besides; SPLIT_STORE_EXPORT is an
 * allowed job stage. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class SplitsToDocumentStorePostgresTest {

    private static final String RUNTIME_USER = "lv_store_" + UUID.randomUUID().toString().substring(0, 8);
    private static ThrowawayDatabase db;
    private static UUID tenant;
    private static UUID pkg;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("store");
        db.onServer("create role " + RUNTIME_USER + " login password '" + UUID.randomUUID() + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        tenant = UUID.randomUUID();
        pkg = UUID.randomUUID();
        exec("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenant
                + "', 'Store', 'store-" + tenant.toString().substring(0, 8) + "', 'ACTIVE', now(), now())");
        exec("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at, updated_at)"
                + " values ('" + pkg + "', '" + tenant + "', 'MANUAL_UPLOAD', 'PROCESSING', '" + UUID.randomUUID()
                + "', now(), now())");
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    private static void exec(String sql) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    private static String one(String sql) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static void submission(int cycle, String part) throws SQLException {
        exec("insert into delivery_submissions (id, tenant_id, package_id, export_cycle, source_submission_id,"
                + " destination_type, status, attempt_count, created_at, updated_at, part) values ('"
                + UUID.randomUUID() + "', '" + tenant + "', '" + pkg + "', " + cycle + ", '" + UUID.randomUUID()
                + "', 'document-store', 'PENDING', 0, now(), now(), " + (part == null ? "null" : "'" + part + "'")
                + ")");
    }

    @Test
    void theRuleSwitchIsOffByDefaultAndCommented() throws SQLException {
        assertEquals("false", one("select column_default from information_schema.columns"
                + " where table_name = 'routing_rules' and column_name = 'also_to_document_store'"));
        assertEquals("NO", one("select is_nullable from information_schema.columns"
                + " where table_name = 'routing_rules' and column_name = 'also_to_document_store'"));
        assertEquals("1", one("select count(*) from pg_description d join pg_attribute a"
                + " on a.attrelid = d.objoid and a.attnum = d.objsubid"
                + " where d.objoid = 'routing_rules'::regclass and a.attname = 'also_to_document_store'"));
    }

    @Test
    void aCaseAndCycleHaveOneMainSubmissionAndOneSplitsSubmissionAtMost() throws SQLException {
        submission(1, null);
        submission(1, "SPLITS");
        assertThrows(SQLException.class, () -> submission(1, null), "a second main submission of the cycle");
        assertThrows(SQLException.class, () -> submission(1, "SPLITS"), "a second SPLITS submission of the cycle");
        assertThrows(SQLException.class, () -> submission(2, "OTHER"), "only SPLITS is a part");
        submission(2, null);
        assertEquals("3", one("select count(*) from delivery_submissions where package_id = '" + pkg + "' and export_cycle in (1, 2)"));
    }

    @Test
    void aSubmissionRowNamesExactlyOneDocumentOrSplitAndASplitOnce() throws SQLException {
        UUID submission = UUID.randomUUID();
        exec("insert into delivery_submissions (id, tenant_id, package_id, export_cycle, source_submission_id,"
                + " destination_type, status, attempt_count, created_at, updated_at, part) values ('" + submission
                + "', '" + tenant + "', '" + pkg + "', 9, 'sub-" + submission + "', 'document-store', 'PENDING', 0,"
                + " now(), now(), 'SPLITS')");
        assertThrows(SQLException.class, () -> row(submission, "null", "null"), "neither a document nor a split");
        assertThrows(SQLException.class, () -> row(submission, "null", "'" + UUID.randomUUID() + "'"),
                "a split that is not a derived delivery");
        assertEquals("YES", one("select is_nullable from information_schema.columns"
                + " where table_name = 'delivery_submission_documents' and column_name = 'document_id'"));
        assertEquals("1", one("select count(*) from pg_constraint where conname = 'uk_delivery_document_derived_delivery'"));
    }

    private static void row(UUID submission, String documentId, String derivedDeliveryId) throws SQLException {
        exec("insert into delivery_submission_documents (id, submission_id, tenant_id, package_id, document_id,"
                + " derived_delivery_id, source_document_id, file_name, size_bytes, checksum_algorithm, checksum_value,"
                + " acknowledged) values ('" + UUID.randomUUID() + "', '" + submission + "', '" + tenant + "', '" + pkg
                + "', " + documentId + ", " + derivedDeliveryId + ", 'split-" + UUID.randomUUID() + "', 'x.pdf', 1,"
                + " 'SHA-256', 'aa', false)");
    }

    @Test
    void theStorePartIsAnAllowedJobStage() throws SQLException {
        exec("insert into pipeline_jobs (id, tenant_id, stage, package_id, export_cycle, priority, status, attempts,"
                + " next_attempt_at, claim_token, created_at, updated_at) values ('" + UUID.randomUUID() + "', '"
                + tenant + "', 'SPLIT_STORE_EXPORT', '" + pkg + "', 1, 'NORMAL', 'READY', 0, now(), 0, now(), now())");
        assertThrows(SQLException.class, () -> exec("insert into pipeline_jobs (id, tenant_id, stage, package_id,"
                + " export_cycle, priority, status, attempts, next_attempt_at, claim_token, created_at, updated_at)"
                + " values ('" + UUID.randomUUID() + "', '" + tenant + "', 'SPLIT_STORE', '" + pkg
                + "', 1, 'NORMAL', 'READY', 0, now(), 0, now(), now())"));
    }
}
