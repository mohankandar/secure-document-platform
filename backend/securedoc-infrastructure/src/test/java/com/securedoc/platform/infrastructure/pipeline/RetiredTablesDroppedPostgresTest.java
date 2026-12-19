package com.securedoc.platform.infrastructure.pipeline;

import liquibase.Contexts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.sql.Connection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Changelog 131: the three Document intelligence tables retired by task 0117 are gone on a new database, and on one
 * that still had them with rows; rolling 131 back makes them again, empty. Runs only when {@code LEXAVAULT_TEST_PG_URL}
 * points at a throwaway database, as its sibling Postgres tests.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class RetiredTablesDroppedPostgresTest {

    private static final List<String> RETIRED = List.of("document_intelligence_bundles",
            "tenant_document_intelligence_policies", "package_processing_intelligence_snapshots");

    @Test
    void theRetiredTablesAreGoneOnANewDatabaseAndOnOneThatHadThemWithRows() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("c0131")) {
            assertEquals(List.of(false, false, false), present(db), "a new database");

            try (Connection connection = db.connection()) {
                PostgresTestDatabase.rollback(PostgresTestDatabase.liquibase(connection), connection,
                        PostgresTestDatabase.changeSetsFrom(connection, "131-"));
            }
            assertEquals(List.of(true, true, true), present(db), "rolled back: made again");
            assertEquals(0, db.jdbc().queryForObject("select count(*) from document_intelligence_bundles",
                    new MapSqlParameterSource(), Integer.class), "made again empty");

            db.jdbc().update("""
                    insert into document_intelligence_bundles (version, status, model_version, prompt_version,
                        detector_version, ocr_rules_version, profile_version, validation_rules_version,
                        thresholds_version, created_at)
                    values ('made-up-v1', 'PROMOTED', 'none', 'p', 'd', 'o', 'none', 'v', 't', now())
                    """, new MapSqlParameterSource());
            try (Connection connection = db.connection()) {
                PostgresTestDatabase.liquibase(connection).update(new Contexts());
            }
            assertEquals(List.of(false, false, false), present(db), "an upgraded database with rows");
        }
    }

    private static List<Boolean> present(PostgresTestDatabase db) {
        return RETIRED.stream().map(table -> db.jdbc().queryForObject("select to_regclass(:t) is not null",
                new MapSqlParameterSource("t", table), Boolean.class)).toList();
    }
}
