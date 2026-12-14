package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.AppSchemaCompatibility.ChangeSetKey;
import com.securedoc.platform.api.config.AppSchemaCompatibility.Result;
import com.securedoc.platform.api.config.AppSchemaCompatibility.Verdict;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0276: the expand/contract rule as the start check applies it. */
class AppSchemaCompatibilityTest {

    private static ChangeSetKey jar(String id, String file) {
        return new ChangeSetKey(id, "lexavault", file, "");
    }

    private static ChangeSetKey row(String id, String file, String labels) {
        return new ChangeSetKey(id, "lexavault", file, labels);
    }

    private static final List<ChangeSetKey> RELEASE = List.of(
            jar("001-01", "db/changelog/001-initial-schema.xml"),
            jar("002-01", "db/changelog/002-findings-table.xml"));

    private static List<ChangeSetKey> database(ChangeSetKey... more) {
        List<ChangeSetKey> rows = new ArrayList<>(List.of(
                row("001-01", "db/changelog/001-initial-schema.xml", null),
                row("002-01", "db/changelog/002-findings-table.xml", "")));
        rows.addAll(List.of(more));
        return rows;
    }

    @Test
    void theSameChangesetsMatch() {
        assertEquals(Verdict.MATCH, AppSchemaCompatibility.compare(RELEASE, database()).verdict());
    }

    @Test
    void aChangesetOfTheReleaseMissingInTheDatabaseIsAnOlderSchema() {
        Result r = AppSchemaCompatibility.compare(RELEASE, List.of(row("001-01", "db/changelog/001-initial-schema.xml", null)));
        assertEquals(Verdict.OLDER, r.verdict());
        assertEquals(1, r.missing());
        assertEquals(List.of("002-01"), r.examples());
    }

    @Test
    void newerChangesetsAllLabelledExpandAreAccepted() {
        Result r = AppSchemaCompatibility.compare(RELEASE, database(
                row("110-01", "db/changelog/110-new-table.xml", "expand"),
                row("110-02", "db/changelog/110-new-table.xml", "other, Expand")));
        assertEquals(Verdict.NEWER_EXPAND, r.verdict());
        assertEquals(2, r.unknown());
    }

    @Test
    void aNewerChangesetWithoutTheExpandLabelIsAContractStepAndRefused() {
        for (String labels : new String[] {null, "", "contract", "expanded"}) {
            Result r = AppSchemaCompatibility.compare(RELEASE, database(
                    row("110-01", "db/changelog/110-new-table.xml", "expand"),
                    row("111-01", "db/changelog/111-drop-column.xml", labels)));
            assertEquals(Verdict.NEWER, r.verdict(), "labels " + labels);
            assertEquals(1, r.unknownNotExpand());
            assertEquals(List.of("111-01"), r.examples());
        }
    }

    @Test
    void olderWinsOverNewer() {
        Result r = AppSchemaCompatibility.compare(RELEASE, List.of(
                row("001-01", "db/changelog/001-initial-schema.xml", null),
                row("111-01", "db/changelog/111-drop-column.xml", null)));
        assertEquals(Verdict.OLDER, r.verdict());
    }

    @Test
    void retiredFilesAreLeftOut() {
        Result r = AppSchemaCompatibility.compare(RELEASE, database(
                row("037-01", "db/changelog/037-r1b-shared-issuer-active-bindings.xml", null),
                row("095-01", "classpath:db/changelog/095-drop-document-intelligence.xml", null)));
        assertEquals(Verdict.MATCH, r.verdict());
    }

    @Test
    void aChangesetIsKnownByIdAuthorAndFileNameWhateverItsFolder() {
        assertEquals(Verdict.MATCH, AppSchemaCompatibility.compare(RELEASE, List.of(
                row("001-01", "classpath:/db/changelog/001-initial-schema.xml", null),
                row("002-01", "002-findings-table.xml", null))).verdict());
        // Another author is another changeset.
        assertEquals(Verdict.OLDER, AppSchemaCompatibility.compare(RELEASE, List.of(
                row("001-01", "db/changelog/001-initial-schema.xml", null),
                new ChangeSetKey("002-01", "someone-else", "db/changelog/002-findings-table.xml", null))).verdict());
    }

    /** Task 0284: this release's changesets that remove what only the release before used. */
    private static final List<ChangeSetKey> RELEASE_WITH_CONTRACT = List.of(
            jar("001-01", "db/changelog/001-initial-schema.xml"),
            jar("002-01", "db/changelog/002-findings-table.xml"),
            row("003-01", "db/changelog/003-drop-old-column.xml", "contract"));

    @Test
    void onlyContractChangesetsMissingIsContractPending() {
        var result = AppSchemaCompatibility.compare(RELEASE_WITH_CONTRACT, database());
        assertEquals(Verdict.OLDER_CONTRACT_PENDING, result.verdict());
        assertEquals(1, result.missing());
        assertEquals(List.of("003-01"), result.examples());
    }

    @Test
    void aMissingChangesetWithoutTheContractLabelIsStillAnOlderSchema() {
        List<ChangeSetKey> release = new ArrayList<>(RELEASE_WITH_CONTRACT);
        release.add(jar("004-01", "db/changelog/004-new-table.xml"));
        var result = AppSchemaCompatibility.compare(release, database());
        assertEquals(Verdict.OLDER, result.verdict());
        assertEquals(2, result.missing());
        assertEquals(List.of("004-01"), result.examples(), "the changeset that refuses is named");
    }

    @Test
    void contractPendingWithANewerContractStepInTheDatabaseIsRefusedAsNewer() {
        assertEquals(Verdict.NEWER, AppSchemaCompatibility.compare(RELEASE_WITH_CONTRACT,
                database(row("900-01", "db/changelog/900-newer.xml", null))).verdict());
        assertEquals(Verdict.OLDER_CONTRACT_PENDING, AppSchemaCompatibility.compare(RELEASE_WITH_CONTRACT,
                database(row("900-01", "db/changelog/900-newer.xml", "expand"))).verdict());
    }

    @Test
    void theContractLabelIsReadLikeTheExpandLabel() {
        assertTrue(row("1", "a.xml", "Contract").contract());
        assertTrue(row("1", "a.xml", "other, contract").contract());
        assertFalse(row("1", "a.xml", "expand").contract());
        assertFalse(row("1", "a.xml", null).contract());
    }
}
