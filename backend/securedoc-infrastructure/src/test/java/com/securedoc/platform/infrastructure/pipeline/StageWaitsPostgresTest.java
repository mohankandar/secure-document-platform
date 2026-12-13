package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.port.out.PipelineJobRepository.StageWait;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0345: the work a worker could claim now and nobody does, per stage, against a real, throwaway PostgreSQL: the
 * claim's own due, Bulk and destination rules, the oldest wait, and only live claims counted as running.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class StageWaitsPostgresTest {
    /** Each job its own page, so that no two share the queue's identity (stage, case, cycle, page, ...). */
    private static final java.util.concurrent.atomic.AtomicInteger PAGES = new java.util.concurrent.atomic.AtomicInteger();

    @Test
    void claimableWorkItsOldestWaitAndTheJobsRunningUnderALiveClaim() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("stagewaits")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            TenantId tenant = TenantId.generate();
            TestRows.tenant(jdbc, tenant);
            PackageId pkg = PackageId.generate();
            TestRows.packageRow(jdbc, tenant, pkg);
            PackageId night = PackageId.generate();
            TestRows.packageRow(jdbc, tenant, night);
            jdbc.update("insert into case_priorities (package_id, tenant_id, priority, changed_at, source_key)"
                            + " values (:id, :tenant, 'BULK', clock_timestamp(), 'archive')",
                    new MapSqlParameterSource("id", night.value()).addValue("tenant", tenant.value()));
            IntegrationConnectionId paused = IntegrationConnectionId.generate();
            TestRows.connection(jdbc, tenant, paused);
            jdbc.update("insert into export_destination_states (connection_id, tenant_id, state, consecutive_failures,"
                            + " updated_at, worker_reduction) values (:c, :t, 'PAUSED', 3, clock_timestamp(), 0)",
                    new MapSqlParameterSource("c", paused.value()).addValue("t", tenant.value()));

            // FIND: one READY 20 minutes, one READY 2 minutes, a retry due 30 minutes ago, a retry not due yet.
            job(jdbc, tenant, pkg, "FIND", "READY", "NORMAL", 20 * 60, 0, null, null);
            job(jdbc, tenant, pkg, "FIND", "READY", "NORMAL", 2 * 60, 0, null, null);
            job(jdbc, tenant, pkg, "FIND", "WAITING_RETRY", "NORMAL", 40 * 60, 30 * 60, null, null);
            job(jdbc, tenant, pkg, "FIND", "WAITING_RETRY", "NORMAL", 60, -10 * 60, null, null);
            // REDACT: a READY job and one RUNNING under a live claim; VISION: READY and one whose claim ran out.
            job(jdbc, tenant, pkg, "REDACT", "READY", "NORMAL", 60 * 60, 0, null, null);
            job(jdbc, tenant, pkg, "REDACT", "RUNNING", "NORMAL", 60, 0, 120, null);
            job(jdbc, tenant, pkg, "VISION", "READY", "NORMAL", 15 * 60, 0, null, null);
            job(jdbc, tenant, pkg, "VISION", "RUNNING", "NORMAL", 60 * 60, 0, -300, null);
            // TEXT: a Bulk job only (its window decides); EXPORT: one to a paused destination only.
            job(jdbc, tenant, night, "TEXT", "READY", "BULK", 50 * 60, 0, null, null);
            job(jdbc, tenant, pkg, "EXPORT", "READY", "NORMAL", 50 * 60, 0, null, paused.value());
            // Never counted: work that says why it waits, and work done.
            job(jdbc, tenant, pkg, "REDACT", "NEEDS_IT", "NORMAL", 90 * 60, 0, null, null);
            job(jdbc, tenant, pkg, "REDACT", "DONE", "NORMAL", 90 * 60, 0, null, null);

            var repository = new JdbcPipelineJobRepository(jdbc);
            Instant now = dbNow(jdbc);
            Map<PipelineStage, StageWait> closed = repository.stageWaits(Set.of());

            StageWait find = closed.get(PipelineStage.FIND);
            assertEquals(3, find.waiting(), "two READY and the retry past its time; the retry not due yet is not");
            assertEquals(30, Duration.between(find.oldestWaitingSince(), now).toMinutes(),
                    "the oldest: the retry, since its time came 30 minutes ago (not the 40 since it was made)");
            assertEquals(0, find.running());

            StageWait redact = closed.get(PipelineStage.REDACT);
            assertEquals(1, redact.waiting());
            assertEquals(1, redact.running(), "a live claim is work");
            StageWait vision = closed.get(PipelineStage.VISION);
            assertEquals(1, vision.waiting());
            assertEquals(0, vision.running(), "a claim that ran out is not work (its server is gone)");

            StageWait text = closed.get(PipelineStage.TEXT);
            assertEquals(0, text.waiting(), "a Bulk job outside its window waits by design");
            assertNull(text.oldestWaitingSince());
            StageWait export = closed.get(PipelineStage.EXPORT);
            assertEquals(0, export.waiting(), "a paused destination's job waits for the destination, which says so");

            Map<PipelineStage, StageWait> windowOpen = repository.stageWaits(Set.of(tenant.value() + "/archive"));
            assertEquals(1, windowOpen.get(PipelineStage.TEXT).waiting(), "its window is open: claimable now");
            assertEquals(50, Duration.between(windowOpen.get(PipelineStage.TEXT).oldestWaitingSince(), now).toMinutes());
            assertEquals(1, repository.stageWaits(Set.of(PipelineJobRepository.EVERY_BULK_SOURCE))
                    .get(PipelineStage.TEXT).waiting(), "no source is marked Bulk: every Bulk job may run");
            assertTrue(repository.stageWaits(Set.of()).values().stream().allMatch(w -> w.waiting() >= 0));
        }
    }

    /**
     * The check runs every minute on every server: it reads the open jobs through the two partial indexes, never every
     * finished job (0346 measured 105 ms against 4 ms at 2.6 million jobs). With sequential scans off, a query that
     * cannot use those indexes shows neither of them.
     */
    @Test
    void readsOnlyTheOpenJobsThroughTheirPartialIndexes() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("stagewaitsplan")) {
            String sql = JdbcPipelineJobRepository.STAGE_WAITS_SQL.replace(":everyBulk", "false")
                    .replace(":someBulk", "false").replace(":openBulk", "'-'");
            String plan = db.jdbc().getJdbcTemplate().execute((java.sql.Connection connection) -> {
                try (var statement = connection.createStatement()) {
                    statement.execute("SET enable_seqscan = off");
                    StringBuilder out = new StringBuilder();
                    try (var rows = statement.executeQuery("EXPLAIN " + sql)) {
                        while (rows.next()) out.append(rows.getString(1)).append('\n');
                    }
                    return out.toString();
                }
            });
            assertTrue(plan.contains("idx_pipeline_jobs_pickup"), plan);
            assertTrue(plan.contains("idx_pipeline_jobs_running"), plan);
        }
    }

    private static Instant dbNow(NamedParameterJdbcTemplate jdbc) {
        return jdbc.getJdbcTemplate().queryForObject("SELECT clock_timestamp()", java.sql.Timestamp.class).toInstant();
    }

    /**
     * A job changed {@code changedAgo} seconds ago, due {@code dueAgo} seconds ago (negative: later), with a claim
     * running out {@code claimFor} seconds from now (negative: ran out), to a destination or none. A per-document
     * stage gets a document of its own (the stage's check needs one).
     */
    private static void job(NamedParameterJdbcTemplate jdbc, TenantId tenant, PackageId pkg, String stage, String status,
                            String priority, int changedAgo, int dueAgo, Integer claimFor, UUID destination) {
        jdbc.update("""
                INSERT INTO pipeline_jobs (id, tenant_id, stage, package_id, document_id, destination_id, export_cycle, priority, status,
                        attempts, next_attempt_at, claim_token, claim_owner, claim_until, created_at, updated_at,
                        page_from, page_to)
                VALUES (gen_random_uuid(), :tenant, :stage, :pkg,
                        CASE WHEN :stage IN ('TEXT', 'FIND', 'VISION', 'REDACT') THEN gen_random_uuid() END, :dest, 1, :priority, :status, 0,
                        clock_timestamp() - (:due * interval '1 second'), 0,
                        CASE WHEN CAST(:claim AS integer) IS NULL THEN NULL ELSE 'test-owner' END,
                        clock_timestamp() + (CAST(:claim AS integer) * interval '1 second'),
                        clock_timestamp() - (:changed * interval '1 second'),
                        clock_timestamp() - (:changed * interval '1 second'), :page, :page)
                """, new MapSqlParameterSource("tenant", tenant.value()).addValue("stage", stage)
                .addValue("pkg", pkg.value()).addValue("dest", destination, java.sql.Types.OTHER)
                .addValue("priority", priority).addValue("status", status).addValue("due", dueAgo)
                .addValue("claim", claimFor, java.sql.Types.INTEGER).addValue("changed", changedAgo)
                .addValue("page", PAGES.incrementAndGet()));
    }
}
