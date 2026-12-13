package com.securedoc.platform.api.debug;

import com.securedoc.platform.application.debug.DebugTrace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0350: one page's worker trace as fixed lines, a section per worker, AI answers verbatim. */
class WorkerTraceTextTest {

    private static Map<String, Object> step(String name, Object... keysAndValues) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("step", name);
        s.put("data", DebugTrace.data(keysAndValues));
        return s;
    }

    private static Map<String, Object> word(String text, int start, double left) {
        return DebugTrace.data("text", text, "at", List.of(start, start + text.length()), "confidence", 0.9,
                "box", List.of(left, 0.25, 0.1, 0.02));
    }

    /** A page shaped as a real one: two readings, a route, rules, the text AI, vision, a finding, the clerk. */
    private static List<Map<String, Object>> page() {
        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step("reading.service", "engine", "doctr+tesseract-sparse", "engineVersion", "doctr 1.2.0"));
        List<Map<String, Object>> words = List.of(word("SSN", 0, 0.1), word("533-85-8351", 4, 0.2));
        steps.add(step("reading.ocr", "source", "OCR", "sourceConfidence", 0.99, "size", List.of(612, 792),
                "words", words));
        steps.add(step("reading.ocr", "source", "OCR", "sourceConfidence", 0.99, "size", List.of(612, 792),
                "words", words));
        steps.add(step("route", "path", "VISION", "reasons", List.of("PICTURE"), "ocrConfidence", 0.99));
        steps.add(step("rules.found", "values", List.of(DebugTrace.data("kind", "SSN", "value", "533-85-8351",
                "at", List.of(4, 15), "confidence", 0.85, "detector", "local-rule-based"))));
        steps.add(step("ai.proposals", "proposals", List.of(DebugTrace.data("kind", "SSN", "value", "533 85 8351",
                "confidence", 0.9, "detector", "ai:model"))));
        steps.add(step("rules.decision", "kind", "SSN", "value", "533-85-8351", "at", List.of(4, 15),
                "detector", "own-label-rule", "outcome", "Outcome[decision=COVER, reason=null, labelWords=SSN]",
                "decision", "COVER"));
        steps.add(step("vision.request", "model", "vision-model", "status", 200, "rawAnswer",
                "{\"items\":[\n  {\"kind\":\"SSN\"}\n]}"));
        steps.add(step("vision.decided", "items", List.of(DebugTrace.data("kind", "SSN", "text", "533-85-8351",
                "box", List.of(0.2, 0.25, 0.1, 0.02), "labelWords", "SSN"))));
        steps.add(step("vision.dropped", "kind", "DATE_OF_BIRTH", "dropReason", "SHAPE_NOT_VALID"));
        steps.add(step("finding", "kind", "SSN", "value", "533-85-8351", "decision", "COVER",
                "detector", "ai:model+own-label-rule", "box", List.of(0.2, 0.25, 0.1, 0.02)));
        steps.add(step("clerk.question", "profile", "clerk-profile-1", "suspects", List.of(DebugTrace.data(
                "id", 1, "source", "RUN", "text", "you \"sign\" this", "box", List.of(0.3, 0.6, 0.1, 0.01))),
                "asked", List.of(1)));
        steps.add(step("clerk.reply", "answered", true, "answers", List.of(DebugTrace.data("id", 1,
                "kind", "not_sensitive", "reason", "you sign this"))));
        steps.add(step("finalCheck.result", "moment", "BEFORE_REVIEW", "held", 0));
        return steps;
    }

    private static List<Map<String, Object>> document() {
        return List.of(step("ai.request", "model", "text-model", "promptVersion", "1.5.0", "pages", List.of(1, 2),
                "status", 200, "rawAnswer", "{\"found\":[]}"), step("ai.request", "model", "text-model",
                "promptVersion", "1.5.0", "pages", List.of(3), "rawAnswer", "OTHER PAGE"));
    }

    private static String render() {
        return WorkerTraceText.render(new WorkerTraceText.Run("20261213-144533", "dda40fec"),
                "ts1w-43-timeshare-whitlock", "730161792329-04-ts-purchase.pdf", 1, page(), document());
    }

    @Test
    void theHeaderNamesTheRunTheDocumentAndEveryVersion() {
        List<String> lines = render().lines().toList();
        assertEquals("RUN id=20261213-144533 build=dda40fec", lines.get(1));
        assertEquals("DOC case=\"ts1w-43-timeshare-whitlock\" file=\"730161792329-04-ts-purchase.pdf\" page=1 "
                + "size=612x792pt", lines.get(2));
        String text = render();
        assertTrue(text.contains("VERSION worker=reader-python engine=\"doctr+tesseract-sparse\" version=\"doctr 1.2.0\""));
        assertTrue(text.contains("VERSION worker=picture-ai model=\"vision-model\""));
        assertTrue(text.contains("VERSION worker=clerk profile=\"clerk-profile-1\""));
        assertTrue(text.contains("VERSION worker=text-ai model=\"text-model\" prompt=\"1.5.0\""));
    }

    @Test
    void aSectionPerWorkerInLineOrder() {
        List<String> sections = render().lines().filter(l -> l.startsWith("== ")).toList();
        assertEquals(List.of("== readers", "== router", "== pattern-rules", "== text-ai", "== labeller",
                "== picture-ai", "== merge", "== clerk", "== manager", "== final"), sections);
    }

    @Test
    void theSameValueIsOneItemFromItsProposalsToItsFinalLine() {
        String text = render();
        assertTrue(text.contains("PROPOSE item=1 worker=pattern-rules kind=SSN text=\"533-85-8351\" "
                + "box=0.2000,0.2500,0.1000,0.0200"), text);
        assertTrue(text.contains("PROPOSE item=1 worker=text-ai kind=SSN text=\"533 85 8351\""), "spaces or dashes, one item");
        assertTrue(text.contains("PROPOSE item=1 worker=picture-ai kind=SSN"));
        assertTrue(text.contains("DECIDE item=1 worker=labeller kind=SSN"));
        assertTrue(text.contains("DECIDE item=1 worker=merge kind=SSN text=\"533-85-8351\" box=0.2000,0.2500,0.1000,0.0200 "
                + "outcome=cover"));
        assertTrue(text.contains("FINAL item=1 key=\"SSN:533858351\" outcome=cover"));
    }

    @Test
    void theAnswersAreVerbatimAndOnlyThePagesOwn() {
        String text = render();
        assertTrue(text.contains("BEGIN-ANSWER worker=picture-ai model=\"vision-model\" status=200\n{\"items\":[\n"
                + "  {\"kind\":\"SSN\"}\n]}\nEND-ANSWER worker=picture-ai\n"), text);
        assertTrue(text.contains("BEGIN-ANSWER worker=text-ai model=\"text-model\" status=200\n{\"found\":[]}\n"
                + "END-ANSWER worker=text-ai"));
        assertFalse(text.contains("OTHER PAGE"), "a document request for other pages only is not this page's");
    }

    @Test
    void readingsWordsDropsTheClerkAndTheManagerAreLines() {
        String text = render();
        assertTrue(text.contains("READ worker=reader-python step=reading.ocr source=OCR confidence=0.99 words=2"));
        assertTrue(text.contains("WORD worker=reader-python text=\"533-85-8351\" conf=0.9 box=0.2000,0.2500,0.1000,0.0200"));
        assertTrue(text.contains("SAME-WORDS-AS-ABOVE worker=reader-python"), "the same words are written once");
        assertTrue(text.contains("ROUTE path=VISION reasons=PICTURE ocrConfidence=0.99"));
        assertTrue(text.contains("DROP worker=picture-ai kind=DATE_OF_BIRTH reason=SHAPE_NOT_VALID"));
        assertTrue(text.contains("SUSPECT worker=clerk id=1 source=RUN text=\"you \\\"sign\\\" this\""), "quotes escaped");
        assertTrue(text.contains("ASK worker=clerk suspect=1"));
        assertTrue(text.contains("ANSWER worker=clerk suspect=1 kind=\"not_sensitive\" reason=\"you sign this\""));
        assertTrue(text.contains("CHECK worker=manager-rules moment=BEFORE_REVIEW held=0"));
    }

    @Test
    void theWriterPutsTheFileBesideTheCaseAndKeepsThePagePicture(@TempDir Path root) throws Exception {
        DebugTraceWriter writer = new DebugTraceWriter(root, new WorkerTraceText.Run("r1", "b1"));
        DebugTrace.Target target = new DebugTrace.Target("ts1w-43-timeshare-whitlock", "730161792329-04-ts-purchase.pdf");
        writer.write(target, List.of(
                        new DebugTrace.Entry(1, "route", DebugTrace.data("path", "TEXT"), java.time.Instant.now()),
                        new DebugTrace.Entry(0, "ai.request", DebugTrace.data("model", "m", "pages", List.of(1),
                                "rawAnswer", "ANSWER"), java.time.Instant.now())),
                List.of(new DebugTrace.Image(1, "routed", png(2000, 2600))), List.of());
        Path text = root.resolve("ts1w-43-timeshare-whitlock").resolve("730161792329-04-ts-purchase-p1.txt");
        assertTrue(Files.exists(text));
        String written = Files.readString(text, StandardCharsets.UTF_8);
        assertTrue(written.startsWith("# LexaVault worker trace"));
        assertTrue(written.contains("RUN id=r1 build=b1"));
        assertTrue(written.contains("ROUTE path=TEXT"));
        assertTrue(written.contains("BEGIN-ANSWER worker=text-ai model=\"m\"\nANSWER\nEND-ANSWER"));
        // Task 0350 (design chat 13:42): the page picture is a JPEG at most 1,400 px wide (it was a .png copy).
        java.awt.image.BufferedImage picture = javax.imageio.ImageIO.read(root.resolve("ts1w-43-timeshare-whitlock")
                .resolve("730161792329-04-ts-purchase-p1.jpg").toFile());
        assertEquals(1400, picture.getWidth());
        assertEquals(1820, picture.getHeight());
        assertTrue(Files.exists(root.resolve("ts1w-43-timeshare-whitlock").resolve("730161792329-04-ts-purchase.pdf")
                .resolve("page-1").resolve("routed.png")), "the full bundle stays for every case by default");
    }

    @Test
    void theLeanTraceKeepsOnlyTraceJsonTheTextAndASmallPictureAndTheNamedCaseKeepsItsBundle(@TempDir Path root)
            throws Exception {
        DebugTraceWriter writer = new DebugTraceWriter(root, new WorkerTraceText.Run("r1", "b1"), "ts1w-16-full");
        for (String caseRef : List.of("ts1w-15-lean", "ts1w-16-full")) {
            DebugTrace.Target target = new DebugTrace.Target(caseRef, "a.pdf");
            writer.write(target, List.of(new DebugTrace.Entry(1, "route", DebugTrace.data("path", "VISION"),
                            java.time.Instant.now())),
                    List.of(new DebugTrace.Image(1, "finalCheck", png(300, 300)), new DebugTrace.Image(1, "routed", png(900, 1200))),
                    List.of(new DebugTrace.Box(1, "found", "SSN", 0.1, 0.1, 0.1, 0.02)));
            // a later job's other picture does not replace the routed page
            writer.write(target, List.of(new DebugTrace.Entry(1, "final", DebugTrace.data("held", 0), java.time.Instant.now())),
                    List.of(new DebugTrace.Image(1, "visionSent", png(500, 500))), List.of());
        }
        Path lean = root.resolve("ts1w-15-lean");
        try (var files = Files.list(lean.resolve("a.pdf").resolve("page-1"))) {
            assertEquals(List.of("trace.json"), files.map(f -> f.getFileName().toString()).toList(), "no bundle pictures");
        }
        assertTrue(Files.readString(lean.resolve("a-p1.txt"), StandardCharsets.UTF_8).contains("ROUTE path=VISION"));
        assertEquals(900, javax.imageio.ImageIO.read(lean.resolve("a-p1.jpg").toFile()).getWidth(), "the routed page");
        assertFalse(Files.exists(lean.resolve("a-p1.png")));
        Path full = root.resolve("ts1w-16-full");
        Path bundle = full.resolve("a.pdf").resolve("page-1");
        for (String f : List.of("trace.json", "trace.md", "routed.png", "finalCheck.png", "visionSent.png", "boxes.png")) {
            assertTrue(Files.exists(bundle.resolve(f)), f);
        }
        assertEquals(900, javax.imageio.ImageIO.read(full.resolve("a-p1.jpg").toFile()).getWidth());
    }

    @Test
    void aPageWithoutTheRoutedPictureShowsItsFirstPictureAndAnUnreadablePictureIsLeftOut(@TempDir Path root)
            throws Exception {
        DebugTraceWriter writer = new DebugTraceWriter(root, new WorkerTraceText.Run("r1", "b1"), "none");
        DebugTrace.Target target = new DebugTrace.Target("c1", "b.pdf");
        writer.write(target, List.of(new DebugTrace.Entry(1, "route", DebugTrace.data("path", "TEXT"), java.time.Instant.now()),
                        new DebugTrace.Entry(2, "route", DebugTrace.data("path", "TEXT"), java.time.Instant.now())),
                List.of(new DebugTrace.Image(1, "straightened", png(400, 500)), new DebugTrace.Image(2, "routed", new byte[] {1, 2, 3})),
                List.of());
        assertEquals(400, javax.imageio.ImageIO.read(root.resolve("c1").resolve("b-p1.jpg").toFile()).getWidth());
        assertFalse(Files.exists(root.resolve("c1").resolve("b-p2.jpg")));
        assertTrue(Files.exists(root.resolve("c1").resolve("b-p2.txt")), "the text is written either way");
    }

    @Test
    void eachAnsweredPictureItemKeepsOneNumberToItsDecisionOrDropAndALostOneIsNamed() {
        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step("vision.request", "model", "vision-model", "status", 200, "rawAnswer", "{}"));
        // the model says GOVERNMENT_ID; it is decided as a licence number, with other words in its box
        steps.add(step("vision.item", "index", 0, "kind", "GOVERNMENT_ID", "text", "A1234567",
                "labelWords", "No.", "checkLine", false, "box", List.of(0.35, 0.18, 0.1, 0.015)));
        steps.add(step("vision.proposal", "kind", "DRIVERS_LICENSE_NUMBER", "box", List.of(0.346, 0.179, 0.108, 0.023),
                "checkLine", false, "wordsInBox", "No. A1234567", "decision", "PERSON", "reason", "LABEL_NOT_RECOGNISED"));
        // a date of birth dropped (ts1w-01, 13 Dec): its DROP line carries its number
        steps.add(step("vision.item", "index", 1, "kind", "DATE_OF_BIRTH", "text", "19 10 1949",
                "labelWords", "Date of birth", "checkLine", false, "box", List.of(0.35, 0.306, 0.1, 0.015)));
        steps.add(step("vision.dropped", "kind", "DATE_OF_BIRTH", "dropReason", "OTHER_LABEL"));
        steps.add(step("vision.proposal", "kind", "DATE_OF_BIRTH", "box", List.of(0.346, 0.302, 0.108, 0.023),
                "checkLine", false, "wordsInBox", "19 10 1949", "decision", "DROP"));
        // an item that ends with no decision and no drop
        steps.add(step("vision.item", "index", 2, "kind", "SSN", "text", "533-85-8351", "checkLine", false,
                "box", List.of(0.2, 0.5, 0.1, 0.015)));
        steps.add(step("vision.decided", "items", List.of(DebugTrace.data("kind", "SSN", "text", "533-85-8351"))));
        steps.add(step("finding", "kind", "DRIVERS_LICENSE_NUMBER", "value", "A1234567", "decision", "PERSON",
                "detector", "vision:prompt", "box", List.of(0.346, 0.179, 0.108, 0.023)));
        String text = WorkerTraceText.render(new WorkerTraceText.Run("r", "b"), "c", "f.pdf", 1, steps, List.of());
        assertTrue(text.contains("PROPOSE item=1 worker=picture-ai kind=GOVERNMENT_ID"), text);
        assertTrue(text.contains("DECIDE item=1 worker=picture-ai kind=DRIVERS_LICENSE_NUMBER"), text);
        assertTrue(text.contains("DECIDE item=1 worker=merge kind=DRIVERS_LICENSE_NUMBER"), "the merge's finding too: " + text);
        assertTrue(text.contains("PROPOSE item=2 worker=picture-ai kind=DATE_OF_BIRTH"), text);
        assertTrue(text.contains("DROP item=2 worker=picture-ai kind=DATE_OF_BIRTH reason=OTHER_LABEL"), text);
        assertTrue(text.contains("FINAL item=2 key=\"DATE_OF_BIRTH:19101949\" outcome=drop"), text);
        assertTrue(text.contains("LOST item=3 worker=picture-ai"), text);
        assertFalse(text.contains("LOST item=1") || text.contains("LOST item=2"), text);
        assertEquals(1, text.split("PROPOSE item=3 ", -1).length - 1, "the kept list prints no second PROPOSE");
    }

    private static byte[] png(int width, int height) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(width, height,
                java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
}
