package com.securedoc.install;

import com.securedoc.platform.application.port.out.LabelSpellingStore.Count;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcLabelSpellingStore;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0168 part 3a: migration 104 and the store, on PostgreSQL made by the schema step. A spelling counts each document
 * once, counts per entity and kind, keeps its count when a document is erased, and the tables have no column a value
 * could be put in.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class LabelSpellingCountsPostgresTest {

    private static ThrowawayDatabase db;
    private static JdbcLabelSpellingStore store;

    private final TenantId tenant = TenantId.of(UUID.randomUUID());

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("lsc");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        store = new JdbcLabelSpellingStore(new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, db.user, db.password)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void eachDocumentCountsOncePerSpellingAndKind() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        documents(a, b, c);
        Instant t = Instant.parse("2026-12-02T12:00:00Z");
        assertTrue(store.countRedact(tenant, EntityType.DATE_OF_BIRTH, "dob", DocumentId.of(a), t));
        assertFalse(store.countRedact(tenant, EntityType.DATE_OF_BIRTH, "dob", DocumentId.of(a), t.plusSeconds(1)),
                "a second item in the same document does not count");
        assertTrue(store.countRedact(tenant, EntityType.DATE_OF_BIRTH, "dob", DocumentId.of(b), t.plusSeconds(60)));
        assertTrue(store.countRedact(tenant, EntityType.CREDIT_SCORE, "dob", DocumentId.of(c), t), "another kind");
        assertTrue(store.countRedact(tenant, EntityType.DATE_OF_BIRTH, "birth dt code", DocumentId.of(c), t));

        List<Count> counts = store.counts(tenant);
        assertEquals(new Count(EntityType.DATE_OF_BIRTH, "dob", 2, t.plusSeconds(60)), counts.getFirst());
        assertEquals(3, counts.size());
        assertEquals(List.of(), store.counts(TenantId.of(UUID.randomUUID())), "per entity");
    }

    @Test
    void theCountStaysWhenItsDocumentIsErased() throws Exception {
        UUID a = UUID.randomUUID();
        documents(a);
        Instant t = Instant.now();
        store.countRedact(tenant, EntityType.SSN, "soc sec acct", DocumentId.of(a), t);
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("delete from documents where id = '" + a + "'");
            try (ResultSet rs = s.executeQuery("select count(*) from label_spelling_documents where document_id = '"
                    + a + "'")) {
                rs.next();
                assertEquals(0, rs.getInt(1), "the document's row goes with it");
            }
        }
        assertEquals(1, store.counts(tenant).getFirst().documents(), "the count stays");
    }

    @Test
    void theTablesHoldNoColumnForAValue() throws Exception {
        List<String> columns = new ArrayList<>();
        try (Connection c = db.connect(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "select table_name || '.' || column_name from information_schema.columns where table_name in"
                        + " ('label_spelling_counts', 'label_spelling_documents') order by 1")) {
            while (rs.next()) columns.add(rs.getString(1));
        }
        assertEquals(List.of("label_spelling_counts.documents", "label_spelling_counts.entity_type",
                "label_spelling_counts.last_seen_at", "label_spelling_counts.spelling", "label_spelling_counts.tenant_id",
                "label_spelling_documents.counted_at", "label_spelling_documents.document_id",
                "label_spelling_documents.entity_type", "label_spelling_documents.spelling",
                "label_spelling_documents.tenant_id"), columns);
    }

    private void documents(UUID... ids) throws SQLException {
        UUID pkg = UUID.randomUUID();
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenant
                    + "', 'LSC', 'lsc-" + tenant + "', 'ACTIVE', now(), now()) on conflict do nothing");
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
