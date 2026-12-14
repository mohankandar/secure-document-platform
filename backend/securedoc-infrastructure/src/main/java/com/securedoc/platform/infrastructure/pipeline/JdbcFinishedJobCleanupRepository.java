package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.FinishedJobCleanupPort;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.SqlTypeValue;
import org.springframework.jdbc.core.StatementCreatorUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.jdbc.core.namedparam.ParsedSql;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * PostgreSQL clean-up of finished pipeline jobs and cleared reachability alerts (task 0034). No transaction around
 * the batches: each delete commits on its own, so a large backlog never holds the table for long.
 *
 * <p>The job delete is per tenant so it uses {@code idx_pipeline_jobs_tenant_status (tenant_id, status, updated_at)}
 * from migration 043; no new index is needed.
 */
@Repository
public class JdbcFinishedJobCleanupRepository implements FinishedJobCleanupPort {

    /**
     * One batch of the tenant's finished jobs older than the cut-off, oldest first. Kept whatever their age:
     * <ul>
     *   <li>the case's final retention purge has not run ({@code package_lifecycles.purged_at} is null or missing);</li>
     *   <li>a redacted or split copy of the case is still stored (a split copy can outlive the final purge);</li>
     *   <li>the case still has an open job of any stage;</li>
     *   <li>a DONE job of a case still on the Cases list (it makes the case show "Exported").</li>
     * </ul>
     * Rows another session holds are skipped ({@code SKIP LOCKED}) and taken next time.
     */
    /** The case-level rules, for one job {@code j} (each a scalar subquery, so the planner keeps it a per-row check). */
    private static final String CASE_RULES = """
                     AND (SELECT EXISTS (SELECT 1 FROM package_lifecycles l
                                          WHERE l.package_id = j.package_id AND l.tenant_id = j.tenant_id
                                            AND l.purged_at IS NOT NULL))
                     AND NOT (SELECT EXISTS (SELECT 1 FROM pipeline_jobs o
                                              WHERE o.tenant_id = j.tenant_id AND o.package_id = j.package_id
                                                AND o.status NOT IN ('DONE', 'STOPPED')))
                     AND NOT (SELECT EXISTS (SELECT 1 FROM documents d
                                               JOIN artifacts a ON a.document_id = d.id
                                              WHERE d.package_id = j.package_id
                                                AND a.artifact_type IN ('REDACTED', 'DERIVED_REDACTED')
                                                AND a.status <> 'DELETED'))
            """;

    /** A DONE job counts only once its case is off the Cases list; a STOPPED job does not change what the case shows. */
    private static final String HIDDEN = """
                     AND (SELECT EXISTS (SELECT 1 FROM document_packages p
                                          WHERE p.id = j.package_id AND p.tenant_id = j.tenant_id
                                            AND p.dashboard_hidden_at IS NOT NULL))
            """;

    /**
     * One batch of the tenant's finished jobs older than the cut-off, oldest first. Kept whatever their age:
     * <ul>
     *   <li>the case's final retention purge has not run ({@code package_lifecycles.purged_at} is null or missing);</li>
     *   <li>a redacted or split copy of the case is still stored (a split copy can outlive the final purge);</li>
     *   <li>the case still has an open job of any stage;</li>
     *   <li>a DONE job of a case still on the Cases list (it makes the case show "Exported").</li>
     * </ul>
     *
     * <p>Task 0347: each status is read oldest first from {@code idx_pipeline_jobs_tenant_status}, the two streams are
     * merged, and the case rules are checked job by job only until the batch is full. The statement before 0347 found
     * every eligible job, checked each case once per job and only then took the batch: 0346 measured 2 to 3 seconds
     * a batch at 258,000 eligible jobs; this one 25 ms for the same 1,000 jobs. The final select locks the chosen
     * jobs and checks their own status and age again; a job another session holds is skipped
     * ({@code SKIP LOCKED}) and taken next time.
     */
    static final String DELETE_FINISHED_JOBS_SQL = """
            DELETE FROM pipeline_jobs
             WHERE id IN (
                SELECT k.id
                  FROM pipeline_jobs k
                 WHERE k.id IN (
                        SELECT c.id
                          FROM ((SELECT j.id, j.updated_at
                                   FROM pipeline_jobs j
                                  WHERE j.tenant_id = :tenantId AND j.status = 'DONE' AND j.updated_at < :cutoff
            %1$s%2$s
                                  ORDER BY j.updated_at)
                                UNION ALL
                                (SELECT j.id, j.updated_at
                                   FROM pipeline_jobs j
                                  WHERE j.tenant_id = :tenantId AND j.status = 'STOPPED' AND j.updated_at < :cutoff
            %1$s
                                  ORDER BY j.updated_at)) c
                         ORDER BY c.updated_at, c.id
                         LIMIT :limit)
                   AND k.tenant_id = :tenantId
                   AND k.status IN ('DONE', 'STOPPED')
                   AND k.updated_at < :cutoff
                 FOR UPDATE SKIP LOCKED)
            """.formatted(CASE_RULES.stripTrailing(), HIDDEN.stripTrailing());

    static final String DELETE_CLEARED_ALERTS_SQL = """
            DELETE FROM export_reachability_alerts
             WHERE tenant_id = :tenantId
               AND state = 'CLEARED'
               AND cleared_at IS NOT NULL
               AND cleared_at < :cutoff
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcFinishedJobCleanupRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<TenantId> tenantIds() {
        return jdbc.query("SELECT id FROM tenants ORDER BY id", new MapSqlParameterSource(),
                (rs, n) -> TenantId.of(rs.getObject("id", UUID.class)));
    }

    @Override
    public int deleteFinishedJobs(TenantId tenantId, Instant cutoff, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId.value())
                .addValue("cutoff", Timestamp.from(cutoff))
                .addValue("limit", Math.max(1, limit));
        ParsedSql parsed = NamedParameterUtils.parseSqlStatement(DELETE_FINISHED_JOBS_SQL);
        String sql = NamedParameterUtils.substituteNamedParameters(parsed, params);
        Object[] values = NamedParameterUtils.buildValueArray(parsed, params, null);
        Integer removed = jdbc.getJdbcTemplate().execute((ConnectionCallback<Integer>) c -> withoutJit(c, sql, values));
        return removed == null ? 0 : removed;
    }

    /**
     * Task 0347: runs the delete with PostgreSQL's JIT compiler off. The planner cannot know that the batch stops
     * early, so it costs the statement as if it read every finished job, and above {@code jit_above_cost} PostgreSQL
     * spends about 280 ms compiling a statement that then runs in about 25 ms (0346's database). {@code SET LOCAL}
     * holds for one transaction only: on its own connection the delete gets a short transaction of its own (it
     * commits on its own, as before); inside a caller's transaction the setting ends with that transaction. Nothing
     * stays on a pooled connection.
     */
    static int withoutJit(Connection connection, String sql, Object[] values) throws SQLException {
        boolean ownTransaction = connection.getAutoCommit();
        if (ownTransaction) connection.setAutoCommit(false);
        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET LOCAL jit = off");
            }
            int removed;
            try (PreparedStatement delete = connection.prepareStatement(sql)) {
                for (int i = 0; i < values.length; i++) {
                    StatementCreatorUtils.setParameterValue(delete, i + 1, SqlTypeValue.TYPE_UNKNOWN, values[i]);
                }
                removed = delete.executeUpdate();
            }
            if (ownTransaction) connection.commit();
            return removed;
        } catch (SQLException | RuntimeException e) {
            if (ownTransaction) connection.rollback();
            throw e;
        } finally {
            if (ownTransaction) connection.setAutoCommit(true);
        }
    }

    @Override
    public int deleteClearedAlerts(TenantId tenantId, Instant cutoff) {
        return jdbc.update(DELETE_CLEARED_ALERTS_SQL, new MapSqlParameterSource()
                .addValue("tenantId", tenantId.value())
                .addValue("cutoff", Timestamp.from(cutoff)));
    }
}
