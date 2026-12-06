package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.intake.watched.FolderDisposition;
import com.securedoc.platform.application.intake.watched.IntakeDisposition;
import com.securedoc.platform.application.intake.watched.WatchedFolderScanLease;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class LocalWatchedFolderSourceAdapterTest {

    @TempDir
    Path tempDir;

    private final WatchedFolderScanLease lease = new WatchedFolderScanLease("watched-folder-intake", "APP-01/test", 1L);
    private final Instant dbNow = Instant.parse("2026-09-09T16:00:00Z");

    @Test
    void acceptedFolderMovesToArchiveWhenConfigured() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        Path source = candidate("accepted-case");

        adapter.applyDisposition("accepted-case", IntakeDisposition.ACCEPTED, lease);

        assertFalse(Files.exists(source));
        assertTrue(Files.isDirectory(tempDir.resolve("_archive/accepted-case")));
    }

    @Test
    void rejectedFolderMovesToProblemWhenConfigured() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        Path source = candidate("rejected-case");

        adapter.applyDisposition("rejected-case", IntakeDisposition.REJECTED, lease);

        assertFalse(Files.exists(source));
        assertTrue(Files.isDirectory(tempDir.resolve("_problem/rejected-case")));
    }

    @Test
    void duplicateFolderUsesAcceptedDispositionSoSchedulerDoesNotRediscoverItForever() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        Path source = candidate("duplicate-case");

        adapter.applyDisposition("duplicate-case", IntakeDisposition.DUPLICATE, lease);

        assertFalse(Files.exists(source));
        assertTrue(Files.isDirectory(tempDir.resolve("_archive/duplicate-case")));
        assertFalse(Files.exists(tempDir.resolve("_problem/duplicate-case")));
    }

    @Test
    void leaveBehaviorStillLeavesDuplicateInIncomingRootWhenExplicitlyConfigured() throws Exception {
        var adapter = adapter("LEAVE", "LEAVE");
        candidate("duplicate-leave");
        var claimed = adapter.claim("duplicate-leave", lease, dbNow);
        assertTrue(claimed.isPresent());
        assertTrue(Files.isDirectory(tempDir.resolve("_processing/duplicate-leave")));

        adapter.applyDisposition("duplicate-leave", IntakeDisposition.DUPLICATE, lease);

        assertTrue(Files.isDirectory(tempDir.resolve("duplicate-leave")));
        assertFalse(Files.exists(tempDir.resolve("_processing/duplicate-leave")));
        assertFalse(Files.exists(tempDir.resolve("duplicate-leave/" + LocalWatchedFolderSourceAdapter.CLAIM_FILE)));
    }

    @Test
    void atomicClaimMovesCandidateIntoProcessingAndReservedDirectoryIsNotDiscovered() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        readyCandidate("claim-me");

        var claimed = adapter.claim("claim-me", lease, dbNow);

        assertTrue(claimed.isPresent());
        assertFalse(Files.exists(tempDir.resolve("claim-me")));
        assertTrue(Files.isDirectory(tempDir.resolve("_processing/claim-me")));
        assertTrue(Files.isRegularFile(tempDir.resolve("_processing/claim-me/" + LocalWatchedFolderSourceAdapter.CLAIM_FILE)));
        assertTrue(adapter.discover().isEmpty());
    }

    @Test
    void secondClaimLosesRaceAfterFirstClaimMovedSource() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        readyCandidate("race-case");

        assertTrue(adapter.claim("race-case", lease, dbNow).isPresent());
        assertTrue(adapter.claim("race-case", new WatchedFolderScanLease("watched-folder-intake", "APP-02/test", 2L), dbNow.plusSeconds(1)).isEmpty());
    }

    @Test
    void staleFencedOwnerCannotMoveCandidateAfterNewerClaimGenerationOwnsIt() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        readyCandidate("fenced-case");
        WatchedFolderScanLease newer = new WatchedFolderScanLease("watched-folder-intake", "APP-02/test", 2L);
        assertTrue(adapter.claim("fenced-case", newer, dbNow).isPresent());

        adapter.applyDisposition("fenced-case", IntakeDisposition.ACCEPTED, lease);

        assertTrue(Files.isDirectory(tempDir.resolve("_processing/fenced-case")));
        assertFalse(Files.exists(tempDir.resolve("_archive/fenced-case")));
    }

    @Test
    void olderStaleClaimCanBeRecoveredOnlyByNewerFencingGeneration() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        readyCandidate("recover-case");
        assertTrue(adapter.claim("recover-case", lease, dbNow).isPresent());

        int sameGeneration = adapter.recoverStaleClaims(lease, Duration.ofSeconds(1), dbNow.plusSeconds(2));
        int newerGeneration = adapter.recoverStaleClaims(
                new WatchedFolderScanLease("watched-folder-intake", "APP-02/test", 2L),
                Duration.ofSeconds(1), dbNow.plusSeconds(2));

        assertEquals(0, sameGeneration);
        assertEquals(1, newerGeneration);
        assertTrue(Files.isDirectory(tempDir.resolve("recover-case")));
        assertFalse(Files.exists(tempDir.resolve("_processing/recover-case")));
    }


    @Test
    void futureDatedOlderGenerationClaimDoesNotRemainStranded() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        readyCandidate("future-skew");
        assertTrue(adapter.claim("future-skew", lease, dbNow.plusSeconds(3600)).isPresent());

        int recovered = adapter.recoverStaleClaims(
                new WatchedFolderScanLease("watched-folder-intake", "APP-02/test", 2L),
                Duration.ofSeconds(10), dbNow);

        assertEquals(1, recovered);
        assertTrue(Files.isDirectory(tempDir.resolve("future-skew")));
        assertFalse(Files.exists(tempDir.resolve("_processing/future-skew")));
    }

    @Test
    void discoverFailsClosedWhenConfiguredSharedRootIsMissingAndDoesNotRecreateIt() throws Exception {
        Path configured = tempDir.resolve("shared-mount");
        Files.createDirectory(configured);
        WatchedFolderProperties properties = properties(configured, "MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        var adapter = new LocalWatchedFolderSourceAdapter(properties);
        Files.delete(configured);

        IllegalStateException failure = assertThrows(IllegalStateException.class, adapter::discover);

        assertTrue(failure.getMessage().contains("shared root"));
        assertFalse(Files.exists(configured));
    }

    @Test
    void claimFailsClosedWhenSharedRootDisappearsAndDoesNotRecreateIt() throws Exception {
        Path configured = tempDir.resolve("shared-mount-claim");
        Files.createDirectory(configured);
        WatchedFolderProperties properties = properties(configured, "MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        var adapter = new LocalWatchedFolderSourceAdapter(properties);
        Files.delete(configured);

        assertThrows(IllegalStateException.class, () -> adapter.claim("candidate", lease, dbNow));

        assertFalse(Files.exists(configured));
    }

    /* Task 0023 C2/#61: a bad trigger is MALFORMED_TRIGGER, a real read fault is SOURCE_IO_ERROR. */

    @Test
    void aTriggerThatIsNotJsonIsMalformed() throws Exception {
        var adapter = adapter("LEAVE", "LEAVE");
        Path source = candidate("Jane Doe drop");
        Files.writeString(source.resolve("manifest.json"), "{not json");

        var discovered = adapter.discover();

        assertEquals(1, discovered.size());
        assertFalse(discovered.get(0).manifestValid());
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.MALFORMED_TRIGGER,
                discovered.get(0).rejectionCode());
    }

    @Test
    void aListedFileOutsideTheDropIsMalformed() throws Exception {
        var adapter = adapter("LEAVE", "LEAVE");
        Path source = candidate("escape-drop");
        Files.writeString(source.resolve("manifest.json"), """
                {"files":["../other/document.pdf"]}
                """);
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.MALFORMED_TRIGGER,
                adapter.discover().get(0).rejectionCode());
    }

    @Test
    void aReadFaultIsAnIoErrorNotAMalformedTrigger() {
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.SOURCE_IO_ERROR,
                LocalWatchedFolderSourceAdapter.readFailureCode(new java.nio.file.AccessDeniedException("C:\\drops\\x")));
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.SOURCE_IO_ERROR,
                LocalWatchedFolderSourceAdapter.readFailureCode(new java.io.UncheckedIOException(new java.io.IOException())));
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.MALFORMED_TRIGGER,
                LocalWatchedFolderSourceAdapter.readFailureCode(new tools.jackson.core.exc.StreamReadException(null, "x")));
    }

    @TempDir
    Path elsewhere;

    private static final com.securedoc.platform.application.intake.model.IntakeRejectionCode UNSUPPORTED =
            com.securedoc.platform.application.intake.model.IntakeRejectionCode.UNSUPPORTED_FILE;

    @Test
    void hardeningAListedFileWithAnAbsolutePathIsMalformed() throws Exception {
        var adapter = adapter("LEAVE", "LEAVE");
        Path outsideFile = Files.writeString(elsewhere.resolve("document.pdf"), "synthetic");
        Path source = candidate("absolute-drop");
        Files.writeString(source.resolve("manifest.json"), "{\"files\":[\"" + outsideFile.toString().replace("\\", "\\\\") + "\"]}");
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.MALFORMED_TRIGGER,
                adapter.discover().get(0).rejectionCode());
    }

    @Test
    void hardeningAFileInADropThatIsALinkIsNeverFollowed() throws Exception {
        var adapter = adapter("LEAVE", "LEAVE");
        Path target = Files.writeString(elsewhere.resolve("other.pdf"), "someone else's");
        Path listed = Files.createDirectories(tempDir.resolve("listed-link"));
        org.junit.jupiter.api.Assumptions.assumeTrue(link(listed.resolve("document.pdf"), target), "links can't be made here");
        Files.writeString(listed.resolve("manifest.json"), "{\"files\":[\"document.pdf\"]}");
        Path unlisted = Files.createDirectories(tempDir.resolve("unlisted-link"));
        link(unlisted.resolve("document.pdf"), target);
        Files.writeString(unlisted.resolve("manifest.json"), "{}");
        Path manifest = Files.createDirectories(tempDir.resolve("manifest-link"));
        Files.writeString(manifest.resolve("document.pdf"), "synthetic");
        link(manifest.resolve("manifest.json"), Files.writeString(elsewhere.resolve("m.json"), "{}"));
        for (var drop : adapter.discover()) {
            assertEquals(UNSUPPORTED, drop.rejectionCode(), drop.sourceReference());
            assertTrue(drop.documents().isEmpty(), drop.sourceReference());
        }
        assertEquals(3, adapter.discover().size());
    }

    @Test
    void hardeningADropOrSubFolderThatIsALinkIsNeverFollowed() throws Exception {
        var adapter = adapter("LEAVE", "LEAVE");
        Path other = Files.createDirectories(elsewhere.resolve("other-drop"));
        Files.writeString(other.resolve("document.pdf"), "someone else's");
        Files.writeString(other.resolve("manifest.json"), "{\"files\":[\"document.pdf\"]}");
        org.junit.jupiter.api.Assumptions.assumeTrue(link(tempDir.resolve("linked-drop"), other), "links can't be made here");
        Path nested = Files.createDirectories(tempDir.resolve("nested-link"));
        link(nested.resolve("sub"), other);
        Files.writeString(nested.resolve("manifest.json"), "{\"files\":[\"sub/document.pdf\"]}");
        var drops = adapter.discover();
        assertEquals(2, drops.size());
        for (var drop : drops) {
            assertEquals(UNSUPPORTED, drop.rejectionCode(), drop.sourceReference());
            assertTrue(drop.documents().isEmpty(), drop.sourceReference());
        }
    }

    @Test
    void hardeningACopiedDropNeverCopiesWhatALinkPointsAt() throws Exception {
        var adapter = adapter("LEAVE", "COPY_TO_PROBLEM");
        Path target = Files.writeString(elsewhere.resolve("other.pdf"), "someone else" + "'s only");
        Path source = readyCandidate("copied-link");
        org.junit.jupiter.api.Assumptions.assumeTrue(link(source.resolve("linked.pdf"), target), "links can't be made here");
        adapter.applyDisposition("copied-link", IntakeDisposition.REJECTED, lease);
        try (var all = Files.walk(tempDir.resolve("_problem"))) {
            for (Path p : all.filter(Files::isRegularFile).toList()) {
                assertFalse(Files.readString(p).contains("only"), "copied what a link points at: " + p.getFileName());
            }
        }
        assertTrue(Files.exists(tempDir.resolve("_problem")), "the drop was copied");
    }

    private static boolean link(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
            return true;
        } catch (Exception notAllowed) {
            return false;
        }
    }

    /**
     * Task 0104: a manifest's file entry may be an object naming the sender's id for the file and the document it
     * replaces; plain names still work; an object without a name is a malformed trigger.
     */
    @Test
    void aManifestFileEntryMayNameTheSendersIdAndWhatItReplaces() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        Path source = candidate("versioned");
        Files.writeString(source.resolve("second.pdf"), "synthetic two");
        Files.writeString(source.resolve("manifest.json"), """
                {"businessIdentifiers":{"Contract Number":"000900000001"},
                 "files":[{"name":"document.pdf","documentId":"LOS-DOC-1","replaces":"contract-old.pdf"}, "second.pdf"]}
                """);

        var claimed = adapter.claim("versioned", lease, dbNow).orElseThrow();

        assertTrue(claimed.manifestValid());
        var first = claimed.documents().stream().filter(d -> d.fileName().equals("document.pdf")).findFirst().orElseThrow();
        assertEquals("LOS-DOC-1", first.sourceDocumentId());
        assertEquals("contract-old.pdf", first.replaces());
        var second = claimed.documents().stream().filter(d -> d.fileName().equals("second.pdf")).findFirst().orElseThrow();
        assertNull(second.sourceDocumentId());
        assertNull(second.replaces());

        Path nameless = candidate("nameless");
        Files.writeString(nameless.resolve("manifest.json"), """
                {"businessIdentifiers":{"Contract Number":"000900000001"},"files":[{"documentId":"LOS-DOC-2"}]}
                """);
        var refused = adapter.claim("nameless", lease, dbNow).orElseThrow();
        assertFalse(refused.manifestValid());
        assertEquals(com.securedoc.platform.application.intake.model.IntakeRejectionCode.MALFORMED_TRIGGER, refused.rejectionCode());
    }

    /** Task 0227: the adapter says where each folder went; only a move takes it out of the incoming root. */
    @Test
    void task0227TheDispositionSaysWhereTheFolderWent() throws Exception {
        candidate("moved-case");
        assertEquals(FolderDisposition.MOVED, adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM")
                .applyDispositionReporting("moved-case", IntakeDisposition.ACCEPTED, lease));
        assertFalse(Files.exists(tempDir.resolve("moved-case")));

        var leave = adapter("LEAVE", "LEAVE");
        candidate("left-case");
        assertTrue(leave.claim("left-case", lease, dbNow).isPresent());
        assertEquals(FolderDisposition.LEFT, leave.applyDispositionReporting("left-case", IntakeDisposition.ACCEPTED, lease));
        assertTrue(Files.isDirectory(tempDir.resolve("left-case")), "back in the incoming root");

        var copy = adapter("COPY_TO_ARCHIVE", "COPY_TO_PROBLEM");
        candidate("copied-case");
        assertTrue(copy.claim("copied-case", lease, dbNow).isPresent());
        assertEquals(FolderDisposition.COPIED, copy.applyDispositionReporting("copied-case", IntakeDisposition.ACCEPTED, lease));
        assertTrue(Files.isDirectory(tempDir.resolve("copied-case")), "back in the incoming root");
        assertTrue(Files.isDirectory(tempDir.resolve("_archive/copied-case")));

        assertEquals(FolderDisposition.NOT_APPLIED, adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM")
                .applyDispositionReporting("gone-case", IntakeDisposition.ACCEPTED, lease), "no folder");
    }

    /** Task 0227: a claim that is another owner's is not moved, and says so. */
    @Test
    void task0227AFencedClaimIsNotApplied() throws Exception {
        var adapter = adapter("MOVE_TO_ARCHIVE", "MOVE_TO_PROBLEM");
        readyCandidate("fenced-0227");
        WatchedFolderScanLease newer = new WatchedFolderScanLease("watched-folder-intake", "APP-02/test", 2L);
        assertTrue(adapter.claim("fenced-0227", newer, dbNow).isPresent());

        assertEquals(FolderDisposition.NOT_APPLIED,
                adapter.applyDispositionReporting("fenced-0227", IntakeDisposition.ACCEPTED, lease));
        assertTrue(Files.isDirectory(tempDir.resolve("_processing/fenced-0227")));
    }

    private LocalWatchedFolderSourceAdapter adapter(String acceptedBehavior, String rejectedBehavior) {
        return new LocalWatchedFolderSourceAdapter(properties(tempDir, acceptedBehavior, rejectedBehavior));
    }

    private WatchedFolderProperties properties(Path root, String acceptedBehavior, String rejectedBehavior) {
        WatchedFolderProperties properties = new WatchedFolderProperties();
        properties.setEnabled(true);
        properties.setRootPath(root.toString());
        properties.setAcceptedBehavior(acceptedBehavior);
        properties.setRejectedBehavior(rejectedBehavior);
        properties.setProcessingDirectory("_processing");
        properties.setArchiveDirectory("_archive");
        properties.setProblemDirectory("_problem");
        return properties;
    }

    private Path candidate(String name) throws Exception {
        Path source = Files.createDirectories(tempDir.resolve(name));
        Files.writeString(source.resolve("document.pdf"), "synthetic");
        return source;
    }

    private Path readyCandidate(String name) throws Exception {
        Path source = candidate(name);
        Files.writeString(source.resolve("manifest.json"), """
                {"businessIdentifiers":{"Contract Number":"000900000001"},"files":["document.pdf"]}
                """);
        return source;
    }
}
