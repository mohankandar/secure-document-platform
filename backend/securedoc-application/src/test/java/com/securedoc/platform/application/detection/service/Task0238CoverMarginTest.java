package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingPlacement.How;
import com.securedoc.platform.domain.finding.FindingPlacement.Method;
import com.securedoc.platform.domain.finding.FindingPlacement.Reader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0238 (B's round on 0235, v6e-12's auto contract p1, AI on): 0235 kept the licence number's cover in its row band,
 * but the band's margin (0.004) above the reader's words still lay over the bottom of the contract date in the row above:
 * 15% of the date's height, and the scorer counts a must-not value covered from 10%. With the page's words the margin
 * stops halfway to another row's word across the box. Boxes as the replay of that page (synthetic values).
 */
class Task0238CoverMarginTest {

    private static final double MARGIN = 0.004;
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    /** The reader's words of the licence number, and the model's cell box (the replay's). */
    private static final BoundingBox WORDS = BoundingBox.of(0.6846, 0.1915, 0.0785, 0.0204);
    private static final BoundingBox CELL = BoundingBox.of(0.673, 0.183, 0.219, 0.0269);
    /** The contract date in the row above, as the scorer's reader places it on the original (bottom 0.1901). */
    private static final BoundingBox DATE_ABOVE = BoundingBox.of(0.6866, 0.1735, 0.0687, 0.0166);

    private record W(String text, double left, double top, double width, double height) { }

    private static PageText page(List<W> words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double top = -1;
        for (W w : words) {
            if (!text.isEmpty()) text.append(w.top() == top ? " " : "\n");
            top = w.top();
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 0.95));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    /** The page as the reading service gave it around the licence number (Find's words). */
    private static final List<W> CONTRACT_DATE_ROW = List.of(
            new W("Contract", 0.36, 0.172, 0.06, 0.016), new W("No.", 0.425, 0.172, 0.025, 0.016),
            new W("1234-5678-9012", 0.455, 0.172, 0.09, 0.016), new W("|", 0.559, 0.167, 0.002, 0.018),
            new W("Date", 0.563, 0.169, 0.035, 0.015), new W("01/02/2025", 0.688, 0.173, 0.071, 0.016));
    private static final List<W> LICENCE_ROW = List.of(
            new W("Driver's", 0.562, 0.191, 0.053, 0.014), new W("License", 0.609, 0.193, 0.049, 0.014),
            new W("No.", 0.655, 0.194, 0.023, 0.013), new W("YK1234567Z", 0.6846, 0.1915, 0.0785, 0.0204));

    private static List<W> rows(List<W> first, List<W> second) {
        List<W> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    private static Candidate text(BoundingBox box) {
        return new Candidate(EntityType.DRIVERS_LICENSE_NUMBER, FindingLocation.withBounds(1, 214, 223, box), 0.95,
                new DetectorSource("own-label-rule", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()),
                FindingPlacement.automatic(Reader.OCR, Method.PATTERN, How.READER_WORDS));
    }

    private static Candidate vision(BoundingBox box) {
        return new Candidate(EntityType.DRIVERS_LICENSE_NUMBER, FindingLocation.withBounds(1, 0, 0, box), 0.9,
                new DetectorSource("vision", "1"), FindingOrigin.of(DetectionPath.VISION, List.of(VISION)),
                FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX));
    }

    private static BoundingBox merged(BoundingBox words, BoundingBox cell, PageText page) {
        List<Candidate> out = VisionFindings.merge(List.of(text(words)), List.of(vision(cell)),
                page == null ? Map.of() : Map.of(1, page));
        assertEquals(1, out.size(), "one finding");
        return out.get(0).location().boundingBox();
    }

    /** The share of {@code value}'s box the cover lies over (the scorer's measure). */
    private static double coveredShare(BoundingBox cover, BoundingBox value) {
        double w = Math.min(cover.left() + cover.width(), value.left() + value.width()) - Math.max(cover.left(), value.left());
        double h = Math.min(cover.top() + cover.height(), value.top() + value.height()) - Math.max(cover.top(), value.top());
        return w <= 0 || h <= 0 ? 0 : w * h / (value.width() * value.height());
    }

    @Test
    void theMarginStopsHalfwayToTheDateInTheRowAbove() {
        BoundingBox box = merged(WORDS, CELL, page(rows(CONTRACT_DATE_ROW, LICENCE_ROW)));
        // The red side: on 0235's code the top is the words' top less the margin, 0.1875: 15% of the date's height.
        assertEquals((0.173 + 0.016 + WORDS.top()) / 2, box.top(), 1e-9, "halfway between the date's bottom and the words");
        assertTrue(coveredShare(box, DATE_ABOVE) < 0.1, "the date above stays readable: " + coveredShare(box, DATE_ABOVE));
    }

    @Test
    void theReadersWordsAreAlwaysCovered() {
        BoundingBox box = merged(WORDS, CELL, page(rows(CONTRACT_DATE_ROW, LICENCE_ROW)));
        assertTrue(box.top() <= WORDS.top() + 1e-9, "top " + box.top());
        assertTrue(box.top() + box.height() >= WORDS.top() + WORDS.height() - 1e-9);
        assertTrue(box.left() <= WORDS.left() && box.left() + box.width() >= WORDS.left() + WORDS.width());
        assertEquals(CELL.left() + CELL.width(), box.left() + box.width(), 1e-9, "the width is the union's");
    }

    @Test
    void theMarginBelowStopsHalfwayToTheRowBelow() {
        // The cell reaching down instead: the date of birth's row right under the licence number.
        BoundingBox low = BoundingBox.of(0.673, 0.19, 0.219, 0.031);
        List<W> belowRow = List.of(new W("05/06/1990", 0.686, 0.214, 0.07, 0.016));
        BoundingBox box = merged(WORDS, low, page(rows(LICENCE_ROW, belowRow)));
        double wordsBottom = WORDS.top() + WORDS.height();
        assertEquals((0.214 + wordsBottom) / 2, box.top() + box.height(), 1e-9);
    }

    @Test
    void theValuesOwnRowStopsNothing() {
        // Only the licence row: its label words lie across the cover too, and stop no margin.
        BoundingBox box = merged(WORDS, CELL, page(LICENCE_ROW));
        assertEquals(WORDS.top() - MARGIN, box.top(), 1e-9, "the full margin, as 0235");
    }

    @Test
    void aRowFarAboveStopsNothing() {
        List<W> farAbove = List.of(new W("01/02/2025", 0.688, 0.12, 0.071, 0.016));
        BoundingBox box = merged(WORDS, CELL, page(rows(farAbove, LICENCE_ROW)));
        assertEquals(WORDS.top() - MARGIN, box.top(), 1e-9);
    }

    @Test
    void aWordOfAnotherColumnStopsNothing() {
        // The same date row, but the date stands left of the cover: no word across the box.
        List<W> leftOnly = List.of(new W("01/02/2025", 0.40, 0.173, 0.071, 0.016));
        BoundingBox box = merged(WORDS, CELL, page(rows(leftOnly, LICENCE_ROW)));
        assertEquals(WORDS.top() - MARGIN, box.top(), 1e-9);
    }

    @Test
    void withoutThePagesWordsTheBoxIsAs0235() {
        BoundingBox box = merged(WORDS, CELL, null);
        assertEquals(WORDS.top() - MARGIN, box.top(), 1e-9);
    }
}
