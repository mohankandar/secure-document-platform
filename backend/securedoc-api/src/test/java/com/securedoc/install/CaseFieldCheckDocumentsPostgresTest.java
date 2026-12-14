package com.securedoc.install;

import com.securedoc.platform.application.port.out.CaseFieldCheckStore.State;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Result;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Source;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcCaseFieldCheckStore;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0156: migration 102 and the store, on PostgreSQL made by the schema step. Each document's result of a check is
 * kept with its check, the first record of a batch stands, a result the table doesn't know is refused, rows go with
 * their case, and the table has no column a value could be put in. Old checks (no rows) still read.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class CaseFieldCheckDocumentsPostgresTest {

    private static ThrowawayDatabase db;
    private static JdbcCaseFieldCheckStore store;

    private final TenantId tenant = TenantId.of(UUID.randomUUID());

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("cfcd");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        store = new JdbcCaseFieldCheckStore(new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, db.user, db.password)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void eachDocumentsResultIsKeptWithItsCheckAndTheFirstRecordStands() throws Exception {
        PackageId pkg = PackageId.of(UUID.randomUUID());
        UUID note = UUID.randomUUID();
        UUID scan = UUID.randomUUID();
        caseWithDocuments(pkg, note, scan);
        Map<String, Outcome> outcomes = new LinkedHashMap<>();
        outcomes.put("contract_number", Outcome.MATCHES);
        outcomes.put("member_number", Outcome.NOT_PRINTED);
        store.record(tenant, pkg, 1, State.CLEAR, outcomes, Instant.now());
        store.recordDocuments(tenant, pkg, 1, List.of(
                new DocumentResult(note, "contract_number", Result.MATCHES, Source.TYPED, 1, null),
                new DocumentResult(scan, "contract_number", Result.CLOSE, Source.OCR, 2, "610050223800"),
                new DocumentResult(note, "member_number", Result.NOT_PRINTED, null, null, null)));
        // A second gate run adds nothing.
        store.recordDocuments(tenant, pkg, 1, List.of(
                new DocumentResult(scan, "contract_number", Result.DIFFERENT, Source.OCR, 2, null)));

        List<DocumentResult> read = store.documents(tenant, pkg, 1);
        assertEquals(3, read.size());
        DocumentResult close = read.stream().filter(r -> r.documentId().equals(scan)).findFirst().orElseThrow();
        assertEquals(Result.CLOSE, close.result());
        assertEquals(Source.OCR, close.source());
        assertEquals(2, close.page());
        assertNull(close.found(), "the found value is never stored");
        DocumentResult notPrinted = read.stream().filter(r -> r.fieldKey().equals("member_number")).findFirst().orElseThrow();
        assertNull(notPrinted.source());
        assertNull(notPrinted.page());
        assertEquals(outcomes, store.find(tenant, pkg, 1).orElseThrow().outcomes(), "the new outcome names read back");
    }

    @Test
    void task0268_aClearOrDecidedCheckIsHeldAgainWithMissingAndAHeldOneIsNotTouched() throws Exception {
        PackageId pkg = PackageId.of(UUID.randomUUID());
        caseWithDocuments(pkg, UUID.randomUUID());
        store.record(tenant, pkg, 1, State.HELD, Map.of("contract_number", Outcome.DIFFERENT), Instant.now());
        assertTrue(store.decide(tenant, pkg, 1, State.KEPT, com.securedoc.platform.domain.identity.ActorId.generate(),
                Instant.now()));
        Map<String, Outcome> again = new LinkedHashMap<>();
        again.put("contract_number", Outcome.MATCHES);
        again.put("loan_reference", Outcome.MISSING);
        assertTrue(store.holdAgain(tenant, pkg, 1, again, Instant.now()));
        var stored = store.find(tenant, pkg, 1).orElseThrow();
        assertEquals(State.HELD, stored.state());
        assertEquals(again, stored.outcomes(), "MISSING is stored and read back like the other outcomes");
        assertTrue(store.held(tenant).contains(pkg));
        assertFalse(store.holdAgain(tenant, pkg, 1, again, Instant.now()), "already held: nothing changes");
        assertFalse(store.holdAgain(tenant, pkg, 2, again, Instant.now()), "no check for that batch");
    }

    @Test
    void anOldCheckWithoutDocumentRowsStillReads() throws Exception {
        PackageId pkg = PackageId.of(UUID.randomUUID());
        caseWithDocuments(pkg, UUID.randomUUID());
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into case_field_checks (id, tenant_id, package_id, batch_number, state, outcomes,"
                    + " checked_at) values ('" + UUID.randomUUID() + "', '" + tenant + "', '" + pkg + "', 0, 'HELD',"
                    + " 'contract_number=LOOKS_ALIKE,member_number=NOT_FOUND', now())");
        }
        var stored = store.find(tenant, pkg, 0).orElseThrow();
        assertEquals(Outcome.LOOKS_ALIKE, stored.outcomes().get("contract_number"));
        assertTrue(stored.outcomes().get("member_number").holds());
        assertTrue(store.documents(tenant, pkg, 0).isEmpty());
    }

    @Test
    void aResultTheTableDoesNotKnowIsRefusedAndRowsGoWithTheirCase() throws Exception {
        PackageId pkg = PackageId.of(UUID.randomUUID());
        UUID document = UUID.randomUUID();
        caseWithDocuments(pkg, document);
        store.record(tenant, pkg, 0, State.HELD, Map.of("contract_number", Outcome.DIFFERENT), Instant.now());
        store.recordDocuments(tenant, pkg, 0, List.of(
                new DocumentResult(document, "contract_number", Result.DIFFERENT, Source.TYPED, 1, "610077441200")));
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate("update case_field_check_documents set result = 'LOOKS_ALIKE'"
                    + " where document_id = '" + document + "'"), "ck_case_field_check_documents_result");
            // A case is erased document first, then the case (documents do not cascade from document_packages).
            s.executeUpdate("delete from documents where package_id = '" + pkg + "'");
            try (ResultSet rs = s.executeQuery("select count(*) from case_field_check_documents where document_id = '"
                    + document + "'")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "a document's rows go with it");
            }
            store.recordDocuments(tenant, pkg, 0, List.of()); // nothing to write: no error
            s.executeUpdate("delete from document_packages where id = '" + pkg + "'");
            try (ResultSet rs = s.executeQuery("select count(*) from case_field_checks where package_id = '" + pkg + "'")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "the case's check went with it");
            }
        }
    }

    @Test
    void theTableHasNoColumnForAValueAndEveryColumnIsDescribed() throws Exception {
        List<String> columns = new ArrayList<>();
        try (Connection c = db.connect(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("select a.attname, col_description(a.attrelid, a.attnum) from pg_attribute a"
                     + " where a.attrelid = 'case_field_check_documents'::regclass and a.attnum > 0 and not a.attisdropped")) {
            while (rs.next()) {
                columns.add(rs.getString(1));
                assertFalse(rs.getString(2) == null || rs.getString(2).isBlank(), rs.getString(1) + " has no comment");
            }
        }
        assertEquals(List.of("id", "tenant_id", "check_id", "document_id", "field_key", "result", "source", "page_number"),
                columns);
    }

    private void caseWithDocuments(PackageId pkg, UUID... documents) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenant
                    + "', 'CFCD', 'cfcd-" + tenant + "', 'ACTIVE', now(), now()) on conflict do nothing");
            s.executeUpdate("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at,"
                    + " updated_at) values ('" + pkg + "', '" + tenant + "', 'MANUAL_UPLOAD', 'PROCESSING', '"
                    + UUID.randomUUID() + "', now(), now())");
            for (UUID document : documents) {
                s.executeUpdate("insert into documents (id, tenant_id, package_id, file_name, mime_type, size_bytes,"
                        + " checksum_algorithm, checksum_value, document_type, status, created_at, updated_at) values ('"
                        + document + "', '" + tenant + "', '" + pkg + "', 'a.pdf', 'application/pdf', 1, 'SHA-256', 'x',"
                        + " 'PDF', 'PROCESSED', now(), now())");
            }
        }
    }
}
