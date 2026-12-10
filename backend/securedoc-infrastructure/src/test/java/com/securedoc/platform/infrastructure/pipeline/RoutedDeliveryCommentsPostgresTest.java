package com.securedoc.platform.infrastructure.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0310: changelog 112 runs after 090, so a new database ends with the new comments; its rollback restores the old.
 * Runs only when {@code LEXAVAULT_TEST_PG_URL} points at a throwaway database, as its sibling Postgres tests.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class RoutedDeliveryCommentsPostgresTest {

    private static final String COMMENT = """
            select col_description(c.oid, a.attnum) from pg_class c join pg_attribute a on a.attrelid = c.oid
             where c.relname = :table and a.attname = :column
            """;

    @Test
    void aNewDatabaseNamesTheNewStatesAndTheRoutedChecks() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("c0310")) {
            String status = comment(db, "derived_deliveries", "status");
            assertTrue(status.contains("UNCONFIRMED") && status.contains("RECONCILED"), status);
            assertTrue(comment(db, "integration_connections", "destination_settings").contains("derivedChecks"));
            try (Connection connection = db.connection()) {
                PostgresTestDatabase.rollback(PostgresTestDatabase.liquibase(connection), connection,
                        PostgresTestDatabase.changeSetsFrom(connection, "112-"));
            }
            assertEquals("Delivery state: PENDING, DELIVERING, RETRY_PENDING, DELIVERED or ATTENTION_REQUIRED.",
                    comment(db, "derived_deliveries", "status"));
            assertFalse(comment(db, "integration_connections", "destination_settings").contains("derivedChecks"));
        }
    }

    private static String comment(PostgresTestDatabase db, String table, String column) {
        return db.jdbc().queryForObject(COMMENT, new MapSqlParameterSource("table", table).addValue("column", column), String.class);
    }
}
