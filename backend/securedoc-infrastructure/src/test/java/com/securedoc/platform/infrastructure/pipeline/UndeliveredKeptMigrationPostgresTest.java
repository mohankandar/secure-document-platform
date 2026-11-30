package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.domain.identity.TenantId;
import liquibase.Contexts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Task 0141 (owner Q2, Q17): migration 098 clears the deletion time a failure set on a case that was not delivered, so no
 * undelivered case is deleted after the upgrade; a case a person closed (rejected, cancelled, or resolved by Support) and a
 * delivered case keep their dates. The redacted copy, and (099) a destination's copy, may be kept up to 168 hours. Run as on an existing database: the data
 * change set is forgotten, the rows are written, the changelog runs again.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class UndeliveredKeptMigrationPostgresTest {

    private static final Instant HOLD = Instant.now().plus(Duration.ofDays(3));

    @Test
    void undeliveredCasesLoseTheirDeletionTimeAndClosedOrDeliveredOnesKeepIt() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("m098")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            TenantId tenant = TenantId.generate();
            TestRows.tenant(jdbc, tenant);
            UUID exportStopped = caseWithHold(jdbc, tenant, "COMPLETED", 0, null);
            UUID processingFailed = caseWithHold(jdbc, tenant, "FAILED", 0, null);
            UUID rejected = caseWithHold(jdbc, tenant, "REJECTED", 0, null);
            UUID cancelled = caseWithHold(jdbc, tenant, "CANCELLED", 0, null);
            UUID resolvedBySupport = caseWithHold(jdbc, tenant, "FAILED", 0, null);
            incident(jdbc, tenant, resolvedBySupport, "RESOLVED");
            UUID openIncident = caseWithHold(jdbc, tenant, "FAILED", 0, null);
            incident(jdbc, tenant, openIncident, "OPEN");
            UUID delivered = caseWithHold(jdbc, tenant, "COMPLETED", 1, Instant.now().plus(Duration.ofDays(1)));

            jdbc.getJdbcOperations().update("DELETE FROM databasechangelog WHERE id = '098-02-undelivered-cases-not-deleted'");
            try (Connection connection = db.connection()) {
                PostgresTestDatabase.liquibase(connection).update(new Contexts());
            }

            assertNull(hold(jdbc, exportStopped), "an export that kept failing: kept until IT acts");
            assertNull(hold(jdbc, processingFailed), "a processing failure: kept until IT acts");
            assertNull(hold(jdbc, openIncident), "an open incident: kept until IT acts");
            assertNotNull(hold(jdbc, rejected), "rejected by a person: its time stays");
            assertNotNull(hold(jdbc, cancelled), "cancelled: its time stays");
            assertNotNull(hold(jdbc, resolvedBySupport), "closed by Support: its time stays");
            assertNotNull(hold(jdbc, delivered), "delivered: its dates stay");

            jdbc.getJdbcOperations().update("INSERT INTO tenant_lifecycle_policies (tenant_id, original_retention_hours,"
                    + " redacted_cache_hours, never_exported_hold_hours, final_approval_required, updated_at)"
                    + " VALUES (?, 24, 168, 168, false, now())", tenant.value());
            assertEquals(168, jdbc.getJdbcOperations().queryForObject(
                    "SELECT redacted_cache_hours FROM tenant_lifecycle_policies WHERE tenant_id = ?", Integer.class, tenant.value()),
                    "the redacted copy up to 7 days");
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.getJdbcOperations().update(
                    "UPDATE tenant_lifecycle_policies SET redacted_cache_hours = 169 WHERE tenant_id = ?", tenant.value()),
                    "never longer than 7 days");

            // Migration 099: a period per export destination, also up to 7 days.
            jdbc.getJdbcOperations().update("INSERT INTO export_retention_periods (id, tenant_id, destination_id, retention_hours,"
                    + " updated_at, updated_by) VALUES (?, ?, NULL, 168, now(), ?)", UUID.randomUUID(), tenant.value(), UUID.randomUUID());
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.getJdbcOperations().update(
                    "UPDATE export_retention_periods SET retention_hours = 169 WHERE tenant_id = ?", tenant.value()),
                    "a destination's period never longer than 7 days");
        }
    }

    private static UUID caseWithHold(NamedParameterJdbcTemplate jdbc, TenantId tenant, String status, int cycles,
                                     Instant originalDeleteAt) {
        UUID pkg = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO document_packages (id, tenant_id, package_type, status, created_by, created_at, updated_at)
                VALUES (:id, :tenant, 'MANUAL_UPLOAD', :status, :actor, now(), now())
                """, new MapSqlParameterSource("id", pkg).addValue("tenant", tenant.value()).addValue("status", status)
                .addValue("actor", UUID.randomUUID()));
        jdbc.update("""
                INSERT INTO package_lifecycles (package_id, tenant_id, successful_export_cycles, original_delete_at,
                                                technical_hold_until, final_approval_granted, updated_at, version)
                VALUES (:id, :tenant, :cycles, :deleteAt, :hold, false, now(), 0)
                """, new MapSqlParameterSource("id", pkg).addValue("tenant", tenant.value()).addValue("cycles", cycles)
                .addValue("deleteAt", originalDeleteAt == null ? null : Timestamp.from(originalDeleteAt))
                .addValue("hold", Timestamp.from(HOLD)));
        return pkg;
    }

    private static void incident(NamedParameterJdbcTemplate jdbc, TenantId tenant, UUID pkg, String status) {
        jdbc.update("""
                INSERT INTO processing_incidents (id, tenant_id, package_id, stage, component, failure_category, reason_code,
                    retryable, attempt_count, correlation_id, status, first_observed_at, last_observed_at, safe_summary)
                VALUES (:id, :tenant, :pkg, 'DETECTION', 'AI', 'X', 'PROCESSING_RECOVERY_EXHAUSTED', false, 3, :corr, :status,
                    now(), now(), 'x')
                """, new MapSqlParameterSource("id", UUID.randomUUID()).addValue("tenant", tenant.value()).addValue("pkg", pkg)
                .addValue("corr", UUID.randomUUID()).addValue("status", status));
    }

    private static Timestamp hold(NamedParameterJdbcTemplate jdbc, UUID pkg) {
        return jdbc.getJdbcOperations().queryForObject("SELECT technical_hold_until FROM package_lifecycles WHERE package_id = ?",
                Timestamp.class, pkg);
    }
}
