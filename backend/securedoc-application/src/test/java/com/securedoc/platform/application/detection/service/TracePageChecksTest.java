package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every page check a document ends with is in the development trace once, with its reason and the step that made
 * it, whatever step that was, so a replay compare counts a page held for a person. Nothing else is traced here, and
 * nothing when tracing is off.
 */
class TracePageChecksTest {
    private static final TenantId TENANT = TenantId.generate();
    private final List<String> written = new ArrayList<>();
    private final DebugTrace.Sink sink = (target, entries, images, boxes) -> {
        for (DebugTrace.Entry e : entries) {
            if (e.step().equals("pageCheck") || e.step().equals("pageChecksTraced")) {
                written.add(e.page() + " " + e.step() + " " + e.data());
            }
        }
    };

    @AfterEach
    void off() {
        DebugTrace.uninstall();
    }

    @Test
    @DisplayName("each page check once, with its page, reason and maker; a located finding is not a page check")
    void eachPageCheckOnce() {
        Finding slanted = pageCheck(2, "slanted-page-check", "SLANTED_TEXT_TO_PERSON");
        Finding unread = pageCheck(3, "ai-page-check", "AI_NOT_READ");
        Finding cover = Finding.create(TENANT, DocumentId.generate(), EntityType.SSN,
                FindingLocation.withBounds(1, 0, 9, BoundingBox.of(0.1, 0.1, 0.2, 0.02)), Confidence.of(0.95),
                new DetectorSource("own-label-rule", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()));
        DebugTrace.install(sink, false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("case", "a.pdf"), true)) {
            SensitiveDataDetectionService.tracePageChecks(List.of(cover, slanted, unread));
        }
        assertEquals(3, written.size(), written.toString());
        assertTrue(written.get(0).startsWith("2 pageCheck ") && written.get(0).contains("reason=SLANTED_TEXT_TO_PERSON")
                && written.get(0).contains("detector=slanted-page-check"), written.get(0));
        assertTrue(written.get(1).startsWith("3 pageCheck ") && written.get(1).contains("reason=AI_NOT_READ")
                && written.get(1).contains("detector=ai-page-check"), written.get(1));
        assertTrue(written.get(2).startsWith(DebugTrace.DOCUMENT + " pageChecksTraced ")
                && written.get(2).contains("pageChecks=2"), written.get(2));
    }

    @Test
    @DisplayName("no page check: the document still says page checks were traced, so a record tells none from not recorded")
    void noPageCheckStillMarked() {
        DebugTrace.install(sink, false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("case", "a.pdf"), true)) {
            SensitiveDataDetectionService.tracePageChecks(List.of());
        }
        assertEquals(List.of(DebugTrace.DOCUMENT + " pageChecksTraced {pageChecks=0}"), written);
    }

    @Test
    @DisplayName("a page check with no reason is traced with a fixed NO_REASON, never its maker's version")
    void noReasonIsFixed() {
        Finding bare = Finding.create(TENANT, DocumentId.generate(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(4),
                Confidence.of(0.0), new DetectorSource("vision-page-check", "7.1"),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        DebugTrace.install(sink, false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("case", "a.pdf"), true)) {
            SensitiveDataDetectionService.tracePageChecks(List.of(bare));
        }
        assertTrue(written.get(0).startsWith("4 pageCheck ") && written.get(0).contains("reason=NO_REASON")
                && !written.get(0).contains("7.1"), written.get(0));
    }

    @Test
    @DisplayName("tracing off: nothing is recorded")
    void offRecordsNothing() {
        DebugTrace.install(sink, false);
        SensitiveDataDetectionService.tracePageChecks(List.of(pageCheck(1, "ai-page-check", "AI_NOT_READ")));
        assertEquals(List.of(), written);
    }

    private static Finding pageCheck(int page, String detector, String why) {
        Finding f = Finding.create(TENANT, DocumentId.generate(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(page),
                Confidence.of(0.0), new DetectorSource(detector, why), FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        f.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.PAGE_CHECK, FindingPlacement.Method.CHECK,
                FindingPlacement.How.PAGE, why));
        return f;
    }
}
