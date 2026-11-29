package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.UndeliveredExports;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0115: cases waiting to deliver after a failure, read from and stopped in a real, throwaway PostgreSQL. */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class JdbcUndeliveredExportsPostgresTest {

    @Test
    void failingExportsAreListedFromTheirFirstFailureAndStoppedOnlyWhenNotRunning() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("undelivered")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            JdbcUndeliveredExports exports = new JdbcUndeliveredExports(jdbc);
            TenantId tenant = TenantId.generate();
            TestRows.tenant(jdbc, tenant);
            PackageId failing = PackageId.generate();
            PackageId running = PackageId.generate();
            PackageId fine = PackageId.generate();
            PackageId delivered = PackageId.generate();
            PackageId purged = PackageId.generate();
            for (PackageId p : List.of(failing, running, fine, delivered, purged)) TestRows.packageRow(jdbc, tenant, p);

            exportJob(jdbc, tenant, failing, "EXPORT", "NEEDS_IT", 3 * 86_400);
            exportJob(jdbc, tenant, failing, "SPLIT_EXPORT", "WAITING_RETRY", 86_400);
            exportJob(jdbc, tenant, running, "EXPORT", "RUNNING", 2 * 86_400);
            exportJob(jdbc, tenant, fine, "EXPORT", "READY", null); // never failed
            exportJob(jdbc, tenant, delivered, "EXPORT", "WAITING_RETRY", 86_400);
            lifecycle(jdbc, tenant, delivered, "now() + interval '7 days'", null); // its current batch was delivered
            exportJob(jdbc, tenant, purged, "EXPORT", "NEEDS_IT", 86_400);
            lifecycle(jdbc, tenant, purged, null, "now()");

            List<UndeliveredExports.Failing> found = exports.failing(100);
            assertEquals(List.of(failing, running), found.stream().map(UndeliveredExports.Failing::packageId).toList(),
                    "oldest failure first; never-failed, delivered and purged cases are not listed");
            long ageMinutes = java.time.Duration.between(found.get(0).firstFailedAt(), java.time.Instant.now()).toMinutes();
            assertEquals(3 * 24 * 60, ageMinutes, 5, "the earliest failure of the case's export jobs (3 days ago)");

            assertEquals(2, exports.stopOpenExports(tenant, failing));
            assertEquals(0, exports.stopOpenExports(tenant, running), "a running attempt finishes first");
            assertEquals(List.of(running), exports.failing(100).stream().map(UndeliveredExports.Failing::packageId).toList());
            assertTrue(jdbc.queryForList("select last_detail from pipeline_jobs where package_id = :p",
                    new MapSqlParameterSource("p", failing.value()), String.class).stream()
                    .allMatch(JdbcUndeliveredExports.STOPPED_DETAIL::equals));
        }
    }

    @Test
    void theItNoticesCountCasesADayUndeliveredAndThoseDeletedWithin24Hours() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("undeliverednotice")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            TenantId tenant = TenantId.generate();
            TestRows.tenant(jdbc, tenant);
            PackageId failedAnHourAgo = PackageId.generate();
            PackageId failedTwoDaysAgo = PackageId.generate();
            PackageId failedSixAndAHalfDaysAgo = PackageId.generate();
            PackageId rejected = PackageId.generate();
            for (PackageId p : List.of(failedAnHourAgo, failedTwoDaysAgo, failedSixAndAHalfDaysAgo, rejected)) {
                TestRows.packageRow(jdbc, tenant, p);
            }
            jdbc.update("update document_packages set status = 'REJECTED' where id = :p",
                    new MapSqlParameterSource("p", rejected.value()));
            // The default keep period for stopped cases is 7 days (no policy row): the hold ends 7 days after the failure.
            hold(jdbc, tenant, failedAnHourAgo, "now() + interval '7 days' - interval '1 hour'");
            hold(jdbc, tenant, failedTwoDaysAgo, "now() + interval '5 days'");
            hold(jdbc, tenant, failedSixAndAHalfDaysAgo, "now() + interval '12 hours'");
            hold(jdbc, tenant, rejected, "now() + interval '1 hour'");

            assertEquals(2, count(jdbc, JdbcUndeliveredExports.A_DAY_SQL, tenant),
                    "waited a day or more: two days and six and a half days; not an hour; not a rejected case");
            assertEquals(1, count(jdbc, JdbcUndeliveredExports.DELETION_SOON_SQL, tenant),
                    "deleted within 24 hours");
        }
    }

    @Test
    void reportsCountTheCasesWhoseFilesWereDeletedBeforeDelivery() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("undeliveredreport")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            TenantId tenant = TenantId.generate();
            TestRows.tenant(jdbc, tenant);
            PackageId notDelivered = PackageId.generate();
            PackageId laterBatchNotDelivered = PackageId.generate();
            PackageId delivered = PackageId.generate();
            PackageId rejected = PackageId.generate();
            PackageId lastWeek = PackageId.generate();
            for (PackageId p : List.of(notDelivered, laterBatchNotDelivered, delivered, rejected, lastWeek)) {
                TestRows.packageRow(jdbc, tenant, p);
            }
            jdbc.update("update document_packages set status = 'REJECTED' where id = :p",
                    new MapSqlParameterSource("p", rejected.value()));
            purged(jdbc, tenant, notDelivered, 0, null, "now()");
            purged(jdbc, tenant, laterBatchNotDelivered, 1, null, "now()");
            purged(jdbc, tenant, delivered, 1, "now()", "now()");
            purged(jdbc, tenant, rejected, 0, null, "now()");
            purged(jdbc, tenant, lastWeek, 0, null, "now() - interval '7 days'");

            var report = new com.securedoc.platform.infrastructure.operations.JdbcDailyReport(jdbc);
            java.time.Instant now = java.time.Instant.now();
            assertEquals(2, report.notDeliveredFilesDeleted(tenant, now.minus(java.time.Duration.ofDays(1)),
                    now.plusSeconds(60), com.securedoc.platform.application.operations.model.ReportScope.EVERYTHING),
                    "not delivered (also a later batch); not the delivered one, the rejected one or one of last week");
        }
    }

    private static void purged(NamedParameterJdbcTemplate jdbc, TenantId tenant, PackageId pkg, int cycles,
                               String originalDeleteAt, String purgedAt) {
        jdbc.update("INSERT INTO package_lifecycles (package_id, tenant_id, successful_export_cycles, original_delete_at,"
                + " purged_at, original_purged_at, updated_at) VALUES (:p, :t, :c, " + (originalDeleteAt == null ? "NULL" : originalDeleteAt)
                + ", " + purgedAt + ", " + purgedAt + ", now())",
                new MapSqlParameterSource("p", pkg.value()).addValue("t", tenant.value()).addValue("c", cycles));
    }

    private static long count(NamedParameterJdbcTemplate jdbc, String sql, TenantId tenant) {
        return jdbc.getJdbcTemplate().queryForObject(sql, Long.class, tenant.value());
    }

    private static void exportJob(NamedParameterJdbcTemplate jdbc, TenantId tenant, PackageId pkg, String stage, String status,
                                  Integer failedSecondsAgo) {
        jdbc.update("""
                INSERT INTO pipeline_jobs (id, tenant_id, stage, package_id, export_cycle, priority, status, attempts,
                        next_attempt_at, claim_token, created_at, updated_at, first_failed_at)
                VALUES (gen_random_uuid(), :tenant, :stage, :pkg, 1, 'NORMAL', :status, 1, clock_timestamp(), 0,
                        clock_timestamp(), clock_timestamp(),
                        CASE WHEN :failed IS NULL THEN NULL ELSE clock_timestamp() - :failed * interval '1 second' END)
                """, new MapSqlParameterSource("tenant", tenant.value()).addValue("stage", stage).addValue("pkg", pkg.value())
                .addValue("status", status).addValue("failed", failedSecondsAgo, java.sql.Types.INTEGER));
    }

    private static void lifecycle(NamedParameterJdbcTemplate jdbc, TenantId tenant, PackageId pkg, String originalDeleteAt,
                                  String purgedAt) {
        jdbc.update("INSERT INTO package_lifecycles (package_id, tenant_id, successful_export_cycles, original_delete_at,"
                + " purged_at, updated_at) VALUES (:p, :t, 1, " + (originalDeleteAt == null ? "NULL" : originalDeleteAt) + ", "
                + (purgedAt == null ? "NULL" : purgedAt) + ", now())",
                new MapSqlParameterSource("p", pkg.value()).addValue("t", tenant.value()));
    }

    private static void hold(NamedParameterJdbcTemplate jdbc, TenantId tenant, PackageId pkg, String until) {
        jdbc.update("INSERT INTO package_lifecycles (package_id, tenant_id, successful_export_cycles, technical_hold_until,"
                + " updated_at) VALUES (:p, :t, 0, " + until + ", now())",
                new MapSqlParameterSource("p", pkg.value()).addValue("t", tenant.value()));
    }
}
