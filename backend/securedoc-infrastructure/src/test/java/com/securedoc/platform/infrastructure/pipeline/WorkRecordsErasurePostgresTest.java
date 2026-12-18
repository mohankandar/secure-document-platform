package com.securedoc.platform.infrastructure.pipeline;

import com.documentplatform.eraselog.EraseHandlers;
import com.documentplatform.eraselog.EraseLog;
import com.documentplatform.eraselog.EraseReplay;
import com.documentplatform.eraselog.Eraser;
import com.documentplatform.eraselog.testkit.InMemoryEraseLogStore;
import com.documentplatform.eraselog.testkit.InMemoryErasePosition;
import com.securedoc.platform.application.port.out.CaseFieldLock;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.application.port.out.WorkRecordsPort;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.erasure.CaseFieldErasure;
import com.securedoc.platform.infrastructure.erasure.LexaVaultEraseHandlers;
import com.securedoc.platform.infrastructure.erasure.LexaVaultErasures;
import com.securedoc.platform.infrastructure.erasure.StoredFileErasure;
import com.securedoc.platform.infrastructure.erasure.WorkRecordsErasure;
import com.securedoc.platform.infrastructure.storage.LocalStorageProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The records about the work are erased after the entity's years, and only then: a case whose files went before the
 * cutoff goes with every row about it (its report rows too), a case still open or waiting for IT stays, and the database
 * itself refuses to delete an audit or redaction row without the erase run's flag or before the entity's years.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class WorkRecordsErasurePostgresTest {
    private static final ErasurePort.Reason RULE = ErasurePort.Reason.rule("record-retention");

    @TempDir Path work;
    private PostgresTestDatabase db;
    private NamedParameterJdbcTemplate jdbc;
    private final TenantId tenant = TenantId.generate();
    private final InMemoryEraseLogStore logStore = new InMemoryEraseLogStore();
    private final InMemoryErasePosition position = new InMemoryErasePosition();
    private WorkRecordsErasure records;
    private LexaVaultErasures erasures;

    @BeforeEach
    void database() throws Exception {
        db = PostgresTestDatabase.migrated("records");
        jdbc = db.jdbc();
        TestRows.tenant(jdbc, tenant);
        ProcessingStorageConfigurationRepository none = (ProcessingStorageConfigurationRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ProcessingStorageConfigurationRepository.class}, (p, m, a) -> List.of());
        LocalStorageProperties storage = new LocalStorageProperties();
        storage.setRootPath(work.resolve("storage").toString());
        StoredFileErasure files = new StoredFileErasure(jdbc.getJdbcTemplate().getDataSource(), none, storage);
        records = new WorkRecordsErasure(jdbc.getJdbcTemplate().getDataSource(), files);
        erasures = new LexaVaultErasures(new Eraser(new EraseLog(logStore, Clock.systemUTC()), position, handlers()),
                jdbc.getJdbcTemplate(), new CaseFieldErasure(jdbc.getJdbcTemplate()), CaseFieldLock.NONE,
                new DataSourceTransactionManager(jdbc.getJdbcTemplate().getDataSource()));
    }

    @AfterEach
    void drop() throws Exception {
        db.close();
    }

    // ------------------------------------------------------------------------------------------- the database's guard

    @Test
    void anOrdinaryRequestCanNeverDeleteAnAuditRowEvenAnOldOne() throws Exception {
        UUID old = audit(null, "8 years");
        try (Connection c = db.connection(); Statement s = c.createStatement()) {
            SQLException refused = assertThrows(SQLException.class, () -> s.execute("delete from audit_records where id = '" + old + "'"));
            assertEquals("42501", refused.getSQLState());
            // Also a statement that would remove nothing: the flag is asked for first.
            assertThrows(SQLException.class, () -> s.execute("delete from audit_records where false"));
        }
        assertEquals(1, count("select count(*) from audit_records where id = '" + old + "'"));
    }

    @Test
    void withTheEraseFlagARowYoungerThanTheEntitysYearsIsStillRefused() throws Exception {
        UUID young = audit(null, "6 years");
        UUID old = audit(null, "8 years");
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) {
                s.execute("select set_config('lexavault.records_erase', 'on', true)");
                SQLException refused = assertThrows(SQLException.class,
                        () -> s.execute("delete from audit_records where id = '" + young + "'"));
                assertEquals("42501", refused.getSQLState(), "the default of 7 years holds");
            }
            c.rollback();
            try (Statement s = c.createStatement()) {
                s.execute("select set_config('lexavault.records_erase', 'on', true)");
                assertEquals(1, s.executeUpdate("delete from audit_records where id = '" + old + "'"));
            }
            c.commit();
        }
        assertEquals(1, count("select count(*) from audit_records where id = '" + young + "'"));
        assertEquals(0, count("select count(*) from audit_records where id = '" + old + "'"));
    }

    @Test
    void theGuardReadsEachEntitysOwnYears() throws Exception {
        years(tenant, 2);
        UUID threeYears = audit(null, "3 years");
        UUID oneYear = audit(null, "1 year");
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) {
                s.execute("select set_config('lexavault.records_erase', 'on', true)");
                assertEquals(1, s.executeUpdate("delete from audit_records where id = '" + threeYears + "'"));
                assertThrows(SQLException.class, () -> s.execute("delete from audit_records where id = '" + oneYear + "'"));
            }
            c.rollback();
        }
        assertEquals(2, count("select count(*) from audit_records where id in ('" + threeYears + "', '" + oneYear + "')"));
    }

    @Test
    void aSessionsOwnTemporaryTableCanNeverStandInForTheEntitysYears() throws Exception {
        UUID today = audit(null, "1 hour");
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) {
                s.execute("create temporary table tenant_lifecycle_policies (tenant_id uuid, record_retention_years integer)");
                s.execute("insert into pg_temp.tenant_lifecycle_policies values ('" + tenant.value() + "', -100)");
                s.execute("select set_config('lexavault.records_erase', 'on', true)");
                assertEquals("42501", assertThrows(SQLException.class,
                        () -> s.execute("delete from audit_records where id = '" + today + "'")).getSQLState());
            }
            c.rollback();
        }
        assertEquals(1, count("select count(*) from audit_records where id = '" + today + "'"));
    }

    @Test
    void redactionRecordsHaveTheSameGuard() throws Exception {
        PackageId kase = endedCase("8 years");
        UUID document = document(kase);
        redactionRecord(kase, document, "8 years");
        try (Connection c = db.connection(); Statement s = c.createStatement()) {
            assertEquals("42501", assertThrows(SQLException.class,
                    () -> s.execute("delete from document_redaction_records where package_id = '" + kase.value() + "'")).getSQLState());
        }
        assertEquals(1, count("select count(*) from document_redaction_records"));
    }

    // ------------------------------------------------------------------------------------------- a case's records

    @Test
    void aCaseWithAVaultEntryOnLegalHoldOrInsideItsMinimumKeepIsNotDue() {
        PackageId held = endedCase("8 years");
        vaultEntry(held, document(held), true, 0);
        PackageId keptLonger = endedCase("8 years");
        vaultEntry(keptLonger, document(keptLonger), false, 36_500);
        PackageId due = endedCase("8 years");
        vaultEntry(due, document(due), false, 30);
        assertEquals(List.of(due), records.dueCases(tenant, records.cutoff(7), 10));
    }

    @Test
    void aCaseWhoseFilesWentBeforeTheCutoffGoesWithEveryRowAboutIt() {
        PackageId due = endedCase("8 years");
        UUID document = document(due);
        finding(document);
        redactionRecord(due, document, "8 years");
        audit(due, "8 years");
        UUID lateView = audit(due, "1 year");
        PackageId recent = endedCase("2 years");
        PackageId waitingForIt = openCase("9 years");
        PackageId openWork = endedCase("8 years");
        job(openWork, "NEEDS_IT");
        assertEquals(4, count("select count(*) from reporting_package_facts where tenant_id = '" + tenant.value() + "'"),
                "the report rows are there to begin with");

        Instant cutoff = records.cutoff(7);
        List<PackageId> dueCases = records.dueCases(tenant, cutoff, 10);
        assertEquals(List.of(due), dueCases, "only the ended case whose files went before the cutoff, with nothing open");
        assertEquals(1, records.due(tenant, cutoff).cases());
        erasures.eraseCaseRecords(tenant, due, cutoff, RULE);

        for (String table : tablesWithACase()) {
            assertEquals(0, count("select count(*) from " + table + " where package_id = '" + due.value() + "'"), table);
        }
        assertEquals(0, count("select count(*) from document_packages where id = '" + due.value() + "'"));
        assertEquals(0, count("select count(*) from findings where document_id = '" + document + "'"));
        assertEquals(1, count("select count(*) from audit_records where case_id = '" + due.value() + "'"),
                "an audit row younger than the cutoff stays for its own years");
        assertEquals(1, count("select count(*) from audit_records where id = '" + lateView + "'"));
        for (PackageId kept : List.of(recent, waitingForIt, openWork)) {
            assertEquals(1, count("select count(*) from document_packages where id = '" + kept.value() + "'"));
            assertEquals(1, count("select count(*) from reporting_package_facts where package_id = '" + kept.value() + "'"));
        }
        assertEquals(1, count("select count(*) from audit_records where action = 'RECORDS_ERASED' and resource_id = '"
                + due.value() + "' and detail like '%kind=case-records%' and detail like '%before=%'"));
    }

    @Test
    void aCaseNoLongerDueIsRefusedBeforeAnythingIsLogged() {
        PackageId open = openCase("9 years");
        Instant cutoff = records.cutoff(7);
        assertThrows(RuntimeException.class, () -> erasures.eraseCaseRecords(tenant, open, cutoff, RULE));
        assertEquals(1, count("select count(*) from document_packages where id = '" + open.value() + "'"));
    }

    @Test
    void erasedRowsThatCameBackWithABackupAreErasedAgainByTheReplay() {
        PackageId due = endedCase("8 years");
        Instant cutoff = records.cutoff(7);
        erasures.eraseCaseRecords(tenant, due, cutoff, RULE);
        assertEquals(0, count("select count(*) from document_packages where id = '" + due.value() + "'"));

        // A restore brings the case back, and the position of the log from before the erasure.
        insertCase(due, "8 years", true);
        new EraseReplay(new EraseLog(logStore, Clock.systemUTC()), new InMemoryErasePosition(), handlers(), Clock.systemUTC()).run();

        assertEquals(0, count("select count(*) from document_packages where id = '" + due.value() + "'"));
    }

    @Test
    void theReplayHonoursAnErasureEvenWhenTheBackupHeldTheCaseAsNotYetDue() {
        PackageId due = endedCase("8 years");
        Instant cutoff = records.cutoff(7);
        erasures.eraseCaseRecords(tenant, due, cutoff, RULE);

        // An older backup brings the case back from before its files went, with work still open on it.
        insertCase(due, "8 years", false);
        job(due, "NEEDS_IT");
        new EraseReplay(new EraseLog(logStore, Clock.systemUTC()), new InMemoryErasePosition(), handlers(), Clock.systemUTC()).run();

        assertEquals(0, count("select count(*) from document_packages where id = '" + due.value() + "'"),
                "a logged erasure is done again whatever the case looked like in the backup");
    }

    @Test
    void oneRunsCutoffIsMovedBackSoNoKindHasMoreRowsThanOneRunTakes() throws Exception {
        for (int i = 0; i < 3; i++) audit(null, (10 + i) + " years");
        Instant cutoff = records.cutoff(7);
        assertEquals(cutoff, records.batchCutoff(tenant, cutoff), "under the limit the entity's cutoff stands");
    }

    @Test
    void pastTheLimitOneRunTakesEveryRowBeforeItsOwnCutoffAndTheNextRunGoesOn() {
        jdbc.update("""
                insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome,
                    correlation_id, detail, occurred_at, created_at)
                select gen_random_uuid(), :t, gen_random_uuid(), 'TEST', 'Test', 'x', 'SUCCESS', gen_random_uuid(), 'test',
                    now() - interval '12 years', now() from generate_series(1, 50000)""", Map.of("t", tenant.value()));
        for (int i = 0; i < 5; i++) audit(null, "9 years");
        Instant cutoff = records.cutoff(7);

        Instant upTo = records.batchCutoff(tenant, cutoff);
        assertTrue(upTo.isBefore(cutoff), "moved back past the oldest 50,000");
        erasures.eraseWorkRecordsBefore(tenant, upTo, RULE);
        assertEquals(5, count("select count(*) from audit_records where action = 'TEST'"), "every row before the run's cutoff went");

        assertEquals(cutoff, records.batchCutoff(tenant, cutoff), "the next run takes the rest");
    }

    @Test
    void rowsThatShareTheOldestTimeAreNeverSplitEvenPastTheLimit() {
        manyAuditRows(50_001, "12 years");
        UUID later = audit(null, "9 years");
        UUID latest = audit(null, "8 years");
        Instant cutoff = records.cutoff(7);

        Instant upTo = records.batchCutoff(tenant, cutoff);
        erasures.eraseWorkRecordsBefore(tenant, upTo, RULE);
        assertEquals(0, count("select count(*) from audit_records where action = 'TEST' and detail = 'many'"),
                "all 50,001 rows of one time go together");
        assertEquals(1, count("select count(*) from audit_records where id = '" + later + "'"),
                "the next time is the run's cutoff, so its row waits");
        assertEquals(1, count("select count(*) from audit_records where id = '" + latest + "'"));
    }

    @Test
    void whenEveryOldRowSharesOneTimeTheEntitysCutoffStands() {
        manyAuditRows(50_001, "12 years");
        Instant cutoff = records.cutoff(7);
        assertEquals(cutoff, records.batchCutoff(tenant, cutoff));
    }

    /** This many audit rows of one time, in one statement. */
    private void manyAuditRows(int rows, String ago) {
        jdbc.update("""
                insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome,
                    correlation_id, detail, occurred_at, created_at)
                select gen_random_uuid(), :t, gen_random_uuid(), 'TEST', 'Test', 'x', 'SUCCESS', gen_random_uuid(), 'many',
                    now() - cast(:ago as interval), now() from generate_series(1, :n)""",
                new MapSqlParameterSource("t", tenant.value()).addValue("ago", ago).addValue("n", rows));
    }

    // ------------------------------------------------------------------------------------------- audit and intake rows

    @Test
    void anEntitysAuditAndIntakeRowsOlderThanTheCutoffGoAndAWaitingCaseKeepsItsHistory() {
        TenantId other = TenantId.generate();
        TestRows.tenant(jdbc, other);
        UUID old = audit(null, "8 years");
        UUID young = audit(null, "6 years");
        PackageId waitingForIt = openCase("9 years");
        UUID waitingHistory = audit(waitingForIt, "8 years");
        UUID othersOld = audit(other, null, "8 years");
        refusal(tenant, "8 years");
        refusal(tenant, "1 year");
        observation(tenant, "8 years");

        Instant cutoff = records.cutoff(7);
        WorkRecordsPort.Due due = records.due(tenant, cutoff);
        assertEquals(1, due.auditRows(), "the waiting case's history is not counted");
        assertEquals(2, due.intakeRows());
        erasures.eraseWorkRecordsBefore(tenant, cutoff, RULE);

        assertEquals(0, count("select count(*) from audit_records where id = '" + old + "'"));
        for (UUID kept : List.of(young, waitingHistory, othersOld)) {
            assertEquals(1, count("select count(*) from audit_records where id = '" + kept + "'"));
        }
        assertEquals(1, count("select count(*) from intake_refusals where tenant_id = '" + tenant.value() + "'"));
        assertEquals(0, count("select count(*) from intake_observations where tenant_id = '" + tenant.value() + "'"));
        assertEquals(0, records.due(tenant, cutoff).auditRows());
        assertEquals(2, count("select count(*) from audit_records where action = 'RECORDS_ERASED'"), "one per kind");
    }

    @Test
    void anOldRowWithNoCaseIdThatNamesACaseOrDocumentStillThereStays() {
        PackageId waitingForIt = openCase("9 years");
        UUID document = document(waitingForIt);
        UUID namesTheCase = auditNaming("DocumentPackage", waitingForIt.value().toString(), "8 years");
        UUID namesItsDocument = auditNaming("Document", document.toString(), "8 years");
        UUID namesAGoneCase = auditNaming("DocumentPackage", UUID.randomUUID().toString(), "8 years");
        UUID namesNoId = auditNaming("ApiRoute", "/api/v1/x", "8 years");

        Instant cutoff = records.cutoff(7);
        assertEquals(2, records.due(tenant, cutoff).auditRows());
        erasures.eraseWorkRecordsBefore(tenant, cutoff, RULE);

        for (UUID kept : List.of(namesTheCase, namesItsDocument)) {
            assertEquals(1, count("select count(*) from audit_records where id = '" + kept + "'"));
        }
        for (UUID gone : List.of(namesAGoneCase, namesNoId)) {
            assertEquals(0, count("select count(*) from audit_records where id = '" + gone + "'"));
        }
    }

    // ------------------------------------------------------------------------------------------- rows

    private EraseHandlers handlers() {
        LexaVaultEraseHandlers handlers = new LexaVaultEraseHandlers();
        return EraseHandlers.of(handlers.caseRecordsEraseHandler(records), handlers.auditBeforeEraseHandler(records),
                handlers.intakeBeforeEraseHandler(records));
    }

    /** Every table with a package_id column, but the licence count and the migration list, which are kept on purpose. */
    private List<String> tablesWithACase() {
        return jdbc.getJdbcTemplate().queryForList("""
                select c.table_name from information_schema.columns c
                  join information_schema.tables t on t.table_name = c.table_name and t.table_schema = c.table_schema
                 where c.table_schema = current_schema() and c.column_name = 'package_id' and t.table_type = 'BASE TABLE'
                   and c.table_name not in ('licence_metered_documents', 'migration_list_items')
                """, String.class);
    }

    /** A case whose files were purged this long ago. */
    private PackageId endedCase(String ago) {
        PackageId kase = PackageId.generate();
        insertCase(kase, ago, true);
        return kase;
    }

    /** A case whose files were never purged (waiting for IT): it is never due. */
    private PackageId openCase(String ago) {
        PackageId kase = PackageId.generate();
        insertCase(kase, ago, false);
        return kase;
    }

    private void insertCase(PackageId kase, String ago, boolean purged) {
        TestRows.packageRow(jdbc, tenant, kase);
        MapSqlParameterSource p = new MapSqlParameterSource("p", kase.value()).addValue("t", tenant.value());
        jdbc.update("update document_packages set status = 'COMPLETED', created_at = now() - cast('" + ago + "' as interval),"
                + " updated_at = now() - cast('" + ago + "' as interval) where id = :p", p);
        jdbc.update("insert into package_lifecycles (package_id, tenant_id, purged_at, updated_at) values (:p, :t, "
                + (purged ? "now() - cast('" + ago + "' as interval)" : "null") + ", now() - cast('" + ago + "' as interval))", p);
    }

    private UUID document(PackageId kase) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO documents (id, tenant_id, package_id, document_type, status, file_name, mime_type, size_bytes,
                                       checksum_algorithm, checksum_value, page_count, created_at, updated_at, version)
                VALUES (:id, :tenant, :pkg, 'OTHER', 'PROCESSED', 'a.pdf', 'application/pdf', 1, 'SHA-256', 'x', 1, now(), now(), 0)
                """, new MapSqlParameterSource("id", id).addValue("tenant", tenant.value()).addValue("pkg", kase.value()));
        jdbc.update("""
                INSERT INTO artifacts (id, tenant_id, document_id, artifact_type, status, mime_type, size_bytes,
                                       checksum_algorithm, checksum_value, created_at, updated_at, version)
                VALUES (gen_random_uuid(), :tenant, :doc, 'REDACTED', 'DELETED', 'application/pdf', 1, 'SHA-256', 'x', now(), now(), 0)
                """, new MapSqlParameterSource("tenant", tenant.value()).addValue("doc", id));
        return id;
    }

    private void finding(UUID document) {
        jdbc.update("""
                insert into findings (id, document_id, entity_type, page_number, start_offset, end_offset, confidence,
                    detector_name, status, detected_at, updated_at, version, tenant_id)
                values (gen_random_uuid(), :d, 'PERSON_NAME', 1, 0, 0, 0.5, 'test', 'CONFIRMED', now(), now(), 0, :t)""",
                new MapSqlParameterSource("d", document).addValue("t", tenant.value()));
    }

    private void redactionRecord(PackageId kase, UUID document, String ago) {
        jdbc.update("""
                insert into document_redaction_records (id, tenant_id, package_id, document_id, export_cycle, page_count,
                    file_sha256, file_checksum_algorithm, file_size, destination, delivered_at, format_version, body,
                    record_sha256, created_at)
                values (gen_random_uuid(), :t, :p, :d, 1, 1, 'x', 'SHA-256', 1, 'FOLDER',
                    now() - cast(:ago as interval), 1, '{}', 'x', now() - cast(:ago as interval))""",
                new MapSqlParameterSource("t", tenant.value()).addValue("p", kase.value()).addValue("d", document)
                        .addValue("ago", ago));
    }

    private void job(PackageId kase, String status) {
        jdbc.update("""
                insert into pipeline_jobs (id, tenant_id, stage, package_id, export_cycle, priority, status, attempts,
                    next_attempt_at, claim_token, created_at, updated_at)
                values (gen_random_uuid(), :t, 'EXPORT', :p, 1, 'NORMAL', :s, 0, now(), 0, now(), now())""",
                new MapSqlParameterSource("t", tenant.value()).addValue("p", kase.value()).addValue("s", status));
    }

    private UUID audit(PackageId kase, String ago) {
        return audit(tenant, kase, ago);
    }

    private UUID audit(TenantId entity, PackageId kase, String ago) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome,
                    correlation_id, detail, occurred_at, created_at, case_id)
                values (:id, :t, gen_random_uuid(), 'TEST', 'Test', 'x', 'SUCCESS', gen_random_uuid(), 'test',
                    now() - cast(:ago as interval), now(), :c)""",
                new MapSqlParameterSource("id", id).addValue("t", entity.value()).addValue("ago", ago)
                        .addValue("c", kase == null ? null : kase.value().toString()));
        return id;
    }

    /** An older audit row: no case id, only the resource it names. */
    private UUID auditNaming(String resourceType, String resourceId, String ago) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome,
                    correlation_id, detail, occurred_at, created_at)
                values (:id, :t, gen_random_uuid(), 'TEST', :type, :rid, 'SUCCESS', gen_random_uuid(), 'test',
                    now() - cast(:ago as interval), now())""",
                new MapSqlParameterSource("id", id).addValue("t", tenant.value()).addValue("ago", ago)
                        .addValue("type", resourceType).addValue("rid", resourceId));
        return id;
    }

    private void vaultEntry(PackageId kase, UUID document, boolean legalHold, long minDays) {
        jdbc.update("""
                insert into vault_entries (id, tenant_id, package_id, document_id, artifact_id, artifact_type,
                    checksum_algorithm, checksum_value, retention_min_days, legal_hold, sealed, registered_at, version)
                select gen_random_uuid(), :t, :p, :d, r.id, 'REDACTED', 'SHA-256', 'x', :min, :hold, false,
                    now() - interval '8 years', 0
                  from artifacts r where r.document_id = :d""",
                new MapSqlParameterSource("t", tenant.value()).addValue("p", kase.value()).addValue("d", document)
                        .addValue("min", minDays).addValue("hold", legalHold));
    }

    private void refusal(TenantId entity, String ago) {
        jdbc.update("insert into intake_refusals (id, tenant_id, source_key, lv_code, kind, occurred_at)"
                        + " values (gen_random_uuid(), :t, 'drop', 'LV-INT-003', 'REFUSED', now() - cast(:ago as interval))",
                new MapSqlParameterSource("t", entity.value()).addValue("ago", ago));
    }

    private void observation(TenantId entity, String ago) {
        jdbc.update("""
                insert into intake_observations (id, tenant_id, source_reference, status, first_seen_at, visible_after, updated_at)
                values (gen_random_uuid(), :t, 'drop-old', 'DUPLICATE', now() - cast(:ago as interval),
                    now() - cast(:ago as interval), now() - cast(:ago as interval))""",
                new MapSqlParameterSource("t", entity.value()).addValue("ago", ago));
    }

    private void years(TenantId entity, int years) {
        jdbc.update("insert into tenant_lifecycle_policies (tenant_id, updated_at, record_retention_years) values (:t, now(), :y)",
                Map.of("t", entity.value(), "y", years));
    }

    private int count(String sql) {
        try {
            return jdbc.queryForObject(sql, Map.of(), Integer.class);
        } catch (DataAccessException e) {
            throw new AssertionError(sql, e);
        }
    }
}
