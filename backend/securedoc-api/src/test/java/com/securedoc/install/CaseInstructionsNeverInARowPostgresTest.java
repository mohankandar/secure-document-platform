package com.securedoc.install;

import com.securedoc.platform.api.find.SearchRecordFromSettings;
import com.securedoc.platform.application.intake.CaseInstructionsService;
import com.securedoc.platform.application.port.out.PackageLifecycleRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TransactionPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcCaseSearchRecords;
import com.securedoc.platform.infrastructure.pipeline.JdbcCaseInstructionsRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Case instructions are free text a customer writes and may hold a name or a number. They are kept only as a file of the
 * case, never in a database row: not in {@code case_instructions} (which points to the file), not in the search record
 * written for the case's documents ({@code case_search_records}, which names only whether the entity's setting is on),
 * not in an audit record. Proven on a throwaway PostgreSQL the install's schema step made: after instructions holding a
 * made-up SSN are kept and a search is recorded, no text column of any table holds the number, in any of its forms.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class CaseInstructionsNeverInARowPostgresTest {

    private static final String SSN = "078-05-1120";
    private static final String INSTRUCTIONS = "Borrower Jane Q. Sample, SSN " + SSN
            + ". Call her before the file is sent.";

    private static ThrowawayDatabase db;

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("instructions");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void aCaseInstructionHoldingAnSsnNeverAppearsInARow() throws Exception {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        PackageId aCase = PackageId.of(UUID.randomUUID());
        DocumentId document = DocumentId.of(UUID.randomUUID());
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenant
                    + "', 'Made-up entity', 'made-up-" + tenant + "', 'ACTIVE', now(), now())");
            s.executeUpdate("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at,"
                    + " updated_at) values ('" + aCase + "', '" + tenant + "', 'MANUAL_UPLOAD', 'PROCESSING', '"
                    + UUID.randomUUID() + "', now(), now())");
            s.executeUpdate("insert into documents (id, tenant_id, package_id, file_name, mime_type, size_bytes,"
                    + " checksum_algorithm, checksum_value, document_type, status, created_at, updated_at) values ('"
                    + document + "', '" + tenant + "', '" + aCase + "', 'a.pdf', 'application/pdf', 1, 'SHA-256', 'x',"
                    + " 'PDF', 'DETECTING', now(), now())");
        }
        NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, db.user, db.password));
        TenantRedactionPolicyRepository policies = new OnePolicy(new TenantRedactionPolicy(tenant, Set.of(EntityType.SSN),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, VisionSettings.DEFAULTS, false, true));
        Files files = new Files();
        List<AuditRecord> audits = new CopyOnWriteArrayList<>();
        CaseInstructionsService instructions = new CaseInstructionsService(new JdbcCaseInstructionsRepository(jdbc), files,
                mock(PackageRepository.class), policies, mock(PackageLifecycleRepository.class), TransactionPort.DIRECT,
                new AuditService(audits::add));

        instructions.atIntake(tenant, ActorId.of(UUID.randomUUID()), aCase, INSTRUCTIONS, CorrelationId.generate());
        new JdbcCaseSearchRecords(jdbc).record(tenant, aCase, document,
                new SearchRecordFromSettings(new MockEnvironment(), policies, "1.0.0").now(tenant));

        // Kept, and kept only as the case's file: otherwise the search below proves nothing.
        assertEquals(INSTRUCTIONS, instructions.find(tenant, aCase).orElseThrow().text());
        assertEquals(1, files.count(), "one file of the case");
        assertEquals(1, rows("case_instructions"), "the row that points to the file");
        assertEquals(1, rows("case_search_records"), "the search record");
        assertTrue(!audits.isEmpty(), "the change is audited");

        List<String> forms = List.of(SSN, SSN.replace("-", ""), "Jane Q. Sample", "Call her before");
        List<String> found = new ArrayList<>();
        try (Connection c = db.connect()) {
            for (String[] column : textColumns(c)) {
                for (String form : forms) {
                    try (PreparedStatement q = c.prepareStatement("select count(*) from \"" + column[0] + "\" where \""
                            + column[1] + "\"::text ilike ?")) {
                        q.setString(1, "%" + form + "%");
                        try (ResultSet rs = q.executeQuery()) {
                            rs.next();
                            if (rs.getLong(1) > 0) found.add(column[0] + "." + column[1] + " holds \"" + form + "\"");
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), found, "the instructions' text is in no row");
        for (AuditRecord audit : audits) {
            for (String form : forms) assertTrue(!audit.toString().contains(form), "audit record holds " + form);
        }
    }

    /**
     * Every text-like column (character types, json, jsonb, arrays) of every table of the schema, read case-blind; the schema
     * may hold no column of a type the scan cannot read.
     */
    private static List<String[]> textColumns(Connection c) throws SQLException {
        List<String[]> columns = new ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("select c.table_name, c.column_name"
                + " from information_schema.columns c join information_schema.tables t"
                + " on t.table_schema = c.table_schema and t.table_name = c.table_name"
                + " where c.table_schema = current_schema() and t.table_type = 'BASE TABLE'"
                + " and c.data_type in ('text', 'character varying', 'character', 'json', 'jsonb', 'ARRAY')")) {
            while (rs.next()) columns.add(new String[]{rs.getString(1), rs.getString(2)});
        }
        assertTrue(columns.size() > 100, "the schema's text columns were read: " + columns.size());
        // A column of a type the scan does not read (citext or another custom type) would hold text unseen.
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("select c.table_name || '.' || c.column_name"
                + " from information_schema.columns c where c.table_schema = current_schema()"
                + " and c.data_type = 'USER-DEFINED'")) {
            List<String> unread = new ArrayList<>();
            while (rs.next()) unread.add(rs.getString(1));
            assertEquals(List.of(), unread, "columns the scan cannot read: add their type to the scan");
        }
        return columns;
    }

    private static long rows(String table) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("select count(*) from " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private record OnePolicy(TenantRedactionPolicy policy) implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) { return Optional.of(policy); }
        @Override public void save(TenantRedactionPolicy policy) { }
    }

    /** The processing storage, in memory: where the instructions' text is kept. */
    private static final class Files implements StoragePort {
        private final Map<String, byte[]> files = new ConcurrentHashMap<>();

        @Override public ArtifactStorageReference store(TenantId tenant, String path, InputStream content, long size,
                                                        String mime) {
            try {
                files.put(path, content.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return ArtifactStorageReference.local(path);
        }

        @Override public InputStream retrieve(ArtifactStorageReference reference) {
            return new ByteArrayInputStream(files.get(reference.key()));
        }

        @Override public void delete(ArtifactStorageReference reference) {
            files.remove(reference.key());
        }

        int count() {
            return files.size();
        }
    }
}
