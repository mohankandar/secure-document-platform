package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.intake.watched.WatchedFolderCandidate;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Layout;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Readiness;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.ReadinessMode;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Rows;
import com.securedoc.platform.infrastructure.intake.trigger.TriggerFileReader;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0304: when a drop is ready (a manifest and its completion marker, no lock left, a settle time), and the new
 * formats read from a real drop. Marker and lock files are never documents. Made-up files and values only.
 */
class TriggerReadinessFolderTest {

    @TempDir
    Path root;

    private LocalWatchedFolderSourceAdapter adapter(TriggerFileRule rule) {
        WatchedFolderProperties properties = new WatchedFolderProperties();
        properties.setRootPath(root.toString());
        properties.setProcessingDirectory("_processing");
        properties.setArchiveDirectory("_archive");
        properties.setProblemDirectory("_problem");
        return LocalWatchedFolderSourceAdapter.forRoot(properties, root, rule, 1, new TriggerFileReader());
    }

    private Path drop(String name, String... pdfs) throws Exception {
        Path folder = Files.createDirectories(root.resolve(name));
        for (String pdf : pdfs) Files.writeString(folder.resolve(pdf), "%PDF-1.7 made up");
        return folder;
    }

    /** Every entry in the drop and the drop itself last changed this long ago. */
    private static void age(Path folder, Duration ago) throws Exception {
        FileTime then = FileTime.from(Instant.now().minus(ago));
        try (Stream<Path> entries = Files.list(folder)) {
            for (Path p : entries.toList()) Files.setLastModifiedTime(p, then);
        }
        Files.setLastModifiedTime(folder, then);
    }

    private WatchedFolderCandidate only(LocalWatchedFolderSourceAdapter adapter) {
        List<WatchedFolderCandidate> found = adapter.discover();
        assertEquals(1, found.size());
        return found.get(0);
    }

    private static List<String> names(WatchedFolderCandidate c) {
        return c.documents().stream().map(d -> d.fileName()).toList();
    }

    private static TriggerFileRule xml(Readiness readiness) {
        return new TriggerFileRule(Format.XML, "batch.xml", Map.of("contract_number", "/Batch/Number"), null, null,
                null, null, null, Map.of(), null, Map.of(), null, null, null, readiness);
    }

    private static final String BATCH = "<Batch><Number>4471200981</Number></Batch>";

    @Test
    void aManifestWithoutItsMarkerWaitsAndIsTakenOnceTheMarkerArrives() throws Exception {
        TriggerFileRule rule = xml(new Readiness(ReadinessMode.MANIFEST_AND_MARKER, "*.done", 0));
        Path folder = drop("deal-1", "a.pdf");
        Files.writeString(folder.resolve("batch.xml"), BATCH);
        assertFalse(only(adapter(rule)).triggerPresent(), "the manifest alone: waiting=marker");
        Files.writeString(folder.resolve("batch.xml.done"), "");
        WatchedFolderCandidate c = only(adapter(rule));
        assertTrue(c.manifestValid(), String.valueOf(c.rejectionCode()));
        assertEquals("4471200981", c.businessIdentifiers().get("contract_number"));
        assertEquals(List.of("a.pdf"), names(c), "the marker is never a document");
    }

    @Test
    void aLockKeepsTheDropWaitingUntilItIsGoneAndTheDropHasSettled() throws Exception {
        TriggerFileRule rule = new TriggerFileRule(Format.MARKER, "batch.xml", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null, null, new Readiness(ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 60));
        Path folder = drop("deal-2", "a.pdf", "b.pdf");
        Files.writeString(folder.resolve("copy.lck"), "");
        age(folder, Duration.ofMinutes(10));
        assertFalse(only(adapter(rule)).triggerPresent(), "a lock: waiting=lock");
        Files.delete(folder.resolve("copy.lck"));
        assertFalse(only(adapter(rule)).triggerPresent(), "the lock just went: waiting=settling");
        age(folder, Duration.ofMinutes(2));
        WatchedFolderCandidate c = only(adapter(rule));
        assertTrue(c.manifestValid(), String.valueOf(c.rejectionCode()));
        assertEquals(List.of("a.pdf", "b.pdf"), names(c), "no trigger file needed for a marker rule under a lock");
    }

    @Test
    void aLockLeftLongerThanADayStillWaits() throws Exception {
        TriggerFileRule rule = new TriggerFileRule(Format.MARKER, "batch.xml", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null, null, new Readiness(ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 60));
        Path folder = drop("deal-3", "a.pdf");
        Files.writeString(folder.resolve("copy.lck"), "");
        age(folder, Duration.ofHours(30));
        assertFalse(only(adapter(rule)).triggerPresent(), "reported once (lock-too-long), never taken half-copied");
        assertFalse(only(adapter(rule)).triggerPresent());
    }

    @Test
    void aFileStillGrowingRestartsTheSettleTime() throws Exception {
        TriggerFileRule rule = xml(new Readiness(ReadinessMode.TRIGGER, null, 60));
        Path folder = drop("deal-4", "a.pdf");
        Files.writeString(folder.resolve("batch.xml"), BATCH);
        age(folder, Duration.ofMinutes(5));
        Files.writeString(folder.resolve("a.pdf"), "%PDF-1.7 made up, more bytes");
        assertFalse(only(adapter(rule)).triggerPresent(), "a.pdf changed a moment ago");
        age(folder, Duration.ofMinutes(5));
        assertTrue(only(adapter(rule)).manifestValid());
    }

    @Test
    void withoutASettleTimeATriggerFileIsTakenAtOnceAsIn0293() throws Exception {
        Path folder = drop("deal-5", "a.pdf");
        Files.writeString(folder.resolve("batch.xml"), BATCH);
        assertTrue(only(adapter(xml(null))).manifestValid());
    }

    @Test
    void aMarkerMatchingTheTriggerPatternIsNeverTheTrigger() throws Exception {
        TriggerFileRule rule = new TriggerFileRule(Format.XML, "batch*", Map.of("contract_number", "/Batch/Number"),
                null, null, null, null, null, Map.of(), null, Map.of(), null, null, null,
                new Readiness(ReadinessMode.MANIFEST_AND_MARKER, "batch.ok", 0));
        Path folder = drop("deal-6", "a.pdf");
        Files.writeString(folder.resolve("batch.xml"), BATCH);
        Files.writeString(folder.resolve("batch.ok"), "");
        WatchedFolderCandidate c = only(adapter(rule));
        assertTrue(c.manifestValid(), "one trigger, not two: " + c.rejectionCode());
    }

    /** Task 0304: Test's answer from names alone agrees with the folder reader on the same drop (no settle time). */
    @Test
    void testsNamesOnlyAnswerAgreesWithTheFolderReader() throws Exception {
        TriggerFileRule manifest = xml(new Readiness(ReadinessMode.MANIFEST_AND_MARKER, "*.done", 0));
        TriggerFileRule lock = new TriggerFileRule(Format.MARKER, "batch.xml", Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null, null, new Readiness(ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 0));
        TriggerFileRule trigger = xml(null);
        Object[][] cases = {
                {manifest, List.of("a.pdf", "batch.xml")},
                {manifest, List.of("a.pdf", "batch.xml", "batch.xml.done")},
                {manifest, List.of("a.pdf", "batch.xml.done")},
                {lock, List.of("a.pdf", "copy.lck")},
                {lock, List.of("a.pdf")},
                {trigger, List.of("a.pdf")},
                {trigger, List.of("a.pdf", "batch.xml")},
        };
        int n = 0;
        for (Object[] c : cases) {
            TriggerFileRule rule = (TriggerFileRule) c[0];
            @SuppressWarnings("unchecked") List<String> names = (List<String>) c[1];
            Path folder = Files.createDirectories(root.resolve("agree-" + n++));
            for (String name : names) {
                Files.writeString(folder.resolve(name), name.endsWith(".pdf") ? "%PDF-1.7 made up" : name.equals("batch.xml") ? BATCH : "");
            }
            WatchedFolderCandidate found = adapter(rule).discover().stream()
                    .filter(d -> d.sourceReference().equals(folder.getFileName().toString())).findFirst().orElseThrow();
            assertEquals(found.triggerPresent(), rule.checkDrop(names).takenNow(), names.toString());
            Files.walk(folder).sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    @Test
    void aCsvDropOneRowPerDocument() throws Exception {
        TriggerFileRule rule = new TriggerFileRule(Format.DELIMITED, "*.csv", Map.of("contract_number", "Contract No"),
                "File", null, "Doc Id", null, null, Map.of(), null, Map.of(), null, null,
                new Layout(",", true, Rows.PER_DOCUMENT, ";"), null);
        Path folder = drop("deal-7", "a.pdf", "b.pdf");
        Files.writeString(folder.resolve("deal.csv"), "Contract No,File,Doc Id\n4471200981,a.pdf,D-1\n4471200981,b.pdf,D-2\n");
        WatchedFolderCandidate c = only(adapter(rule));
        assertTrue(c.manifestValid(), String.valueOf(c.rejectionCode()));
        assertEquals("4471200981", c.businessIdentifiers().get("contract_number"));
        assertEquals(List.of("a.pdf", "b.pdf"), names(c));
        assertEquals("D-2", c.documents().get(1).sourceDocumentId());
    }

    @Test
    void aCsvWhoseRowsDisagreeIsRefused() throws Exception {
        TriggerFileRule rule = new TriggerFileRule(Format.DELIMITED, "*.csv", Map.of("contract_number", "Contract No"),
                "File", null, null, null, null, Map.of(), null, Map.of(), null, null,
                new Layout(",", true, Rows.PER_DOCUMENT, ";"), null);
        Path folder = drop("deal-8", "a.pdf", "b.pdf");
        Files.writeString(folder.resolve("deal.csv"), "Contract No,File\n1,a.pdf\n2,b.pdf\n");
        assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, only(adapter(rule)).rejectionCode());
    }

    @Test
    void aKeyValueDropListsItsFilesAndAnUnlistedPdfIsRefused() throws Exception {
        TriggerFileRule rule = new TriggerFileRule(Format.KEY_VALUE, "ready.txt", Map.of("contract_number", "contract"),
                "file", null, null, null, null, Map.of(), null, Map.of(), null, null);
        Path folder = drop("deal-9", "a.pdf", "b.pdf");
        Files.writeString(folder.resolve("ready.txt"), "contract=4471200981\nfile=a.pdf\n");
        assertEquals(IntakeRejectionCode.UNLISTED_FILE, only(adapter(rule)).rejectionCode());
        Files.writeString(folder.resolve("ready.txt"), "contract=4471200981\nfile=a.pdf\nfile=b.pdf\n");
        assertEquals(List.of("a.pdf", "b.pdf"), names(only(adapter(rule))));
    }

    @Test
    void noLogLineHoldsAValueOrAName() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(LocalWatchedFolderSourceAdapter.class);
        ListAppender<ILoggingEvent> lines = new ListAppender<>();
        lines.start();
        Level before = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(lines);
        try {
            TriggerFileRule csv = new TriggerFileRule(Format.DELIMITED, "*.csv", Map.of("contract_number", "Contract No"),
                    "File", null, null, null, null, Map.of(), null, Map.of(), null, null,
                    new Layout(",", true, Rows.PER_DOCUMENT, ";"), null);
            Path bad = drop("secret-dana-lee", "a.pdf");
            Files.writeString(bad.resolve("deal.csv"), "Contract No,File\n123-45-6789,a.pdf\n987-65-4321,a.pdf\n");
            assertEquals(IntakeRejectionCode.MALFORMED_TRIGGER, only(adapter(csv)).rejectionCode());
            Files.delete(bad.resolve("deal.csv"));
            Files.move(bad, root.resolve("_skip"));

            TriggerFileRule lock = new TriggerFileRule(Format.MARKER, "x.xml", Map.of(), null, null, null, null, null,
                    Map.of(), null, Map.of(), null, null, null, new Readiness(ReadinessMode.LOCK_WHILE_WRITING, "*.lck", 60));
            Path waiting = drop("member-123-45-6789", "a.pdf");
            Files.writeString(waiting.resolve("copy.lck"), "");
            age(waiting, Duration.ofHours(30));
            adapter(lock).discover();
        } finally {
            logger.detachAppender(lines);
            logger.setLevel(before);
        }
        List<String> text = lines.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertTrue(text.stream().anyMatch(l -> l.contains("at=contract_number")), text.toString());
        assertTrue(text.stream().anyMatch(l -> l.contains("waiting=lock-too-long")), text.toString());
        for (String line : text) {
            assertFalse(line.contains("6789") || line.contains("4321") || line.contains("dana") || line.contains("member-"),
                    line);
        }
    }
}
