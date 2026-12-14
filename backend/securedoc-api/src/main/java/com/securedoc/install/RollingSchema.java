package com.securedoc.install;

import com.securedoc.platform.api.config.AppSchemaCheck;
import com.securedoc.platform.api.config.AppSchemaCompatibility.ChangeSetKey;
import com.securedoc.platform.api.config.AppSchemaCompatibility.Result;
import com.securedoc.platform.api.config.AppSchemaCompatibility.Verdict;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Task 0284 (rolling patch): the schema step's two commands for patching one server at a time.
 *
 * <ul>
 *   <li>{@code apply --expand-only}: while the release before still runs on the other servers, only the app changesets
 *       labelled {@code expand} run (docs/install/SCHEMA_STEP.md). Fail closed: refused when a pending app changeset is
 *       neither {@code expand} nor {@code contract} (nothing says the release before can run with it), or when a
 *       platform-core run has pending migrations (they carry no label). Then the patch needs every server stopped.</li>
 *   <li>{@code check-app}: whether this jar would start on this database, by the same comparison the app makes at start
 *       ({@link AppSchemaCheck}), without starting it. The rolling-patch script asks it before it stops any server.</li>
 * </ul>
 * Output names counts and changeset ids only.
 */
final class RollingSchema {

    /** Exit code of check-app when this jar would not start. */
    static final int WOULD_NOT_START = 3;

    private final InstallDb db;
    private final PrintStream out;

    RollingSchema(InstallDb db, PrintStream out) {
        this.db = db;
        this.out = out;
    }

    int expandOnly(Runnable grants) {
        out.println("Schema step, expand only (rolling patch): the app changesets labelled expand. Nothing else runs.");
        for (SchemaStep.PlatformRun run : SchemaStep.PLATFORM_RUNS) {
            int pending;
            try {
                pending = SchemaStep.flyway(db, run).info().pending().length;
            } catch (RuntimeException e) {
                throw new InstallException(1, "SCHEMA_STEP_FAILED", run.name() + " (" + run.location() + "): "
                        + e.getClass().getSimpleName());
            }
            if (pending > 0) {
                throw new InstallException(2, "EXPAND_ONLY_REFUSED", run.name() + " has " + pending + " pending"
                        + " migration(s), which carry no expand label: stop every server and run apply");
            }
        }
        List<ChangeSetKey> pending = pending();
        List<String> neither = new ArrayList<>();
        int expand = 0;
        int contract = 0;
        for (ChangeSetKey c : pending) {
            if (isExpand(c)) expand++;
            else if (isContract(c)) contract++;
            else neither.add(c.id());
        }
        if (!neither.isEmpty()) {
            throw new InstallException(2, "EXPAND_ONLY_REFUSED", neither.size() + " pending app changeset(s) labelled"
                    + " neither expand nor contract (first " + neither.subList(0, Math.min(3, neither.size()))
                    + "): stop every server and run apply");
        }
        // Liquibase runs a changeset without labels whatever the filter: the refusal above leaves none of those pending,
        // so the filter runs the expand changesets and leaves the contract ones.
        SchemaStep.liquibaseUpdate(db, "expand");
        out.println("  app tables       " + expand + " expand changeset(s) run; " + contract
                + " contract changeset(s) wait for apply, once every server runs this release");
        if (grants != null) grants.run();
        out.println("Expand step done.");
        return 0;
    }

    int checkApp(boolean contractPending) {
        List<ChangeSetKey> release = release();
        Result result = AppSchemaCheck.verdict(release, history(), contractPending);
        boolean starts = result.verdict() == Verdict.MATCH || result.verdict() == Verdict.NEWER_EXPAND
                || result.verdict() == Verdict.OLDER_CONTRACT_PENDING;
        out.println("APP_SCHEMA_CHECK verdict=" + result.verdict() + " changesets=" + release.size()
                + " missing=" + result.missing() + " newer=" + result.unknown() + " newerNotExpand=" + result.unknownNotExpand()
                + (result.examples().isEmpty() ? "" : " first=" + result.examples())
                + (starts ? " starts=yes" : " starts=no"));
        return starts ? 0 : WOULD_NOT_START;
    }

    /** This jar's app changesets the database has not run, in changelog order. */
    private List<ChangeSetKey> pending() {
        Set<String> done = new HashSet<>();
        for (ChangeSetKey row : history()) done.add(keyOf(row));
        List<ChangeSetKey> pending = new ArrayList<>();
        for (ChangeSetKey c : release()) {
            if (!done.contains(keyOf(c))) pending.add(c);
        }
        return pending;
    }

    private static List<ChangeSetKey> release() {
        try {
            return AppSchemaCheck.release();
        } catch (IllegalStateException e) {
            throw new InstallException(1, "SCHEMA_STEP_FAILED", e.getMessage());
        }
    }

    private List<ChangeSetKey> history() {
        try {
            return AppSchemaCheck.history(new DriverManagerDataSource(db.url(), db.user(), db.password()));
        } catch (IllegalStateException e) {
            // No history at all is a database the schema step never ran on: not a rolling patch.
            throw new InstallException(2, "APP_HISTORY_UNREADABLE", e.getMessage());
        }
    }

    private static String keyOf(ChangeSetKey c) {
        String file = c.file() == null ? "" : c.file().replace('\\', '/');
        return c.id() + "::" + c.author() + "::" + file.substring(file.lastIndexOf('/') + 1);
    }

    private static boolean isExpand(ChangeSetKey c) {
        return labelled(c, "expand");
    }

    private static boolean isContract(ChangeSetKey c) {
        return labelled(c, "contract");
    }

    private static boolean labelled(ChangeSetKey c, String wanted) {
        if (c.labels() == null) return false;
        for (String label : c.labels().split(",")) {
            if (wanted.equalsIgnoreCase(label.strip())) return true;
        }
        return false;
    }
}
