package com.securedoc.install;

import com.securedoc.platform.application.reading.ReadingScope.Tally;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcDocumentReadingStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0263 part 2 (owner 6 Dec 18:43, internal only): migration 107 and the store, on PostgreSQL made by the schema
 * step. A document's reading is PYTHON, STANDARD or MIXED across its steps; its fallback page readings add up; the
 * entity's day count adds up per UTC day and per entity; the new columns and table hold readings and counts only.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class DocumentReadingPostgresTest {

    private static ThrowawayDatabase db;
    private static JdbcDocumentReadingStore store;

    private final TenantId tenant = TenantId.of(UUID.randomUUID());

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("rdg");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        store = new JdbcDocumentReadingStore(new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, db.user, db.password)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void aDocumentsReadingAcrossItsSteps() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
        documents(a, b, c, d);
        assertNull(reading(a), "empty until a page is read");
        Instant t = Instant.parse("2026-12-06T18:00:00Z");

        store.record(tenant, DocumentId.of(a), new Tally(3, 0, 0), t);
        store.record(tenant, DocumentId.of(a), new Tally(2, 0, 0), t);
        assertEquals("PYTHON 0", reading(a));

        store.record(tenant, DocumentId.of(b), new Tally(2, 0, 0), t);
        store.record(tenant, DocumentId.of(b), new Tally(0, 0, 2), t);
        assertEquals("MIXED 2", reading(b), "Text by the service, Find fell back");

        store.record(tenant, DocumentId.of(c), new Tally(0, 0, 4), t);
        assertEquals("STANDARD 4", reading(c), "every page fell back");

        store.record(tenant, DocumentId.of(d), new Tally(0, 5, 0), t);
        assertEquals("STANDARD 0", reading(d), "the platform's reading is standard");

        store.record(tenant, DocumentId.of(d), Tally.NONE, t);
        assertEquals("STANDARD 0", reading(d), "nothing counted changes nothing");
    }

    @Test
    void theDayCountAddsUpPerEntityAndUtcDay() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        documents(a, b);
        Instant evening = Instant.parse("2026-12-06T23:30:00Z");
        store.record(tenant, DocumentId.of(a), new Tally(1, 0, 3), evening);
        store.record(tenant, DocumentId.of(b), new Tally(0, 0, 2), evening.plusSeconds(60));
        store.record(tenant, DocumentId.of(b), new Tally(0, 0, 1), evening.plusSeconds(3600));
        store.record(tenant, DocumentId.of(a), new Tally(4, 0, 0), evening);

        assertEquals(5, store.fallbackPages(tenant, LocalDate.of(2026, 12, 6)));
        assertEquals(1, store.fallbackPages(tenant, LocalDate.of(2026, 12, 7)), "after midnight UTC");
        assertEquals(0, store.fallbackPages(TenantId.of(UUID.randomUUID()), LocalDate.of(2026, 12, 6)), "per entity");
    }

    @Test
    void theNewColumnsHoldReadingsAndCountsOnly() throws Exception {
        List<String> columns = new ArrayList<>();
        try (Connection c = db.connect(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "select table_name || '.' || column_name || ' ' || data_type from information_schema.columns where"
                        + " (table_name = 'documents' and column_name like 'reading%')"
                        + " or table_name = 'reading_fallback_days' order by 1")) {
            while (rs.next()) columns.add(rs.getString(1));
        }
        assertEquals(List.of("documents.reading character varying", "documents.reading_fallback_pages integer",
                "reading_fallback_days.day date", "reading_fallback_days.pages integer",
                "reading_fallback_days.tenant_id uuid"), columns);
    }

    private String reading(UUID document) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "select reading, reading_fallback_pages from documents where id = '" + document + "'")) {
            rs.next();
            return rs.getString(1) == null ? null : rs.getString(1) + " " + rs.getInt(2);
        }
    }

    private void documents(UUID... ids) throws SQLException {
        UUID pkg = UUID.randomUUID();
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenant
                    + "', 'RDG', 'rdg-" + tenant + "', 'ACTIVE', now(), now()) on conflict do nothing");
            s.executeUpdate("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at,"
                    + " updated_at) values ('" + pkg + "', '" + tenant + "', 'MANUAL_UPLOAD', 'PROCESSING', '"
                    + UUID.randomUUID() + "', now(), now())");
            for (UUID document : ids) {
                s.executeUpdate("insert into documents (id, tenant_id, package_id, file_name, mime_type, size_bytes,"
                        + " checksum_algorithm, checksum_value, document_type, status, created_at, updated_at) values ('"
                        + document + "', '" + tenant + "', '" + pkg + "', 'a.pdf', 'application/pdf', 1, 'SHA-256', 'x',"
                        + " 'PDF', 'PROCESSED', now(), now())");
            }
        }
    }
}
