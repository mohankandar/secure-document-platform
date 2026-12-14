package com.securedoc.platform.application.debug;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0181: the development debug trace's scope (off: nothing; test sets only; follows work to a pool's thread). */
class DebugTraceTest {

    private final List<String> written = new ArrayList<>();
    private final DebugTrace.Sink sink = (target, entries, images, boxes) -> {
        for (DebugTrace.Entry e : entries) written.add(target.caseRef() + "/" + target.file() + "/" + e.page() + "/" + e.step());
        for (DebugTrace.Image i : images) written.add(target.caseRef() + "/" + i.page() + "/image:" + i.name());
        for (DebugTrace.Box b : boxes) written.add(target.caseRef() + "/" + b.page() + "/box:" + b.layer() + ":" + b.label());
    };

    @AfterEach
    void off() {
        DebugTrace.uninstall();
    }

    @Test
    void offNothingIsKeptAndNothingIsWritten() {
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6d-26", "a.pdf"), true)) {
            assertFalse(DebugTrace.on());
            DebugTrace.record(1, "step", DebugTrace.data("value", "123-45-6789"));
            DebugTrace.image(1, "routed", new byte[]{1});
        }
        assertTrue(written.isEmpty());
        assertFalse(DebugTrace.installed());
    }

    @Test
    void onATestSetCaseIsWrittenWhenItsScopeCloses() {
        DebugTrace.install(sink, false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6d-26", "a.pdf"), true)) {
            assertTrue(DebugTrace.on());
            DebugTrace.record(2, "ocr.words", DebugTrace.data("text", "SSN", "missing", null));
            DebugTrace.image(2, "routed", new byte[]{1});
            DebugTrace.box(2, "covered", "SSN", 0.1, 0.2, 0.3, 0.04);
            assertTrue(written.isEmpty(), "written at close");
        }
        assertEquals(List.of("v6d-26/a.pdf/2/ocr.words", "v6d-26/2/image:routed", "v6d-26/2/box:covered:SSN"), written);
        assertFalse(DebugTrace.on(), "closed");
    }

    @Test
    void onACaseNotFromATestSetIsNotTracedUnlessOtherCasesAreAllowed() {
        DebugTrace.install(sink, false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("upload", "a.pdf"), false)) {
            assertFalse(DebugTrace.on());
            DebugTrace.record(1, "step", DebugTrace.data("value", "x"));
        }
        assertTrue(written.isEmpty());

        DebugTrace.install(sink, true);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("upload", "a.pdf"), false)) {
            DebugTrace.record(1, "step", DebugTrace.data());
        }
        assertEquals(List.of("upload/a.pdf/1/step"), written);
    }

    @Test
    void workHandedToAPoolsThreadKeepsTheScope() throws Exception {
        DebugTrace.install(sink, false);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("c", "f.pdf"), true)) {
            pool.submit(DebugTrace.carry(() -> {
                DebugTrace.record(3, "ai.request", DebugTrace.data("rawAnswer", "{}"));
                return null;
            })).get();
            pool.submit(() -> DebugTrace.record(3, "not.carried", DebugTrace.data())).get();
        } finally {
            pool.shutdownNow();
        }
        assertEquals(List.of("c/f.pdf/3/ai.request"), written);
    }

    @Test
    void aPhaseNamesTheStepsAndPicturesThatFollowIt() {
        DebugTrace.install(sink, false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("c", "f.pdf"), true)) {
            String before = DebugTrace.phase("finalCheck");
            DebugTrace.record(1, "held", DebugTrace.data());
            DebugTrace.image(1, "routed", new byte[]{1});
            DebugTrace.phase(before);
            DebugTrace.record(1, "after", DebugTrace.data());
        }
        assertEquals(List.of("c/f.pdf/1/finalCheck.held", "c/f.pdf/1/after", "c/1/image:finalCheck-routed"), written);
    }

    @Test
    void aSecondScopeOnTheSameThreadAddsToTheFirstAndAWriterThatFailsStopsNothing() {
        DebugTrace.install((t, e, i, b) -> { throw new IllegalStateException("disk full"); }, false);
        try (DebugTrace.Scope outer = DebugTrace.open(new DebugTrace.Target("c", "f.pdf"), true)) {
            try (DebugTrace.Scope inner = DebugTrace.open(new DebugTrace.Target("c", "g.pdf"), true)) {
                DebugTrace.record(1, "step", DebugTrace.data());
            }
            assertTrue(DebugTrace.on(), "the inner scope did nothing; the outer one is still open");
        }
        assertFalse(DebugTrace.on());
    }
}
