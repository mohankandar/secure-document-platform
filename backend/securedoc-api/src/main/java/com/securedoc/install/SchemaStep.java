package com.securedoc.install;

import com.documentplatform.fields.jdbc.FieldSchema;
import liquibase.integration.spring.SpringLiquibase;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.PrintStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * LexaVault's schema step (task 0037 step 3). In an installed product it is the only place the database is changed;
 * the app never changes it at startup (the {@code local} development profile is the one exception: it runs the
 * Liquibase changelog at start). Run it as the schema owner, before setup and before starting a new release:
 *
 * <ol>
 *   <li>the app's own tables: the Liquibase master changelog ({@value #CHANGELOG}, history table
 *       {@code databasechangelog});</li>
 *   <li>platform-identity: Flyway run {@code classpath:db/platform/identity}, history table {@code idn_schema_history};</li>
 *   <li>platform-licensing: Flyway run {@code classpath:db/platform/licensing}, history table {@code lic_schema_history}
 *       (the setup command stores the licence there; LexaVault reads it since task 0057);</li>
 *   <li>platform-notifications (task 0059): Flyway run {@code classpath:db/platform/notifications}, history table
 *       {@code notif_schema_history};</li>
 *   <li>platform-erase-log (task 0060): Flyway run {@code classpath:db/platform/erase-log}, history table
 *       {@code erl_schema_history};</li>
 *   <li>platform-fields (task 0061): Flyway run {@code classpath:db/platform/fields}, history table
 *       {@code fld_schema_history}. It runs first: {@link CaseFieldCarryOver} then moves the case fields of a database from
 *       before it, and the app's own tables that held them are dropped by the changelog.</li>
 * </ol>
 *
 * Usage (database settings in the environment only: {@code LEXAVAULT_SCHEMA_DB_URL}, {@code _USER}, {@code _PASSWORD}):
 * <pre>
 * schema-step apply [--runtime-user NAME]   run the six steps; with --runtime-user, give that user exactly the rights
 *                                           platform-core lists on the idn_, lic_, notif_, erl_ and fld_ tables, taking away any other
 *                                           right it has on them, and its rights on LexaVault's own tables (task 0114)
 * schema-step apply --expand-only [--runtime-user NAME]
 *                                           task 0284 (rolling patch): only the app changesets labelled expand, while the
 *                                           release before still runs; refused (2) when a pending app changeset is neither
 *                                           expand nor contract, or a platform run has pending migrations
 * schema-step check-app                     task 0284: whether this jar would start on this database (exit 0), or not (3)
 * schema-step status                        print each step's version
 * schema-step customer-installed            exit 0 when setup has stored a customer, 4 when not (for the local start)
 * </pre>
 * Exit codes: 0 done, 1 failed, 2 refused (bad option or settings), 3 this jar would not start (check-app only),
 * 4 no customer (customer-installed only).
 * Output names tables, versions and SQL states, never the password.
 */
public final class SchemaStep {

    static final String CHANGELOG = "classpath:db/changelog/db.changelog-master.xml";
    static final String ENV_PREFIX = "LEXAVAULT_SCHEMA";
    static final String PLATFORM_COMMENTS = "db/comments/platform-tables.sql";

    /** One platform Flyway run: its location, its history table and its version table. */
    record PlatformRun(String name, String location, String historyTable, String versionTable, String tablePrefix) {
    }

    static final List<PlatformRun> PLATFORM_RUNS = List.of(
            new PlatformRun("identity", "classpath:db/platform/identity", "idn_schema_history", "idn_schema_version", "idn_"),
            new PlatformRun("licensing", "classpath:db/platform/licensing", "lic_schema_history", "lic_schema_version", "lic_"),
            // Task 0059: the module names no history table of its own; this is the one its install guide proposes.
            new PlatformRun("notifications", "classpath:db/platform/notifications", "notif_schema_history",
                    "notif_schema_version", "notif_"),
            // Task 0060: where the database stands in the erase log (the log itself is kept outside it).
            new PlatformRun("erase log", "classpath:db/platform/erase-log", "erl_schema_history", "erl_schema_version", "erl_"),
            new PlatformRun("case fields", FieldSchema.LOCATION, FieldSchema.HISTORY_TABLE, FieldSchema.VERSION_TABLE, "fld_"));

    /** Task 0061: before the changelog, which drops the tables this one replaces. */
    static final PlatformRun FIELDS_RUN = PLATFORM_RUNS.getLast();

    private static final String DML = "select, insert, update, delete";

    /**
     * The tables where the app's database user gets less than SELECT, INSERT, UPDATE and DELETE (task 0054; platform-core
     * 0.7.0, docs/install/identity.md section 1 and licensing.md section 1). Histories and applied clock resets are insert
     * only; the latest time seen moves forward and is never deleted; the version floor is kept by the database itself.
     */
    static final Map<String, String> NARROWER_RIGHTS = Map.ofEntries(
            Map.entry("idn_schema_version", "select"),
            Map.entry("idn_grant_history", "select, insert"),
            Map.entry("idn_login_connection_history", "select, insert"),
            Map.entry("idn_machine_binding_history", "select, insert"),
            Map.entry("lic_schema_version", "select"),
            Map.entry("notif_schema_version", "select"),
            Map.entry("erl_schema_version", "select"),
            Map.entry("fld_schema_version", "select"),
            Map.entry("erl_position", "select, insert, update"),
            Map.entry("lic_version_floor", "select"),
            Map.entry("lic_last_seen", "select, insert, update"),
            Map.entry("lic_clock_reset", "select, insert"));

    private static final Pattern ROLE_NAME = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

    private final PrintStream out;
    private final PrintStream err;

    SchemaStep(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
    }

    public static void main(String[] args) {
        QuietLibraries.apply();
        System.exit(new SchemaStep(System.out, System.err).run(args, System.getenv()));
    }

    int run(String[] args, Map<String, String> env) {
        try {
            if (args.length == 0) throw usage("give apply, check-app, status or customer-installed");
            String runtimeUser = null;
            boolean expandOnly = false;
            for (int i = 1; i < args.length; i++) {
                if ("--runtime-user".equals(args[i]) && i + 1 < args.length && "apply".equals(args[0])) {
                    runtimeUser = args[++i];
                    if (!ROLE_NAME.matcher(runtimeUser).matches()) throw usage("--runtime-user must be a plain role name");
                } else if ("--expand-only".equals(args[i]) && "apply".equals(args[0]) && !expandOnly) {
                    expandOnly = true;
                } else {
                    throw usage("unknown option " + args[i]);
                }
            }
            InstallDb db = InstallDb.fromEnvironment(ENV_PREFIX, env);
            return switch (args[0]) {
                case "apply" -> expandOnly ? expandOnly(db, runtimeUser) : apply(db, runtimeUser);
                case "check-app" -> new RollingSchema(db, out).checkApp(contractPending(env));
                case "status" -> status(db);
                case "customer-installed" -> customerInstalled(db);
                default -> throw usage("unknown command " + args[0]);
            };
        } catch (InstallException e) {
            err.println(e.code() + ": " + e.getMessage());
            return e.exitCode();
        }
    }

    /** Task 0284: the app's switch {@code SECUREDOC_SCHEMA_CONTRACT_PENDING}, read the same way for check-app. */
    static boolean contractPending(Map<String, String> env) {
        String value = env.get("SECUREDOC_SCHEMA_CONTRACT_PENDING");
        return value == null || value.isBlank() || Boolean.parseBoolean(value.strip());
    }

    /** Task 0284: the expand step of a rolling patch, with the same grants as apply. */
    private int expandOnly(InstallDb db, String runtimeUser) {
        return new RollingSchema(db, out).expandOnly(runtimeUser == null ? null : () -> grantRuntimeUser(db, runtimeUser));
    }

    private int apply(InstallDb db, String runtimeUser) {
        out.println("Schema step: app tables (Liquibase) and the platform runs (Flyway). Nothing runs at startup.");
        migrate(db, FIELDS_RUN);
        new CaseFieldCarryOver(db, out).run();
        liquibaseUpdate(db);
        out.println("  app tables       up to date (" + CHANGELOG + ", history databasechangelog)");
        footprintMonths(db);
        for (PlatformRun run : PLATFORM_RUNS) {
            if (run != FIELDS_RUN) migrate(db, run);
        }
        platformComments(db);
        if (runtimeUser != null) grantRuntimeUser(db, runtimeUser);
        out.println("Schema step done.");
        return 0;
    }

    /** Task 0311: how many months of the case footprint the schema step makes, the current one first. */
    static final int FOOTPRINT_MONTHS_AHEAD = 24;

    /**
     * Task 0311 (design chat 2026-12-10 08:22): the case footprint's month partitions, the current UTC month and the next
     * 23, through footprint_add_month (changeset 114-05), on every apply. A month that exists is left as it is; a month
     * whose rows already sit in the default partition stays there (HAS_ROWS), so no row is ever moved. Nothing is removed.
     */
    private void footprintMonths(InstallDb db) {
        int created = 0;
        int held = 0;
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("select footprint_add_month((date_trunc('month', now() at time zone"
                     + " 'UTC') + make_interval(months => ?))::date)")) {
            for (int m = 0; m < FOOTPRINT_MONTHS_AHEAD; m++) {
                ps.setInt(1, m);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    String result = rs.getString(1);
                    if ("CREATED".equals(result)) created++;
                    if ("HAS_ROWS".equals(result)) held++;
                }
            }
        } catch (SQLException e) {
            throw new InstallException(1, "SCHEMA_STEP_FAILED", "case footprint months: SQL state " + e.getSQLState());
        }
        out.println("  " + pad("footprint") + " " + created + " month(s) made ahead" + (held == 0 ? ""
                : ", " + held + " month(s) left in the default partition (rows already there)"));
    }

    /**
     * Task 0118: the meaning of every platform-core table and column ({@value #PLATFORM_COMMENTS}, one COMMENT statement
     * per line). They run after the platform runs, which create those tables, on every apply: a comment is only text,
     * and setting it again changes nothing else. The app's own tables get theirs from the changelog.
     */
    private void platformComments(InstallDb db) {
        List<String> statements = platformCommentStatements();
        try (Connection c = db.open(); Statement s = c.createStatement()) {
            c.setAutoCommit(false);
            for (String sql : statements) s.execute(sql);
            c.commit();
        } catch (SQLException e) {
            throw new InstallException(1, "SCHEMA_STEP_FAILED", "platform comments (" + PLATFORM_COMMENTS + "): SQL state "
                    + e.getSQLState());
        }
        out.println("  " + pad("comments") + " " + statements.size() + " platform-core comment(s) set");
    }

    static List<String> platformCommentStatements() {
        List<String> statements = new ArrayList<>();
        for (String line : DataDictionary.resource(PLATFORM_COMMENTS).split("\n")) {
            String sql = line.strip();
            if (sql.isEmpty() || sql.startsWith("--")) continue;
            if (!sql.startsWith("COMMENT ON ") || !sql.endsWith(";")) {
                throw new InstallException(1, "SCHEMA_STEP_FAILED", PLATFORM_COMMENTS + " holds a line that is not one COMMENT statement");
            }
            statements.add(sql.substring(0, sql.length() - 1));
        }
        return statements;
    }

    private void migrate(InstallDb db, PlatformRun run) {
        MigrateResult result;
        try {
            result = flyway(db, run).migrate();
        } catch (RuntimeException e) {
            throw new InstallException(1, "SCHEMA_STEP_FAILED", run.name() + " (" + run.location() + "): "
                    + e.getClass().getSimpleName());
        }
        out.println("  " + pad(run.name()) + " " + result.migrationsExecuted + " migration(s) run, at version "
                + (result.targetSchemaVersion == null ? result.initialSchemaVersion : result.targetSchemaVersion)
                + " (history " + run.historyTable() + ")");
    }

    private int status(InstallDb db) {
        try (Connection c = db.open()) {
            out.println("  app tables       " + count(c, "select count(*) from databasechangelog") + " changesets");
            for (PlatformRun run : PLATFORM_RUNS) {
                Long v = tableExists(c, run.versionTable())
                        ? count(c, "select max(version) from " + run.versionTable()) : null;
                out.println("  " + pad(run.name()) + " " + (v == null ? "not installed" : "version " + v));
            }
            return 0;
        } catch (SQLException e) {
            throw new InstallException(1, "SCHEMA_STATUS_FAILED", "SQL state " + e.getSQLState());
        }
    }

    private int customerInstalled(InstallDb db) {
        try (Connection c = db.open()) {
            if (!tableExists(c, "idn_customer")) {
                throw new InstallException(2, "IDN_TABLES_MISSING", "run the schema step first (schema-step apply)");
            }
            long customers = count(c, "select count(*) from idn_customer");
            out.println(customers == 0 ? "No customer is stored yet: run setup." : "A customer is stored.");
            return customers == 0 ? 4 : 0;
        } catch (SQLException e) {
            throw new InstallException(1, "SCHEMA_STATUS_FAILED", "SQL state " + e.getSQLState());
        }
    }

    static Flyway flyway(InstallDb db, PlatformRun run) {
        return Flyway.configure(SchemaStep.class.getClassLoader())
                .dataSource(db.url(), db.user(), db.password())
                .locations(run.location())
                .table(run.historyTable())
                // The schema already holds the app's tables: start this run's own history at 0, so its V1 runs.
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .cleanDisabled(true)
                .createSchemas(false)
                .load();
    }

    /**
     * The app's changelog through Spring's own Liquibase runner, exactly as the app ran it at startup until now, so the
     * changesets are recorded under the same file names and a database the app already set up is left as it is.
     */
    private static void liquibaseUpdate(InstallDb db) {
        liquibaseUpdate(db, null);
    }

    /** With a label filter (task 0284: {@code expand}), only the changesets that carry it run. */
    static void liquibaseUpdate(InstallDb db, String labelFilter) {
        try {
            SpringLiquibase liquibase = new SpringLiquibase();
            liquibase.setDataSource(new DriverManagerDataSource(db.url(), db.user(), db.password()));
            liquibase.setChangeLog(CHANGELOG);
            if (labelFilter != null) liquibase.setLabelFilter(labelFilter);
            liquibase.setResourceLoader(new DefaultResourceLoader(SchemaStep.class.getClassLoader()));
            liquibase.afterPropertiesSet();
        } catch (Exception e) {
            throw new InstallException(1, "SCHEMA_STEP_FAILED", "app tables (Liquibase): " + e.getClass().getSimpleName());
        }
    }

    /**
     * Exactly the rights of platform-core's install guides on the platform tables ({@link #NARROWER_RIGHTS}, else DML), and
     * none on Flyway's own history tables. Rights an earlier release gave that are no longer needed are taken away: each
     * table's rights are revoked and granted again, in one transaction. A user that owns the tables keeps every right
     * whatever is revoked, so it is refused: the app's user must not be the schema owner.
     */
    private void grantRuntimeUser(InstallDb db, String runtimeUser) {
        try (Connection c = db.open(); Statement s = c.createStatement()) {
            c.setAutoCommit(false);
            int granted = 0;
            for (PlatformRun run : PLATFORM_RUNS) {
                for (String table : tables(c, run.tablePrefix())) {
                    if (owns(c, runtimeUser, table)) {
                        throw new InstallException(2, "RUNTIME_USER_OWNS_TABLES", runtimeUser + " owns " + table
                                + ": the app's database user must not own the tables. Give another user, or leave out "
                                + "--runtime-user where the app connects as the schema owner (local development)");
                    }
                    // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
                    s.execute("revoke all on " + table + " from \"" + runtimeUser + "\""); // nosemgrep
                    if (table.equals(run.historyTable())) continue;
                    // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
                    s.execute("grant " + NARROWER_RIGHTS.getOrDefault(table, DML) + " on " + table + " to \"" + runtimeUser + "\""); // nosemgrep
                    granted++;
                }
            }
            // Task 0114 (install proof): LexaVault's own tables too, so the app runs with an everyday account. The audit
            // trail is added to and read, never changed (as migration 088 holds for the schema owner); Liquibase's own
            // tables get nothing. Sequences: their next values.
            int app = 0;
            for (String table : appTables(c)) {
                if (owns(c, runtimeUser, table)) {
                    throw new InstallException(2, "RUNTIME_USER_OWNS_TABLES", runtimeUser + " owns " + table
                            + ": the app's database user must not own the tables. Give another user, or leave out "
                            + "--runtime-user where the app connects as the schema owner (local development)");
                }
                // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
                s.execute("revoke all on " + table + " from \"" + runtimeUser + "\""); // nosemgrep
                if (LIQUIBASE_TABLES.contains(table) || appGetsNothing(table)) continue;
                // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
                s.execute("grant " + APP_NARROWER_RIGHTS.getOrDefault(table, DML) + " on " + table + " to \"" // nosemgrep
                        + runtimeUser + "\"");
                app++;
            }
            // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
            s.execute("grant usage, select on all sequences in schema " + currentSchema(c) + " to \"" + runtimeUser + "\""); // nosemgrep
            // Task 0276 (design chat 7 Dec 03:52; a change to task 0114, which gave Liquibase's tables nothing): the app reads
            // which changesets have run, to check at start that its release fits (AppSchemaCheck). Four columns, read only.
            // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
            s.execute("grant select (id, author, filename, labels) on databasechangelog to \"" + runtimeUser + "\""); // nosemgrep
            // Task 0311 (design chat 2026-12-10 08:22): the app may make footprint months ahead, never remove one; the
            // function runs as the schema owner and refuses an earlier month.
            if (functionExists(c, "footprint_add_month")) {
                // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
                s.execute("grant execute on function footprint_add_month(date) to \"" + runtimeUser + "\""); // nosemgrep
            }
            c.commit();
            out.println("  runtime user     rights set on " + granted + " platform tables and " + app + " LexaVault tables");
        } catch (SQLException e) {
            throw new InstallException(1, "SCHEMA_GRANT_FAILED", "SQL state " + e.getSQLState());
        }
    }

    /** Task 0114: Liquibase's own bookkeeping; the app never needs it. */
    static final java.util.Set<String> LIQUIBASE_TABLES = java.util.Set.of("databasechangelog", "databasechangeloglock");

    /** Task 0114: LexaVault's tables where the app's user gets less than SELECT, INSERT, UPDATE and DELETE. */
    static final Map<String, String> APP_NARROWER_RIGHTS = Map.of("audit_records", "select, insert",
            // Task 0294: the redaction records are insert only too.
            "document_redaction_records", "select, insert",
            // Task 0311: the case footprint is insert only; its contract lookup is kept up by the database trigger.
            "case_footprint_events", "select, insert",
            "case_footprint_identifiers", "select");

    /**
     * Task 0311: tables the app's user gets no right on at all. The footprint's chain heads are moved only by the insert
     * trigger (it runs as the schema owner). The footprint's partitions are reached only through case_footprint_events,
     * whose rights PostgreSQL checks for every row in them; a right on a partition itself would let the app change or
     * delete history past the parent's insert-only rule.
     */
    static boolean appGetsNothing(String table) {
        return table.equals("case_footprint_chain_heads") || table.startsWith("case_footprint_events_");
    }

    /** Task 0114: every table of the schema that is not a platform run's. */
    private static List<String> appTables(Connection c) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("select table_name from information_schema.tables "
                + "where table_schema = current_schema() and table_type = 'BASE TABLE' order by table_name");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String table = rs.getString(1);
                if (PLATFORM_RUNS.stream().noneMatch(run -> table.startsWith(run.tablePrefix()))) out.add(table);
            }
        }
        return out;
    }

    private static String currentSchema(Connection c) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("select current_schema()")) {
            rs.next();
            return "\"" + rs.getString(1) + "\"";
        }
    }

    private static boolean owns(Connection c, String user, String table) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select 1 from pg_catalog.pg_tables where schemaname = current_schema() "
                + "and tablename = ? and tableowner = ?")) {
            ps.setString(1, table);
            ps.setString(2, user);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static List<String> tables(Connection c, String prefix) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("select table_name from information_schema.tables "
                + "where table_schema = current_schema() and table_name like ? order by table_name")) {
            ps.setString(1, prefix.replace("_", "\\_") + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    private static boolean functionExists(Connection c, String name) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace"
                + " where n.nspname = current_schema() and p.proname = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    static boolean tableExists(Connection c, String table) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select 1 from information_schema.tables "
                + "where table_schema = current_schema() and table_name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static Long count(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            long v = rs.getLong(1);
            return rs.wasNull() ? null : v;
        }
    }

    private static String pad(String name) {
        return String.format("%-16s", name);
    }

    private static InstallException usage(String why) {
        return new InstallException(2, "BAD_OPTION", why + ". Usage: schema-step apply [--runtime-user NAME] | status | "
                + "customer-installed");
    }
}
