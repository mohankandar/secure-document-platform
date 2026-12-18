package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingPlacement;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A card whose last group the reading cut short (card-cut-tail): its cover reaches the characters the reading missed, at
 * the width of its own characters, never into the next word on its row. Made-up numbers.
 */
class CutTailCardBoxTest {

    private static final double EACH = 0.0075;

    /** One row, words placed left to right; a wider gap before the word at {@code wideGapAt}. */
    private static PageText row(String text, int wideGapAt, double wideGap) {
        List<TextSpan> spans = new ArrayList<>();
        double left = 0.08;
        int i = 0, word = 0;
        while (i < text.length()) {
            if (text.charAt(i) == ' ') {
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && text.charAt(i) != ' ') i++;
            if (word++ == wideGapAt) left += wideGap;
            double width = EACH * (i - start);
            spans.add(new TextSpan(start, i, left, 0.25, width, 0.0139, 0.95));
            left += width + 0.006;
        }
        return new PageText(1, 612, 792, text, spans, ExtractionSource.OCR, 0.95);
    }

    private static FindingLocation.BoundingBox box(PageText page, String value, String detector) {
        int at = page.text().indexOf(value);
        return FindingLocationMapper.resolveBoundingBox(page, at, at + value.length(), detector).orElseThrow();
    }

    private static double right(FindingLocation.BoundingBox b) {
        return b.left() + b.width();
    }

    @Test
    void aLastGroupReadAsOneDigitIsCoveredThreeCharactersFurther() {
        PageText page = row("6011 1111 1111.1 Discover", 3, 0.35);
        FindingLocation.BoundingBox asRead = box(page, "6011 1111 1111.1", "own-label-rule");
        FindingLocation.BoundingBox reached = box(page, "6011 1111 1111.1",
                SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR);
        assertEquals(right(asRead) + 3 * EACH, right(reached), 1e-9);
        assertEquals(asRead.left(), reached.left(), 1e-9);
        assertEquals(asRead.top(), reached.top(), 1e-9);
    }

    @Test
    void anAmexLastGroupIsFiveLong() {
        PageText page = row("3714 496353.9 Amex", 2, 0.35);
        FindingLocation.BoundingBox asRead = box(page, "3714 496353.9", "own-label-rule");
        FindingLocation.BoundingBox reached = box(page, "3714 496353.9",
                SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR);
        // 4-6 then one digit after the dot: the last group is five long, so four more characters.
        assertEquals(right(asRead) + 4 * EACH, right(reached), 1e-9);
    }

    @Test
    void itNeverReachesIntoTheNextWordOnItsRow() {
        PageText page = row("6011 1111 1111.1 Discover", 3, 0.0);
        FindingLocation.BoundingBox reached = box(page, "6011 1111 1111.1",
                SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR);
        double next = page.spans().get(3).left();
        assertTrue(right(reached) < next, right(reached) + " < " + next);
    }

    @Test
    void aWholeLastGroupOrAnotherDetectorIsTheBoxAsRead() {
        PageText page = row("6011 1111 1111.1117 Discover", 3, 0.35);
        assertEquals(right(box(page, "6011 1111 1111.1117", "own-label-rule")),
                right(box(page, "6011 1111 1111.1117", SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR)), 1e-9);
        PageText cut = row("6011 1111 1111.1 Discover", 3, 0.35);
        assertEquals(right(box(cut, "6011 1111 1111.1", null)), right(box(cut, "6011 1111 1111.1", "own-label-rule")),
                1e-9);
    }

    @Test
    void aMergedFindingKeepsTheReach() {
        PageText page = row("6011 1111 1111.1 Discover", 3, 0.35);
        FindingLocation.BoundingBox asRead = box(page, "6011 1111 1111.1", "own-label-rule");
        FindingLocation.BoundingBox merged = box(page, "6011 1111 1111.1",
                "ai:model+" + SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR);
        assertEquals(right(asRead) + 3 * EACH, right(merged), 1e-9);
    }

    private static SensitiveDataDetectionPort.DetectedEntity card(PageText page, String value, String detector,
                                                                  String reason) {
        int at = page.text().indexOf(value);
        return new SensitiveDataDetectionPort.DetectedEntity("CREDIT_CARD", 1, at, at + value.length(), 0.95, detector,
                "1", reason, null);
    }

    @Test
    void whenTheNextWordStopsTheReachWhatFitsIsCoveredAndAPersonChecksIt() {
        PageText page = row("6011 1111 1111.1 Discover", 3, 0.0);
        var e = card(page, "6011 1111 1111.1", SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR, null);
        assertTrue(FindingLocationMapper.cutTailStopsShort(page, e.startOffset(), e.endOffset(), e.detectorName()));
        assertEquals(FindingPlacement.UNREADABLE_AFTER_LABEL, SensitiveDataDetectionService.reasonOf(e, page));
        // The cover still holds what fits: wider than the box as read.
        assertTrue(right(box(page, "6011 1111 1111.1", e.detectorName()))
                > right(box(page, "6011 1111 1111.1", "own-label-rule")));
    }

    @Test
    void thePagesEdgeStopsTheReachToo() {
        PageText page = row("6011 1111 1111.1", 0, 0.82);
        var e = card(page, "6011 1111 1111.1", SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR, null);
        assertEquals(FindingPlacement.UNREADABLE_AFTER_LABEL, SensitiveDataDetectionService.reasonOf(e, page));
    }

    @Test
    void aFullReachOrAWholeGroupNeedsNoPersonAndAReadersOwnReasonStays() {
        PageText page = row("6011 1111 1111.1 Discover", 3, 0.35);
        var reached = card(page, "6011 1111 1111.1", SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR, null);
        assertFalse(FindingLocationMapper.cutTailStopsShort(page, reached.startOffset(), reached.endOffset(),
                reached.detectorName()));
        assertNull(SensitiveDataDetectionService.reasonOf(reached, page));
        PageText whole = row("6011 1111 1111.1117 Discover", 3, 0.0);
        assertNull(SensitiveDataDetectionService.reasonOf(
                card(whole, "6011 1111 1111.1117", SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR, null), whole));
        PageText close = row("6011 1111 1111.1 Discover", 3, 0.0);
        assertNull(SensitiveDataDetectionService.reasonOf(card(close, "6011 1111 1111.1", "own-label-rule", null), close));
        assertEquals("OTHER_LABEL", SensitiveDataDetectionService.reasonOf(
                card(close, "6011 1111 1111.1", SensitiveDataDetectionPort.CARD_CUT_TAIL_DETECTOR, "OTHER_LABEL"), close));
    }
}
