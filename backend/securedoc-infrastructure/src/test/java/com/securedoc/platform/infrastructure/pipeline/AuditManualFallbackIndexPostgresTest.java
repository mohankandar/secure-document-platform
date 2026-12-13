package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.infrastructure.operations.ReportingCaseRules;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0349 (changelog 125): the reports' "finished by hand" check ({@link ReportingCaseRules#FINISHED_BY_HAND}) reads
 * the audit rows through their own partial index, not every audit row (0346: 888 ms a call at 5 million audit rows).
 * Red without changelog 125, and red when the check's conditions and the index's WHERE part ways.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class AuditManualFallbackIndexPostgresTest {

    private static final String INDEX = "idx_audit_records_manual_fallback_case";

    @Test
    void theFinishedByHandCheckReadsTheAuditRowsThroughTheirPartialIndex() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("auditfallbackindex")) {
            String sql = "SELECT count(*) FROM reporting_package_facts f"
                    + " WHERE f.tenant_id = gen_random_uuid() AND " + ReportingCaseRules.FINISHED_BY_HAND;
            String plan = db.jdbc().getJdbcTemplate().execute((java.sql.Connection connection) -> {
                try (var statement = connection.createStatement()) {
                    // An empty table: without this the planner would read the few rows straight; the plan's choice of
                    // index is what is checked, so a plain read of the table is ruled out.
                    statement.execute("SET enable_seqscan = off");
                    StringBuilder out = new StringBuilder();
                    try (var rows = statement.executeQuery("EXPLAIN " + sql)) {
                        while (rows.next()) out.append(rows.getString(1)).append('\n');
                    }
                    statement.execute("RESET enable_seqscan");
                    return out.toString();
                }
            });
            assertTrue(plan.contains(INDEX), plan);
        }
    }

    @Test
    void theIndexHoldsOnlyTheSuccessfulManualFallbacksOfACase() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("auditfallbackindexdef")) {
            String definition = db.jdbc().getJdbcTemplate().queryForObject(
                    "SELECT indexdef FROM pg_indexes WHERE indexname = ?", String.class, INDEX);
            assertTrue(definition.contains("(tenant_id, resource_id)"), definition);
            assertTrue(definition.contains("WHERE"), "a partial index: " + definition);
            assertTrue(definition.contains("'BUSINESS_MANUAL_FALLBACK_SUBMITTED'"), definition);
            assertTrue(definition.contains("'SUCCESS'"), definition);
            assertTrue(definition.contains("'DocumentPackage'"), definition);
        }
    }
}
