package com.securedoc.install;

import com.securedoc.platform.application.find.SearchRecord;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcCaseSearchRecords;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.OutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code case_search_records} (changelog 130) on a real PostgreSQL, with the app's own account after the schema step: a
 * search done again adds a row and changes none; the latest row is the document's own entity's; the app's account can
 * never change, delete or empty a row. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class CaseSearchRecordsPostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_sr_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static JdbcCaseSearchRecords records;
    private static JdbcTemplate owner;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("searchrecords");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        records = new JdbcCaseSearchRecords(new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD)));
        owner = new JdbcTemplate(new DriverManagerDataSource(db.url, db.user, db.password));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    private static SearchRecord made(String kindsList) {
        return SearchRecord.of(Map.of("kindsList", kindsList, "visionPrompt", "vision-prompt-v5"),
                Map.of("policy.kindsOn", "SSN,CREDIT_CARD", "install.reading", "PYTHON"));
    }

    @Test
    void aSearchDoneAgainAddsARowAndChangesNone() throws Exception {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        PackageId aCase = PackageId.of(UUID.randomUUID());
        DocumentId document = DocumentId.of(UUID.randomUUID());
        assertEquals(Optional.empty(), records.latest(tenant, document), "searched before records were kept");

        UUID first = records.record(tenant, aCase, document, made("2026.12.1"));
        Thread.sleep(5);
        UUID second = records.record(tenant, aCase, document, made("2026.12.2"));
        assertNotEquals(first, second);
        assertEquals(Optional.of(second), records.latest(tenant, document));

        List<Map<String, Object>> rows = owner.queryForList("select id, engines, settings, format_version"
                + " from case_search_records where document_id = ? order by searched_at", document.value());
        assertEquals(2, rows.size());
        assertEquals(first, rows.get(0).get("id"));
        assertEquals("{\"kindsList\":\"2026.12.1\",\"visionPrompt\":\"vision-prompt-v5\"}", rows.get(0).get("engines"),
                "the first search's row is as it was written");
        assertEquals("{\"install.reading\":\"PYTHON\",\"policy.kindsOn\":\"SSN,CREDIT_CARD\"}",
                rows.get(1).get("settings"));
        assertEquals(1, rows.get(1).get("format_version"));

        assertEquals(Optional.empty(), records.latest(TenantId.of(UUID.randomUUID()), document),
                "another entity finds nothing");
    }

    @Test
    void theAppsAccountCanNeverChangeDeleteOrEmptyARecord() {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        DocumentId document = DocumentId.of(UUID.randomUUID());
        records.record(tenant, PackageId.of(UUID.randomUUID()), document, made("2026.12.1"));
        for (String sql : List.of(
                "update case_search_records set settings = '{}' where document_id = '" + document.value() + "'",
                "delete from case_search_records where document_id = '" + document.value() + "'",
                "truncate case_search_records")) {
            SQLException refused = assertThrows(SQLException.class, () -> asApp(sql), sql);
            assertEquals("42501", refused.getSQLState(), sql); // insufficient privilege
        }
        assertEquals(1, owner.queryForObject("select count(*) from case_search_records where document_id = ?",
                Integer.class, document.value()));
    }

    private static void asApp(String sql) throws SQLException {
        try (Connection c = db.connectAs(RUNTIME_USER, PASSWORD); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }
}
