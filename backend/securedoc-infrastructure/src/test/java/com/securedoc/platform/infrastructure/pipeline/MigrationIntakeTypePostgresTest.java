package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.IntakeType;
import com.securedoc.platform.infrastructure.intake.JdbcIntakeTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0307 (R12): changelog 110: existing rows keep today's behaviour; sources and cases keep their intake type. */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class MigrationIntakeTypePostgresTest {

    @Test
    void defaultsAreTodayAndTypesAreKeptPerSourceAndCase() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("m110")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            JdbcIntakeTypes types = new JdbcIntakeTypes(jdbc);
            TenantId tenant = TenantId.generate();
            TestRows.tenant(jdbc, tenant);
            IntegrationConnectionId source = IntegrationConnectionId.generate();
            IntegrationConnectionId outbound = IntegrationConnectionId.generate();
            TestRows.connection(jdbc, tenant, source);
            TestRows.splitConnection(jdbc, tenant, outbound);
            jdbc.update("UPDATE integration_connections SET purpose = 'INGESTION_SOURCE', direction = 'INBOUND' WHERE id = :id",
                    new MapSqlParameterSource("id", source.value()));
            PackageId oldCase = PackageId.generate();
            TestRows.packageRow(jdbc, tenant, oldCase);
            UUID rule = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO routing_rules (id, tenant_id, destination_label, marker_type, marker_value, scan_region,
                        destination_connection_id, enabled, created_at, updated_at)
                    VALUES (:id, :t, 'ATL', 'BARCODE', 'TC-1', 'BOTH', :c, true, now(), now())""",
                    new MapSqlParameterSource("id", rule).addValue("t", tenant.value()).addValue("c", outbound.value()));

            // Rows made without the new columns take today's behaviour exactly.
            assertEquals("LIVE_ONLY", jdbc.queryForObject("SELECT applies_to FROM routing_rules WHERE id = :id",
                    new MapSqlParameterSource("id", rule), String.class));
            assertEquals(IntakeType.LIVE, types.of(tenant, oldCase));
            assertEquals(IntakeType.LIVE, types.of(tenant, source.value().toString()));
            assertEquals(IntakeType.LIVE, types.of(tenant, "folder:installed"), "no settings row");
            assertEquals(IntakeType.LIVE, types.of(tenant, (String) null));
            assertEquals(IntakeType.LIVE, types.of(tenant, "not-an-id"));

            assertTrue(types.set(tenant, source.value().toString(), IntakeType.MIGRATION, ActorId.generate()));
            assertEquals(IntakeType.MIGRATION, types.of(tenant, source.value().toString()));
            assertEquals(IntakeType.LIVE, types.of(TenantId.generate(), source.value().toString()), "another entity's key");
            assertFalse(types.set(tenant, outbound.value().toString(), IntakeType.MIGRATION, ActorId.generate()),
                    "a destination has no intake type");
            assertFalse(types.set(TenantId.generate(), source.value().toString(), IntakeType.LIVE, ActorId.generate()));
            // Task 0308: a polling source is stored outbound (LexaVault calls it); it is a receiving source all the same.
            IntegrationConnectionId polling = IntegrationConnectionId.generate();
            TestRows.connection(jdbc, tenant, polling);
            jdbc.update("UPDATE integration_connections SET purpose = 'INGESTION_SOURCE', direction = 'OUTBOUND' WHERE id = :id",
                    new MapSqlParameterSource("id", polling.value()));
            assertTrue(types.set(tenant, polling.value().toString(), IntakeType.MIGRATION, ActorId.generate()), "a polling source");
            assertEquals(IntakeType.MIGRATION, types.of(tenant, polling.value().toString()));

            assertTrue(types.set(tenant, "folder:installed", IntakeType.MIGRATION, ActorId.generate()), "row made");
            assertEquals(IntakeType.MIGRATION, types.of(tenant, "folder:installed"));
            assertEquals("STANDARD", jdbc.queryForObject("SELECT sensitivity_level FROM watched_folder_settings"
                    + " WHERE tenant_id = :t AND folder_key = 'installed'", new MapSqlParameterSource("t", tenant.value()), String.class),
                    "the folder's level stays the default");
            assertTrue(types.set(tenant, "folder:installed", IntakeType.LIVE, ActorId.generate()), "row updated");
            assertEquals(IntakeType.LIVE, types.of(tenant, "folder:installed"));

            PackageId migrationCase = PackageId.generate();
            TestRows.packageRow(jdbc, tenant, migrationCase);
            jdbc.update("UPDATE document_packages SET intake_type = 'MIGRATION' WHERE id = :id",
                    new MapSqlParameterSource("id", migrationCase.value()));
            assertEquals(IntakeType.MIGRATION, types.of(tenant, migrationCase));
            assertThrows(IllegalStateException.class, () -> types.of(TenantId.generate(), migrationCase), "fail closed");

            for (String bad : new String[] {
                    "UPDATE document_packages SET intake_type = 'OLD'",
                    "UPDATE integration_connections SET intake_type = 'OLD'",
                    "UPDATE watched_folder_settings SET intake_type = 'OLD'",
                    "UPDATE routing_rules SET applies_to = 'ANY'",
                    "UPDATE routing_rules SET applies_to = NULL"}) {
                assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(bad, new MapSqlParameterSource()), bad);
            }
        }
    }
}
