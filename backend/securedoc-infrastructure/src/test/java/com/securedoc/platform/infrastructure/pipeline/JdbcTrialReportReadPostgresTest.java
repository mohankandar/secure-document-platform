package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.TrialReportReadPort;
import com.securedoc.platform.application.review.ReviewReasons;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcTrialReportReadAdapter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0303: the trial report's reads against a real PostgreSQL with every migration applied. Runs only when
 * {@code LEXAVAULT_TEST_PG_URL}, {@code LEXAVAULT_TEST_PG_USER} and {@code LEXAVAULT_TEST_PG_PASSWORD} point at a
 * throwaway database; the normal build skips it. Made-up rows only.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class JdbcTrialReportReadPostgresTest {

    private static final Instant T0 = Instant.parse("2026-12-09T10:00:00Z");
    private static PostgresTestDatabase db;
    private static NamedParameterJdbcTemplate jdbc;

    private final TenantId mine = TenantId.generate();
    private final TenantId other = TenantId.generate();
    private JdbcTrialReportReadAdapter reads;

    @BeforeAll
    static void migrate() throws Exception {
        db = PostgresTestDatabase.migrated("TrialReportRead");
        jdbc = db.jdbc();
    }

    @AfterAll
    static void dropDatabase() throws Exception {
        if (db != null) db.close();
    }

    @BeforeEach
    void setUp() {
        reads = new JdbcTrialReportReadAdapter(jdbc);
        TestRows.tenant(jdbc, mine);
        TestRows.tenant(jdbc, other);
    }

    private UUID kase(TenantId tenant, String status, Instant at) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into document_packages (id, tenant_id, package_type, status, created_by, created_at, updated_at)
                values (:id, :t, 'FOLDER_INTAKE', :s, gen_random_uuid(), :at, :at)""",
                new MapSqlParameterSource("id", id).addValue("t", tenant.value()).addValue("s", status)
                        .addValue("at", Timestamp.from(at)));
        return id;
    }

    private UUID document(TenantId tenant, UUID pkg, int pages, Instant at) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into documents (id, tenant_id, package_id, document_type, status, file_name, mime_type, size_bytes,
                    checksum_algorithm, checksum_value, page_count, created_at, updated_at, version)
                values (:id, :t, :p, 'PDF', 'PROCESSED', 'made-up.pdf', 'application/pdf', 3, 'SHA-256', :sum, :pages, :at, :at, 0)""",
                new MapSqlParameterSource("id", id).addValue("t", tenant.value()).addValue("p", pkg)
                        .addValue("pages", pages).addValue("sum", "a".repeat(64)).addValue("at", Timestamp.from(at)));
        return id;
    }

    private void exported(TenantId tenant, UUID pkg, int cycle, Instant at) {
        jdbc.update("""
                insert into package_export_records (id, tenant_id, package_id, cycle_number, destination_type, exported_at,
                    correlation_id)
                values (gen_random_uuid(), :t, :p, :c, 'local', :at, gen_random_uuid())""",
                new MapSqlParameterSource("t", tenant.value()).addValue("p", pkg).addValue("c", cycle)
                        .addValue("at", Timestamp.from(at)));
    }

    private void job(TenantId tenant, UUID pkg, UUID document, String stage, String status, String code, Instant at) {
        job(tenant, pkg, document, 1, stage, status, code, at);
    }

    private void job(TenantId tenant, UUID pkg, UUID document, int cycle, String stage, String status, String code,
                     Instant at) {
        jdbc.update("""
                insert into pipeline_jobs (id, tenant_id, stage, package_id, document_id, export_cycle, priority, status,
                    attempts, next_attempt_at, claim_token, last_lv_code, created_at, updated_at, page_from, page_to)
                values (gen_random_uuid(), :t, :stage, :p, :d, :cycle, 'NORMAL', :status, 0, now(), 0, :code, :at, :at, 1, 1)""",
                new MapSqlParameterSource("t", tenant.value()).addValue("stage", stage).addValue("p", pkg)
                        .addValue("d", document).addValue("cycle", cycle).addValue("status", status).addValue("code", code)
                        .addValue("at", Timestamp.from(at)));
    }

    private void incident(TenantId tenant, UUID pkg, String reason) {
        jdbc.update("""
                insert into processing_incidents (id, tenant_id, package_id, stage, component, failure_category, reason_code,
                    retryable, attempt_count, correlation_id, status, safe_summary, safe_metadata, first_observed_at,
                    last_observed_at)
                values (gen_random_uuid(), :t, :p, 'REDACTION', 'REDACTION', 'X', :r, false, 1, gen_random_uuid(), 'OPEN',
                    'x', '{}'::jsonb, now(), now())""",
                new MapSqlParameterSource("t", tenant.value()).addValue("p", pkg).addValue("r", reason));
    }

    private void finding(TenantId tenant, UUID document, int page, String kind, String status, String detector,
                         String version, String reason, String reader, String decidedBy) {
        jdbc.update("""
                insert into findings (id, document_id, entity_type, page_number, start_offset, end_offset, confidence,
                    detector_name, detector_version, status, detected_at, updated_at, version, tenant_id, reader,
                    person_reason, decided_by, found_by, held_reason)
                values (gen_random_uuid(), :d, :k, :page, 0, 0, 0.5, :det, :ver, :s, now(), now(), 0, :t, :reader,
                    :reason, :by, 'TEXT', null)""",
                new MapSqlParameterSource("d", document).addValue("k", kind).addValue("page", page)
                        .addValue("det", detector).addValue("ver", version).addValue("s", status)
                        .addValue("t", tenant.value()).addValue("reader", reader).addValue("reason", reason)
                        .addValue("by", decidedBy));
    }

    private void check(TenantId tenant, UUID document, String action, String outcome, String detail) {
        jdbc.update("""
                insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome,
                    correlation_id, detail, occurred_at, created_at)
                values (gen_random_uuid(), :t, gen_random_uuid(), :a, 'Document', :r, :o, gen_random_uuid(), :detail,
                    now(), now())""",
                new MapSqlParameterSource("t", tenant.value()).addValue("a", action).addValue("r", document.toString())
                        .addValue("o", outcome).addValue("detail", detail));
    }

    private void observation(TenantId tenant, String reference, String status, String reason, UUID pkg, Instant at) {
        jdbc.update("""
                insert into intake_observations (id, tenant_id, source_reference, status, reason_code, package_id,
                    first_seen_at, visible_after, updated_at)
                values (gen_random_uuid(), :t, :ref, :s, :r, :p, :at, :at, :at)""",
                new MapSqlParameterSource("t", tenant.value()).addValue("ref", reference).addValue("s", status)
                        .addValue("r", reason).addValue("p", pkg).addValue("at", Timestamp.from(at)));
    }

    @Test
    void casesCarryTheirCountsTheirNewestCodeTheirOpenJobsAndTheirExports() {
        UUID delivered = kase(mine, "COMPLETED", T0.plusSeconds(60));
        UUID d1 = document(mine, delivered, 3, T0.plusSeconds(60));
        UUID d2 = document(mine, delivered, 4, T0.plusSeconds(61));
        exported(mine, delivered, 1, T0.plusSeconds(600));
        exported(mine, delivered, 2, T0.plusSeconds(900));
        UUID stopped = kase(mine, "FAILED", T0.plusSeconds(120));
        UUID s1 = document(mine, stopped, 2, T0.plusSeconds(120));
        job(mine, stopped, s1, "TEXT", "NEEDS_IT", "LV-PRC-012", T0.plusSeconds(130));
        job(mine, stopped, s1, "REDACT", "NEEDS_IT", "LV-RED-005", T0.plusSeconds(140));
        UUID incidentOnly = kase(mine, "FAILED", T0.plusSeconds(150));
        incident(mine, incidentOnly, "VERIFICATION_FAILED");
        UUID working = kase(mine, "APPROVED", T0.plusSeconds(180));
        UUID w1 = document(mine, working, 1, T0.plusSeconds(180));
        job(mine, working, w1, "FIND", "READY", null, T0.plusSeconds(181));
        kase(mine, "COMPLETED", T0.minusSeconds(60));                 // before the trial
        kase(other, "COMPLETED", T0.plusSeconds(60));                 // another entity

        Map<UUID, TrialReportReadPort.CaseRow> rows = reads.cases(mine.value(), T0, T0.plusSeconds(3600)).stream()
                .collect(Collectors.toMap(TrialReportReadPort.CaseRow::id, r -> r));

        assertEquals(4, rows.size(), "the trial's cases of this entity only");
        TrialReportReadPort.CaseRow c = rows.get(delivered);
        assertEquals(2, c.documents());
        assertEquals(7, c.pages());
        assertEquals(2, c.exportRecords());
        assertFalse(c.exportCycleTwice());
        assertEquals(T0.plusSeconds(900), c.lastExportedAt());
        assertEquals("LV-RED-005", rows.get(stopped).stopCode(), "the newest job code");
        assertEquals("VERIFICATION_FAILED", rows.get(incidentOnly).stopCode(), "no job code: the incident reason");
        assertEquals(1, rows.get(working).openJobs());
        assertNull(rows.get(working).lastExportedAt());

        List<TrialReportReadPort.DocumentRow> docs = reads.documents(mine.value(), List.of(delivered));
        docs = docs.stream().sorted(Comparator.comparingInt(TrialReportReadPort.DocumentRow::number)).toList();
        assertEquals(List.of(d1, d2), docs.stream().map(TrialReportReadPort.DocumentRow::id).toList());
        assertEquals(List.of(1, 2), docs.stream().map(TrialReportReadPort.DocumentRow::number).toList());
    }

    @Test
    void findingsChecksDropsAndDoubles() {
        UUID pkg = kase(mine, "IN_REVIEW", T0.plusSeconds(60));
        UUID doc = document(mine, pkg, 2, T0.plusSeconds(60));
        finding(mine, doc, 1, "UNREAD_PAGE", "DETECTED", "vision-page-check", "TEXT_NOT_READABLE", "TEXT_NOT_READABLE",
                "PAGE_CHECK", null);
        finding(mine, doc, 2, "SSN", "REDACTED", "local", "1", null, "PDF_TEXT", "AUTO:CONFIDENCE_POLICY");
        check(mine, doc, "DOCUMENT_FINAL_CHECK", "SUCCESS", "Final check: pages=2, pagesToCheck=1");
        check(mine, doc, "DOCUMENT_REDACTION_VERIFIED", "SUCCESS", "Redaction verified: pages=2");
        check(mine, doc, "FINDING_CONFIRMED", "SUCCESS", "not a check");
        job(mine, pkg, doc, "TEXT", "DONE", null, T0.plusSeconds(70));
        // One job per stage, document and pages in a cycle (ux_pipeline_jobs_identity): a double is a second cycle's.
        job(mine, pkg, doc, 2, "TEXT", "DONE", null, T0.plusSeconds(80));
        observation(mine, "installed/aaa", "REJECTED", "MISSING_FILE", null, T0.plusSeconds(30));
        observation(mine, "installed/bbb", "ACCEPTED", null, pkg, T0.plusSeconds(40));
        observation(mine, "installed/bbb", "ACCEPTED", null, kase(mine, "IN_REVIEW", T0.plusSeconds(41)), T0.plusSeconds(41));
        observation(other, "installed/ccc", "REJECTED", "MISSING_FILE", null, T0.plusSeconds(30));

        List<TrialReportReadPort.FindingRow> findings = reads.findings(mine.value(), List.of(pkg));
        assertEquals(2, findings.size());
        TrialReportReadPort.FindingRow page = findings.stream().filter(f -> f.kind().equals("UNREAD_PAGE")).findFirst()
                .orElseThrow();
        assertEquals(List.of("PAGE_CHECK:TEXT_NOT_READABLE"), ReviewReasons.of(page.waiting()));
        assertEquals("AUTO:CONFIDENCE_POLICY", findings.stream().filter(f -> f.kind().equals("SSN")).findFirst()
                .orElseThrow().decidedBy());

        List<TrialReportReadPort.CheckRow> checks = reads.checks(mine.value(), List.of(pkg));
        assertEquals(2, checks.size(), "the three check actions only");
        assertTrue(checks.stream().allMatch(c -> c.documentId().equals(doc)));

        assertEquals(List.of(new TrialReportReadPort.RefusedDrop("REJECTED", "MISSING_FILE")),
                reads.refusedDrops(mine.value(), T0, T0.plusSeconds(3600)));
        assertEquals(1, reads.dropsWithSeveralCases(mine.value(), T0, T0.plusSeconds(3600)));
        assertEquals(1, reads.stageJobsDoneTwice(mine.value(), List.of(pkg)));
        assertEquals(List.of(), reads.findings(other.value(), List.of(pkg)), "another entity reads nothing");
    }
}
