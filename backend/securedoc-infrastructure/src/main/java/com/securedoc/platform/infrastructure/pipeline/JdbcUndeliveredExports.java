package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.UndeliveredExports;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Task 0115: PostgreSQL reading of cases waiting to deliver after a failure, and the stop of their export jobs. */
@Repository
public class JdbcUndeliveredExports implements UndeliveredExports {

    /** The marker on a job stopped by the 7-day rule (no LV code: nothing failed, the keep period ran out). */
    public static final String STOPPED_DETAIL = "STOPPED_AT_KEEP_LIMIT";

    static final String FAILING_SQL = """
            SELECT j.tenant_id, j.package_id, MIN(j.first_failed_at) AS first_failed_at
              FROM pipeline_jobs j
              LEFT JOIN package_lifecycles l ON l.package_id = j.package_id AND l.tenant_id = j.tenant_id
             WHERE j.stage IN ('EXPORT', 'SPLIT_EXPORT')
               AND j.status NOT IN ('DONE', 'STOPPED')
               AND j.first_failed_at IS NOT NULL
               AND (l.package_id IS NULL OR (l.purged_at IS NULL
                    AND (l.successful_export_cycles = 0 OR l.original_delete_at IS NULL)))
             GROUP BY j.tenant_id, j.package_id
             ORDER BY MIN(j.first_failed_at), j.package_id
             LIMIT :limit
            """;

    static final String STOP_SQL = """
            UPDATE pipeline_jobs
               SET status = 'STOPPED', claim_owner = NULL, claim_until = NULL, last_detail = :detail,
                   updated_at = clock_timestamp()
             WHERE tenant_id = :tenantId AND package_id = :packageId AND stage IN ('EXPORT', 'SPLIT_EXPORT')
               AND status NOT IN ('DONE', 'STOPPED', 'RUNNING')
            """;

    /**
     * The entity's cases not delivered after a failure whose files are still kept: a hold is running, the current batch
     * was not delivered, and a person did not reject or cancel the case (those are not IT's to fix). One {@code ?}: the
     * entity.
     */
    private static final String UNDELIVERED_SQL = "select count(*) from package_lifecycles l join document_packages d"
            + " on d.id = l.package_id and d.tenant_id = l.tenant_id left join tenant_lifecycle_policies p on p.tenant_id = l.tenant_id"
            + " where l.tenant_id = ? and l.purged_at is null and l.technical_hold_until is not null"
            + " and (l.successful_export_cycles = 0 or l.original_delete_at is null) and d.status not in ('REJECTED', 'CANCELLED')";
    /** The keep period for stopped cases as the code reads it (a stored value outside 3 to 7 days counts as the limit). */
    private static final String KEEP_HOURS = "least(greatest(coalesce(p.never_exported_hold_hours, 168), 72), 168)";

    /** IT notice: such cases that have waited a day or more since their failure. */
    public static final String A_DAY_SQL = UNDELIVERED_SQL
            + " and l.technical_hold_until - " + KEEP_HOURS + " * interval '1 hour' + interval '1 day' <= now()";
    /** IT notice, the final warning: such cases whose files are deleted within 24 hours. */
    public static final String DELETION_SOON_SQL = UNDELIVERED_SQL + " and l.technical_hold_until <= now() + interval '1 day'";

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcUndeliveredExports(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Failing> failing(int limit) {
        return jdbc.query(FAILING_SQL, new MapSqlParameterSource("limit", Math.max(1, limit)),
                (rs, n) -> new Failing(TenantId.of(rs.getObject("tenant_id", UUID.class)),
                        PackageId.of(rs.getObject("package_id", UUID.class)),
                        rs.getTimestamp("first_failed_at").toInstant()));
    }

    @Override
    public int stopOpenExports(TenantId tenantId, PackageId packageId) {
        return jdbc.update(STOP_SQL, new MapSqlParameterSource()
                .addValue("tenantId", tenantId.value())
                .addValue("packageId", packageId.value())
                .addValue("detail", STOPPED_DETAIL));
    }
}
