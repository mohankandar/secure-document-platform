package com.securedoc.install;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.infrastructure.footprint.JdbcCaseFootprint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0311 (part 1) on PostgreSQL: the case footprint is insert only for the app's database user, its hash chain is
 * written by the database, and a changed row breaks the chain. The schema step runs with --runtime-user, as on every
 * customer install. Runs only when {@code LEXAVAULT_TEST_PG_URL}, {@code _USER} and {@code _PASSWORD} point at a
 * throwaway server; it makes and drops its own database there. The normal build skips it.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CaseFootprintPostgresTest {

    private static ThrowawayDatabase db;
    private static final String APP_USER = "lv_fp_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String APP_PASSWORD = UUID.randomUUID().toString();
    private static final String ENTITY_A = UUID.randomUUID().toString();
    private static final String ENTITY_B = UUID.randomUUID().toString();
    private static final String CASE = UUID.randomUUID().toString();

    private static final String THIS_MONTH = "case_footprint_events_" + month(0);

    /** A UTC month's partition suffix, {@code yYYYYmMM}, {@code ahead} months from now. */
    private static String month(int ahead) {
        java.time.YearMonth m = java.time.YearMonth.now(java.time.ZoneOffset.UTC).plusMonths(ahead);
        return String.format("y%04dm%02d", m.getYear(), m.getMonthValue());
    }

    private static String firstDay(int ahead) {
        return java.time.YearMonth.now(java.time.ZoneOffset.UTC).plusMonths(ahead).atDay(1).toString();
    }

    /** The trigger's hash, worked out again in SQL: what a verify run does. */
    private static final String RECOMPUTED = "encode(sha256(convert_to(concat_ws('|', prev_hash, tenant_id::text, "
            + "chain_seq::text, to_char(occurred_at at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"'), kind, "
            + "id::text, package_id::text, coalesce(identifier_key, ''), coalesce(identifier_shown, ''), about::text), "
            + "'UTF8')), 'hex')";

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("footprint");
        db.onServer("create role " + APP_USER + " login password '" + APP_PASSWORD + "'");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream print = new PrintStream(out, true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(print, print).run(new String[] {"apply", "--runtime-user", APP_USER},
                db.env(SchemaStep.ENV_PREFIX)), out.toString(StandardCharsets.UTF_8));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + APP_USER);
        }
    }

    private static String insert(String entity, String kind, String key, String about) {
        return "insert into case_footprint_events (id, tenant_id, occurred_at, package_id, kind, identifier_key, about) "
                + "values ('" + UUID.randomUUID() + "', '" + entity + "', now(), '" + CASE + "', '" + kind + "', "
                + (key == null ? "null" : "'" + key + "'") + ", '" + about + "'::jsonb)";
    }

    @Test
    @Order(1)
    void theAppAddsEventsAndTheDatabaseChainsThemPerEntity() throws SQLException {
        try (Connection c = db.connectAs(APP_USER, APP_PASSWORD); Statement s = c.createStatement()) {
            s.execute(insert(ENTITY_A, "INTAKE", "k1", "{\"documents\": 2, \"pages\": 3}"));
            s.execute(insert(ENTITY_A, "PROCESSED", "k1", "{\"covered\": 4}"));
            s.execute(insert(ENTITY_B, "INTAKE", "k9", "{\"documents\": 1}"));
            s.execute(insert(ENTITY_A, "DELIVERED", "k1", "{\"receipt\": \"R-1\"}"));
            try (ResultSet r = s.executeQuery("select identifier_key, cases from case_footprint_identifiers "
                    + "where tenant_id = '" + ENTITY_A + "'")) {
                assertTrue(r.next());
                assertEquals("k1", r.getString(1));
                assertEquals(1, r.getInt(2), "one INTAKE, so one case");
            }
        }
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("select chain_seq, prev_hash, row_hash, " + RECOMPUTED
                    + " from case_footprint_events where tenant_id = '" + ENTITY_A + "' order by chain_seq")) {
                String prev = "0".repeat(64);
                for (int seq = 1; seq <= 3; seq++) {
                    assertTrue(r.next());
                    assertEquals(seq, r.getLong(1));
                    assertEquals(prev, r.getString(2), "each row points at the one before");
                    assertEquals(r.getString(4), r.getString(3), "the stored hash is the recomputed one");
                    prev = r.getString(3);
                }
            }
            try (ResultSet r = s.executeQuery("select last_seq from case_footprint_chain_heads where tenant_id = '"
                    + ENTITY_B + "'")) {
                assertTrue(r.next());
                assertEquals(1, r.getLong(1), "every entity has its own chain");
            }
        }
    }

    @Test
    @Order(2)
    void theAppCanNeitherChangeNorRemoveHistoryNorMoveTheHead() throws SQLException {
        try (Connection c = db.connectAs(APP_USER, APP_PASSWORD); Statement s = c.createStatement()) {
            for (String refused : new String[] {
                    "update case_footprint_events set about = '{}'::jsonb",
                    "delete from case_footprint_events",
                    "truncate case_footprint_events",
                    "update case_footprint_events_default set about = '{}'::jsonb",
                    "delete from case_footprint_events_default",
                    "update " + THIS_MONTH + " set about = '{}'::jsonb",
                    "delete from " + THIS_MONTH,
                    "truncate " + THIS_MONTH,
                    "drop table " + THIS_MONTH,
                    "alter table case_footprint_events detach partition " + THIS_MONTH,
                    "insert into case_footprint_events_default (id, tenant_id, occurred_at, package_id, kind, chain_seq, "
                            + "prev_hash, row_hash) values ('" + UUID.randomUUID() + "', '" + ENTITY_A + "', now(), '"
                            + CASE + "', 'INTAKE', 99, repeat('0', 64), repeat('0', 64))",
                    "select count(*) from case_footprint_chain_heads",
                    "update case_footprint_chain_heads set last_seq = 0",
                    "update case_footprint_identifiers set cases = 0",
                    "delete from case_footprint_identifiers",
                    "insert into case_footprint_identifiers (tenant_id, identifier_key, first_at, last_at, cases) "
                            + "values ('" + ENTITY_A + "', 'x', now(), now(), 1)"}) {
                SQLException e = assertThrows(SQLException.class, () -> s.execute(refused), refused);
                assertEquals("42501", e.getSQLState(), refused + ": " + e.getMessage());
            }
        }
    }

    @Test
    @Order(3)
    void aRowChangedBehindTheAppsBackNoLongerMatchesItsHash() throws SQLException {
        // The tamper test of the design (owner 11:17): the database owner changes a row directly.
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.execute("update case_footprint_events set about = '{\"covered\": 0}'::jsonb where tenant_id = '" + ENTITY_A
                    + "' and chain_seq = 2");
            try (ResultSet r = s.executeQuery("select count(*) from case_footprint_events where tenant_id = '" + ENTITY_A
                    + "' and row_hash <> " + RECOMPUTED)) {
                assertTrue(r.next());
                assertEquals(1, r.getInt(1), "the changed row is found");
            }
        }
    }

    @Test
    @Order(4)
    void theSchemaStepMakesTheCurrentMonthAndTheNext23AndEveryRowLandsInItsMonth() throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("select count(*) from pg_inherits i join pg_class p on p.oid = i.inhparent "
                    + "join pg_class k on k.oid = i.inhrelid where p.relname = 'case_footprint_events' "
                    + "and k.relname ~ '^case_footprint_events_y[0-9]{4}m[0-9]{2}$'")) {
                assertTrue(r.next());
                assertEquals(SchemaStep.FOOTPRINT_MONTHS_AHEAD, r.getInt(1));
            }
            for (String name : new String[] {THIS_MONTH, "case_footprint_events_" + month(23)}) {
                try (ResultSet r = s.executeQuery("select obj_description(to_regclass('" + name + "'), 'pg_class')")) {
                    assertTrue(r.next());
                    assertTrue(r.getString(1) != null && r.getString(1).startsWith("The case footprint for "), name);
                }
            }
            try (ResultSet r = s.executeQuery("select count(*) from case_footprint_events_default")) {
                assertTrue(r.next());
                assertEquals(0, r.getInt(1), "this month's rows are in this month's partition, not the default");
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream print = new PrintStream(out, true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(print, print).run(new String[] {"apply", "--runtime-user", APP_USER},
                db.env(SchemaStep.ENV_PREFIX)), out.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("0 month(s) made ahead"),
                "a second run makes nothing: " + out.toString(StandardCharsets.UTF_8));
    }

    @Test
    @Order(5)
    void theAppMayMakeMonthsAheadButNeverAnEarlierOne() throws SQLException {
        try (Connection c = db.connectAs(APP_USER, APP_PASSWORD); Statement s = c.createStatement()) {
            assertEquals("EXISTS", one(s, "select footprint_add_month('" + firstDay(1) + "')"));
            assertEquals("CREATED", one(s, "select footprint_add_month('" + firstDay(30) + "')"));
            for (String refused : new String[] {
                    "select footprint_add_month('" + firstDay(-1) + "')",
                    "select footprint_add_month('" + java.time.LocalDate.parse(firstDay(2)).plusDays(3) + "')",
                    "select footprint_add_month(null)"}) {
                SQLException e = assertThrows(SQLException.class, () -> s.execute(refused), refused);
                assertEquals("P0001", e.getSQLState(), refused + ": " + e.getMessage());
            }
            SQLException e = assertThrows(SQLException.class,
                    () -> s.execute("drop table case_footprint_events_" + month(30)));
            assertEquals("42501", e.getSQLState(), "a month the app made is still the schema owner's: " + e.getMessage());
        }
    }

    @Test
    @Order(6)
    void aMonthWhoseRowsAreAlreadyInTheDefaultPartitionStaysThere() throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.execute("insert into case_footprint_events (id, tenant_id, occurred_at, package_id, kind, about) values ('"
                    + UUID.randomUUID() + "', '" + ENTITY_B + "', '" + firstDay(40) + "T12:00:00Z', '" + CASE
                    + "', 'INTAKE', '{}'::jsonb)");
            assertEquals("HAS_ROWS", one(s, "select footprint_add_month('" + firstDay(40) + "')"));
            assertEquals("1", one(s, "select count(*) from case_footprint_events_default"));
            assertEquals(null, one(s, "select to_regclass('case_footprint_events_" + month(40) + "')"));
        }
    }

    @Test
    @Order(7)
    void theDataDictionaryListsTheFootprintOnceWithoutItsPartitions() throws SQLException {
        try (Connection c = db.connect()) {
            var names = DataDictionary.read(c).stream().map(DataDictionary.Table::name).toList();
            assertTrue(names.contains("case_footprint_events"), names.toString());
            assertTrue(names.stream().noneMatch(n -> n.startsWith("case_footprint_events_")), names.toString());
        }
    }

    /**
     * The app's adapter, both ways (its own JdbcTemplate, and the caller's connection): the database chains its rows,
     * the facts arrive as JSON, and the shown identifier is kept only when given.
     */
    @Test
    @Order(8)
    void theAdapterWritesAnEventTheDatabaseChains() throws SQLException {
        UUID entity = UUID.randomUUID();
        UUID caseId = UUID.randomUUID();
        String key = "f1." + "A".repeat(43);
        try (Connection c = db.connectAs(APP_USER, APP_PASSWORD)) {
            new JdbcCaseFootprint(new JdbcTemplate(new SingleConnectionDataSource(c, true))).record(new FootprintEvent(
                    UUID.randomUUID(), entity, Instant.now(), caseId, FootprintEvent.Kind.INTAKE, key, "C-100",
                    Map.of("documents", 2, "sourceKind", "UPLOAD")));
            JdbcCaseFootprint.insert(c, new FootprintEvent(UUID.randomUUID(), entity, Instant.now(), caseId,
                    FootprintEvent.Kind.FILES_ERASED, key, null, Map.of("originals", 2, "onTime", true)));
        }
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            assertEquals("2", one(s, "select count(*) from case_footprint_events where tenant_id = '" + entity
                    + "' and chain_seq in (1, 2) and row_hash = " + RECOMPUTED));
            assertEquals("2", one(s, "select about ->> 'documents' from case_footprint_events where tenant_id = '"
                    + entity + "' and kind = 'INTAKE'"));
            assertEquals("true", one(s, "select about ->> 'onTime' from case_footprint_events where tenant_id = '"
                    + entity + "' and kind = 'FILES_ERASED'"));
            assertEquals("C-100", one(s, "select string_agg(coalesce(identifier_shown, '-'), ',' order by chain_seq) "
                    + "from case_footprint_events where tenant_id = '" + entity + "' and kind = 'INTAKE'"));
            assertEquals("1", one(s, "select cases from case_footprint_identifiers where tenant_id = '" + entity
                    + "' and identifier_key = '" + key + "'"));
        }
    }

    private static String one(Statement s, String sql) throws SQLException {
        try (ResultSet r = s.executeQuery(sql)) {
            assertTrue(r.next());
            return r.getString(1);
        }
    }
}
