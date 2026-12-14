package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.TrialReportReadPort;
import com.securedoc.platform.application.review.ReviewReasons;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Task 0303 (R7): the trial report's reads. Every query carries the entity (tenant); none reads a file name, a found
 * value or page text. The rules for where a case ended are the night kit's (task 0299, {@code reconcile.mjs}): the
 * newest LV code on the case's jobs, else its last incident reason; open jobs are READY, RUNNING or WAITING_RETRY.
 */
@Repository
public class JdbcTrialReportReadAdapter implements TrialReportReadPort {

    private static final String CASES = """
            select p.id, p.status, p.created_at,
                   (select count(*) from documents d where d.package_id = p.id) as documents,
                   (select coalesce(sum(d.page_count), 0) from documents d where d.package_id = p.id) as pages,
                   (select count(*) from package_export_records e where e.package_id = p.id) as exports,
                   (select count(*) - count(distinct e.cycle_number) from package_export_records e
                     where e.package_id = p.id) as cycles_twice,
                   (select max(e.exported_at) from package_export_records e where e.package_id = p.id) as last_export,
                   (select j.last_lv_code from pipeline_jobs j
                     where j.package_id = p.id and j.last_lv_code is not null and j.last_lv_code <> ''
                     order by j.updated_at desc limit 1) as job_code,
                   (select max(i.reason_code) from processing_incidents i where i.package_id = p.id) as incident_code,
                   (select count(*) from pipeline_jobs j
                     where j.package_id = p.id and j.status in ('READY', 'RUNNING', 'WAITING_RETRY')) as open_jobs
              from document_packages p
             where p.tenant_id = :tenant and p.created_at >= :from and p.created_at < :to""";

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcTrialReportReadAdapter(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static MapSqlParameterSource period(UUID tenantId, Instant from, Instant to) {
        return new MapSqlParameterSource().addValue("tenant", tenantId).addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(to));
    }

    private static MapSqlParameterSource cases(UUID tenantId, Collection<UUID> packageIds) {
        return new MapSqlParameterSource().addValue("tenant", tenantId).addValue("ids", List.copyOf(packageIds));
    }

    @Override
    public List<CaseRow> cases(UUID tenantId, Instant from, Instant toExclusive) {
        return jdbc.query(CASES, period(tenantId, from, toExclusive), (rs, n) -> {
            String code = rs.getString("job_code");
            if (code == null || code.isBlank()) code = rs.getString("incident_code");
            Timestamp last = rs.getTimestamp("last_export");
            return new CaseRow(rs.getObject("id", UUID.class), rs.getString("status"), rs.getInt("documents"),
                    rs.getInt("pages"), rs.getInt("exports"), rs.getInt("cycles_twice") > 0, code,
                    rs.getInt("open_jobs"), rs.getTimestamp("created_at").toInstant(),
                    last == null ? null : last.toInstant());
        });
    }

    @Override
    public List<RefusedDrop> refusedDrops(UUID tenantId, Instant from, Instant toExclusive) {
        return jdbc.query("""
                select status, reason_code from intake_observations
                 where tenant_id = :tenant and status in ('REJECTED', 'DUPLICATE') and package_id is null
                   and first_seen_at >= :from and first_seen_at < :to""", period(tenantId, from, toExclusive),
                (rs, n) -> new RefusedDrop(rs.getString("status"), rs.getString("reason_code")));
    }

    @Override
    public int dropsWithSeveralCases(UUID tenantId, Instant from, Instant toExclusive) {
        Integer n = jdbc.queryForObject("""
                select count(*) from (
                  select source_reference from intake_observations
                   where tenant_id = :tenant and package_id is not null
                     and first_seen_at >= :from and first_seen_at < :to
                   group by source_reference having count(distinct package_id) > 1) x""",
                period(tenantId, from, toExclusive), Integer.class);
        return n == null ? 0 : n;
    }

    @Override
    public List<DocumentRow> documents(UUID tenantId, Collection<UUID> packageIds) {
        if (packageIds.isEmpty()) return List.of();
        return jdbc.query("""
                select id, package_id, coalesce(page_count, 0) as pages,
                       row_number() over (partition by package_id order by created_at, id) as number
                  from documents where tenant_id = :tenant and package_id in (:ids)""", cases(tenantId, packageIds),
                (rs, n) -> new DocumentRow(rs.getObject("id", UUID.class), rs.getObject("package_id", UUID.class),
                        rs.getInt("number"), rs.getInt("pages")));
    }

    @Override
    public List<FindingRow> findings(UUID tenantId, Collection<UUID> packageIds) {
        if (packageIds.isEmpty()) return List.of();
        return jdbc.query("""
                select f.document_id, f.page_number, f.entity_type, f.status, f.found_by, f.decided_by, f.held_reason,
                       f.detector_name, f.detector_version, f.person_reason, f.reader
                  from findings f join documents d on d.id = f.document_id
                 where f.tenant_id = :tenant and d.tenant_id = :tenant and d.package_id in (:ids)""",
                cases(tenantId, packageIds),
                (rs, n) -> new FindingRow(rs.getObject("document_id", UUID.class), rs.getInt("page_number"),
                        rs.getString("entity_type"), rs.getString("status"), rs.getString("found_by"),
                        rs.getString("decided_by"), rs.getString("held_reason"),
                        new ReviewReasons.Waiting(rs.getString("entity_type"), rs.getString("detector_name"),
                                rs.getString("detector_version"), rs.getString("person_reason"),
                                rs.getString("reader"))));
    }

    @Override
    public List<CheckRow> checks(UUID tenantId, Collection<UUID> packageIds) {
        if (packageIds.isEmpty()) return List.of();
        return jdbc.query("""
                select a.resource_id, a.action, a.outcome, a.detail from audit_records a
                 where a.tenant_id = :tenant and a.resource_type = 'Document'
                   and a.action in ('DOCUMENT_REDACTION_VERIFIED', 'DOCUMENT_FINAL_CHECK', 'DOCUMENT_SECOND_CHECK')
                   and a.resource_id in (select d.id::text from documents d
                                          where d.tenant_id = :tenant and d.package_id in (:ids))""",
                cases(tenantId, packageIds),
                (rs, n) -> new CheckRow(UUID.fromString(rs.getString("resource_id")), rs.getString("action"),
                        rs.getString("outcome"), rs.getString("detail")));
    }

    @Override
    public int stageJobsDoneTwice(UUID tenantId, Collection<UUID> packageIds) {
        if (packageIds.isEmpty()) return 0;
        Integer n = jdbc.queryForObject("""
                select count(*) from (
                  select 1 from pipeline_jobs
                   where tenant_id = :tenant and package_id in (:ids) and stage in ('TEXT', 'FIND', 'REDACT')
                   group by document_id, stage, page_from having count(*) > 1) x""",
                cases(tenantId, packageIds), Integer.class);
        return n == null ? 0 : n;
    }
}
