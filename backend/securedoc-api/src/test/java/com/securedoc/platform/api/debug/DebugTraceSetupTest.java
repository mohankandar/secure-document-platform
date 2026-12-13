package com.securedoc.platform.api.debug;

import com.securedoc.platform.application.debug.DebugTrace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0181: the debug trace starts only in the local profile, and writes its bundle per page. Fake values. */
class DebugTraceSetupTest {

    @TempDir
    Path dir;

    @AfterEach
    void off() {
        DebugTrace.uninstall();
    }

    private static MockEnvironment profile(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return environment;
    }

    @Test
    void onInAnyProfileButLocalTheStartIsRefusedWithItsCode() {
        for (String[] profiles : new String[][]{{"prod"}, {}, {"dev-build", "postgres"}}) {
            DebugTraceSetup setup = new DebugTraceSetup(profile(profiles), true, false, dir.toString(), "unknown", "unknown", "*");
            IllegalStateException refused = assertThrows(IllegalStateException.class, setup::start);
            assertTrue(refused.getMessage().startsWith("LV-CFG-001: lexavault.debug.trace"), refused.getMessage());
            assertFalse(DebugTrace.installed());
        }
    }

    @Test
    void offNothingIsInstalledAndNothingIsWritten() throws Exception {
        new DebugTraceSetup(profile("local"), false, true, dir.toString(), "unknown", "unknown", "*").start();
        new DebugTraceSetup(profile("prod"), false, false, dir.toString(), "unknown", "unknown", "*").start();
        assertFalse(DebugTrace.installed());
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6d-26", "a.pdf"), true)) {
            DebugTrace.record(1, "step", DebugTrace.data("value", "512-38-4471"));
        }
        try (Stream<Path> files = Files.list(dir)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void onInLocalAPagesBundleIsWrittenAndEachJobAddsToIt() throws Exception {
        DebugTraceSetup setup = new DebugTraceSetup(profile("local"), true, false, dir.toString(), "unknown", "unknown", "*");
        setup.start();
        assertTrue(DebugTrace.installed());
        DebugTrace.Target target = new DebugTrace.Target("v6d-26-mortgage", "paystub.pdf");
        try (DebugTrace.Scope ignored = DebugTrace.open(target, true)) {
            DebugTrace.image(1, "routed", png());
            DebugTrace.record(1, "reading.ocr", DebugTrace.data("rows", java.util.List.of("SSN XXX-XX-5130")));
            DebugTrace.box(1, "found", "SSN", 0.2, 0.2, 0.1, 0.02);
            DebugTrace.record(DebugTrace.DOCUMENT, "ai.request", DebugTrace.data("rawAnswer", "{\"findings\":[]}"));
        }
        try (DebugTrace.Scope ignored = DebugTrace.open(target, true)) {
            DebugTrace.record(1, "finding", DebugTrace.data("value", "5130", "decision", "COVER"));
            DebugTrace.box(1, "covered", "SSN", 0.2, 0.2, 0.1, 0.02);
        }
        Path page = dir.resolve("v6d-26-mortgage").resolve("paystub.pdf").resolve("page-1");
        String json = Files.readString(page.resolve("trace.json"));
        assertTrue(json.contains("SSN XXX-XX-5130") && json.contains("\"5130\""), "both jobs: " + json);
        assertTrue(json.indexOf("reading.ocr") < json.indexOf("\"finding\""), "in order");
        assertTrue(Files.readString(page.resolve("trace.md")).contains("## finding"));
        assertTrue(Files.exists(page.resolve("routed.png")));
        BufferedImage boxes = ImageIO.read(page.resolve("boxes.png").toFile());
        assertEquals(200, boxes.getWidth());
        assertTrue(Files.readString(dir.resolve("v6d-26-mortgage").resolve("paystub.pdf").resolve("document")
                .resolve("trace.json")).contains("ai.request"));
        setup.stop();
        assertFalse(DebugTrace.installed());
    }

    @Test
    void aCaseOrFileNameCannotLeaveTheTraceFolder() {
        DebugTraceWriter writer = new DebugTraceWriter(dir);
        Path folder = writer.pageFolder(new DebugTrace.Target("..\\..\\Windows", "../../x.pdf"), 2);
        assertTrue(folder.startsWith(dir.toAbsolutePath().normalize()), folder.toString());
        assertEquals("page-2", folder.getFileName().toString());
    }

    private static byte[] png() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(200, 260, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
}
