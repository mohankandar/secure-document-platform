package com.securedoc.install;

import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcBeforeReviewReadings;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0316 (LV-077): migration 116 and its store, on PostgreSQL made by the schema step. A document's pages read clean
 * before review are replaced as a whole, read back per document and entity, and hold page numbers and fingerprints only.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class BeforeReviewReadingsPostgresTest {

    private static ThrowawayDatabase db;
    private static JdbcBeforeReviewReadings store;

    private final TenantId tenant = TenantId.of(UUID.randomUUID());

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("brr");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        store = new JdbcBeforeReviewReadings(new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, db.user, db.password)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void theCleanPagesAreReplacedAsAWholeAndReadBackPerDocumentAndEntity() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        documents(a, b);
        Instant t = Instant.parse("2026-12-09T16:00:00Z");
        assertEquals(java.util.Map.of(), store.cleanPages(tenant, DocumentId.of(a)), "none until stored");

        store.replace(tenant, DocumentId.of(a), java.util.Map.of(2, "a".repeat(64), 5, "b".repeat(64)), t);
        store.replace(tenant, DocumentId.of(b), java.util.Map.of(1, "c".repeat(64)), t);
        assertEquals(java.util.Map.of(2, "a".repeat(64), 5, "b".repeat(64)), store.cleanPages(tenant, DocumentId.of(a)));

        store.replace(tenant, DocumentId.of(a), java.util.Map.of(5, "d".repeat(64)), t);
        assertEquals(java.util.Map.of(5, "d".repeat(64)), store.cleanPages(tenant, DocumentId.of(a)), "replaced whole");
        assertEquals(java.util.Map.of(1, "c".repeat(64)), store.cleanPages(tenant, DocumentId.of(b)), "per document");
        assertEquals(java.util.Map.of(), store.cleanPages(TenantId.of(UUID.randomUUID()), DocumentId.of(b)), "per entity");

        store.replace(tenant, DocumentId.of(a), java.util.Map.of(), t);
        assertEquals(java.util.Map.of(), store.cleanPages(tenant, DocumentId.of(a)), "nothing read clean: nothing kept");
    }

    @Test
    void theTableHoldsPageNumbersAndFingerprintsOnly() throws Exception {
        List<String> columns = new ArrayList<>();
        try (Connection c = db.connect(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "select column_name || ' ' || data_type from information_schema.columns where"
                        + " table_name = 'before_review_page_readings' order by 1")) {
            while (rs.next()) columns.add(rs.getString(1));
        }
        assertEquals(List.of("document_id uuid", "image_fingerprint character varying", "page_number integer",
                "read_at timestamp with time zone", "tenant_id uuid"), columns);
    }

    private void documents(UUID... ids) throws SQLException {
        UUID pkg = UUID.randomUUID();
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenant
                    + "', 'BRR', 'brr-" + tenant + "', 'ACTIVE', now(), now()) on conflict do nothing");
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
