package com.securedoc.install;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0284 on PostgreSQL: the schema step's rolling-patch commands. {@code check-app} answers as the app's start check
 * would; {@code apply --expand-only} runs only expand changesets and refuses (fail closed) when anything else is pending,
 * in the app's tables or in a platform run. Throwaway server only (LEXAVAULT_TEST_PG_URL); the database is made and
 * dropped here.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RollingSchemaPostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_rp_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String NEWER_FILE = "db/changelog/999-a-newer-release.xml";

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("rolling");
        db.onServer("create role " + RUNTIME_USER + " login password '" + UUID.randomUUID() + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    /** One run of the schema step: exit code, then standard output and error together. */
    private record Run(int code, String text) { }

    private static Run step(Map<String, String> extraEnv, String... args) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream both = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        Map<String, String> env = new HashMap<>(db.env(SchemaStep.ENV_PREFIX));
        env.putAll(extraEnv);
        int code = new SchemaStep(both, both).run(args, env);
        return new Run(code, bytes.toString(StandardCharsets.UTF_8));
    }

    private static Run step(String... args) {
        return step(Map.of(), args);
    }

    private static void owner(String sql) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static void newerRow(String id, String labels) throws SQLException {
        owner("insert into databasechangelog (id, author, filename, dateexecuted, orderexecuted, exectype, labels) values ('"
                + id + "', 'lexavault', '" + NEWER_FILE + "', now(), 100000, 'EXECUTED', "
                + (labels == null ? "null" : "'" + labels + "'") + ")");
    }

    /** Takes the last row of a history table aside (its migration is then pending) and puts it back afterwards. */
    private static void withLastRowAside(String table, String orderColumn, Runnable check) throws SQLException {
        withLastRowAside(table, orderColumn, "true", check);
    }

    /**
     * The same, for the last row that matches {@code which} (SQL). Task 0310: the master's last changeset (112) is
     * labelled expand, so the unlabelled case takes the last unlabelled row instead of the last row.
     */
    private static void withLastRowAside(String table, String orderColumn, String which, Runnable check)
            throws SQLException {
        String aside = "lv_test_aside_" + table;
        String last = orderColumn + " = (select max(" + orderColumn + ") from " + table + " where " + which + ")";
        owner("create table " + aside + " as select * from " + table + " where " + last);
        owner("delete from " + table + " where " + last);
        try {
            check.run();
        } finally {
            owner("insert into " + table + " select * from " + aside);
            owner("drop table " + aside);
        }
    }

    @Test
    @Order(1)
    void checkAppSaysTheReleaseTheSchemaStepRanStarts() {
        Run run = step("check-app");
        assertEquals(0, run.code(), run.text());
        assertTrue(run.text().contains("APP_SCHEMA_CHECK verdict=MATCH ") && run.text().contains(" starts=yes"), run.text());
    }

    @Test
    @Order(2)
    void checkAppAcceptsANewerExpandStepAndRefusesANewerContractStep() throws SQLException {
        newerRow("999-01-new-table", "expand");
        try {
            Run expand = step("check-app");
            assertEquals(0, expand.code(), expand.text());
            assertTrue(expand.text().contains("verdict=NEWER_EXPAND "), expand.text());
            newerRow("999-02-drop-old-column", "contract");
            Run contract = step("check-app");
            assertEquals(RollingSchema.WOULD_NOT_START, contract.code(), contract.text());
            assertTrue(contract.text().contains("verdict=NEWER ") && contract.text().contains(" starts=no"), contract.text());
        } finally {
            owner("delete from databasechangelog where filename = '" + NEWER_FILE + "'");
        }
    }

    @Test
    @Order(3)
    void expandOnlyWithNothingPendingRunsNothingAndGrants() {
        Run run = step("apply", "--expand-only", "--runtime-user", RUNTIME_USER);
        assertEquals(0, run.code(), run.text());
        assertTrue(run.text().contains("0 expand changeset(s) run; 0 contract changeset(s) wait"), run.text());
        assertTrue(run.text().contains("Expand step done."), run.text());
    }

    @Test
    @Order(4)
    void aPendingAppChangesetWithoutALabelRefusesExpandOnlyAndTheJarWouldNotStart() throws SQLException {
        withLastRowAside("databasechangelog", "orderexecuted", "coalesce(labels, '') = ''", () -> {
            Run expand = step("apply", "--expand-only");
            assertEquals(2, expand.code(), expand.text());
            assertTrue(expand.text().contains("EXPAND_ONLY_REFUSED: 1 pending app changeset(s) labelled neither expand nor"
                    + " contract"), expand.text());
            assertFalse(expand.text().contains("Expand step done."), expand.text());
            Run check = step("check-app");
            assertEquals(RollingSchema.WOULD_NOT_START, check.code(), check.text());
            assertTrue(check.text().contains("verdict=OLDER "), check.text());
        });
        assertEquals(0, step("check-app").code(), "the row is back");
    }

    @Test
    @Order(5)
    void aPlatformRunWithAPendingMigrationRefusesExpandOnly() throws SQLException {
        SchemaStep.PlatformRun run = SchemaStep.PLATFORM_RUNS.getFirst();
        withLastRowAside(run.historyTable(), "installed_rank", () -> {
            Run expand = step("apply", "--expand-only");
            assertEquals(2, expand.code(), expand.text());
            assertTrue(expand.text().contains("EXPAND_ONLY_REFUSED: " + run.name() + " has 1 pending migration(s)"),
                    expand.text());
        });
    }

    @Test
    @Order(6)
    void expandOnlyIsAnApplyOptionOnly() {
        Run run = step("status", "--expand-only");
        assertEquals(2, run.code(), run.text());
    }
}
