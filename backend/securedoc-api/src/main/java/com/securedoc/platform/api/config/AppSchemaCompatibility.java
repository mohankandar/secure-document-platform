package com.securedoc.platform.api.config;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Task 0276: does this release fit the database's app tables? Compares the changesets in this jar's changelog with those
 * the database has run (Liquibase's {@code databasechangelog}), under the expand/contract rule of SCHEMA_STEP.md.
 *
 * <ul>
 *   <li>A changeset of this release the database lacks: the schema is older; run the schema step ({@link Verdict#OLDER}).
 *       Task 0284: when every one it lacks is labelled {@code contract} (it removes what only the release before used),
 *       this release can run before that step ({@link Verdict#OLDER_CONTRACT_PENDING}); the caller decides whether it may.</li>
 *   <li>Changesets the database has and this release does not know: a newer release's. This release starts only when each
 *       is labelled {@code expand} (it leaves the release before working; {@link Verdict#NEWER_EXPAND}), else not
 *       ({@link Verdict#NEWER}): a changeset without the label counts as a contract step.</li>
 *   <li>Changesets of files this release removed on purpose ({@link #RETIRED_FILES}) are left out.</li>
 * </ul>
 * A changeset is known by its id, author and file name (without its folder, as Liquibase records the path as included).
 */
public final class AppSchemaCompatibility {

    /** Changelog files removed from the release after they had run (their rows stay in older databases). */
    static final Set<String> RETIRED_FILES = Set.of(
            "035-local-demo-users.xml",
            "037-r1b-shared-issuer-active-bindings.xml",
            "093-case-batches-versions.xml",
            "095-drop-document-intelligence.xml",
            "095-retired-document-intelligence.xml");

    public enum Verdict { MATCH, OLDER, OLDER_CONTRACT_PENDING, NEWER, NEWER_EXPAND }

    /** One changeset: id, author, file name; labels as Liquibase stores them (comma-separated, may be empty). */
    public record ChangeSetKey(String id, String author, String file, String labels) {
        String key() {
            return id + "::" + author + "::" + fileName(file);
        }

        boolean expand() {
            return labelled("expand");
        }

        /** Task 0284: removes what only the release before used; runs after every server runs this release. */
        boolean contract() {
            return labelled("contract");
        }

        private boolean labelled(String wanted) {
            if (labels == null) return false;
            for (String label : labels.split(",")) {
                if (wanted.equals(label.strip().toLowerCase(Locale.ROOT))) return true;
            }
            return false;
        }
    }

    /** The outcome, with counts and at most a few changeset ids (never data). */
    public record Result(Verdict verdict, int missing, int unknown, int unknownNotExpand, List<String> examples) { }

    private AppSchemaCompatibility() { }

    static String fileName(String path) {
        if (path == null) return "";
        String p = path.replace('\\', '/');
        return p.substring(p.lastIndexOf('/') + 1);
    }

    public static Result compare(Collection<ChangeSetKey> release, Collection<ChangeSetKey> database) {
        Set<String> inDatabase = new TreeSet<>();
        for (ChangeSetKey row : database) inDatabase.add(row.key());
        Set<String> inRelease = new TreeSet<>();
        for (ChangeSetKey c : release) inRelease.add(c.key());

        List<String> missing = new ArrayList<>();
        List<String> missingNotContract = new ArrayList<>();
        for (ChangeSetKey c : release) {
            if (inDatabase.contains(c.key())) continue;
            missing.add(c.id());
            if (!c.contract()) missingNotContract.add(c.id());
        }
        int unknown = 0;
        List<String> notExpand = new ArrayList<>();
        for (ChangeSetKey row : database) {
            if (inRelease.contains(row.key()) || RETIRED_FILES.contains(fileName(row.file()))) continue;
            unknown++;
            if (!row.expand()) notExpand.add(row.id());
        }
        if (!missingNotContract.isEmpty()) {
            return new Result(Verdict.OLDER, missing.size(), unknown, notExpand.size(), first(missingNotContract));
        }
        // Only contract steps missing, and the database is ahead by a contract step too: the newer refusal wins below.
        if (!missing.isEmpty() && notExpand.isEmpty()) {
            return new Result(Verdict.OLDER_CONTRACT_PENDING, missing.size(), unknown, 0, first(missing));
        }
        if (!notExpand.isEmpty()) return new Result(Verdict.NEWER, 0, unknown, notExpand.size(), first(notExpand));
        if (unknown > 0) return new Result(Verdict.NEWER_EXPAND, 0, unknown, 0, List.of());
        return new Result(Verdict.MATCH, 0, 0, 0, List.of());
    }

    private static List<String> first(List<String> ids) {
        return List.copyOf(ids.subList(0, Math.min(3, ids.size())));
    }
}
