package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0235 (1) (owner 5 Dec 23:16; B's overnight benchmark, v6e-12 p1): a licence number found in the page's words
 * and by the vision model was covered with the union of the two boxes; the model's box is the whole cell, a little
 * higher on a tilted scan, and the cover cut the date in the row above (its bottom at 0.1901). Boxes as the replay of
 * v6e-12 p1.
 */
class Task0235CoverRowBandTest {

    private static final double MARGIN = 0.004;
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    /** The reader's words of the licence number, and the model's cell box. */
    private static final BoundingBox WORDS = BoundingBox.of(0.6846, 0.1915, 0.0785, 0.0204);
    private static final BoundingBox CELL = BoundingBox.of(0.673, 0.183, 0.219, 0.0269);
    private static final double DATE_ABOVE_BOTTOM = 0.1901;

    private static Candidate text(BoundingBox box, How how) {
        return new Candidate(EntityType.DRIVERS_LICENSE_NUMBER, FindingLocation.withBounds(1, 214, 223, box), 0.95,
                new DetectorSource("own-label-rule", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()),
                FindingPlacement.automatic(Reader.OCR, Method.PATTERN, how));
    }

    private static Candidate vision(BoundingBox box) {
        return new Candidate(EntityType.DRIVERS_LICENSE_NUMBER, FindingLocation.withBounds(1, 0, 0, box), 0.9,
                new DetectorSource("vision", "1"), FindingOrigin.of(DetectionPath.VISION, List.of(VISION)),
                FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX));
    }

    private static BoundingBox merged(Candidate text, Candidate vision) {
        List<Candidate> out = VisionFindings.merge(List.of(text), List.of(vision));
        assertEquals(1, out.size(), "one finding");
        return out.get(0).location().boundingBox();
    }

    @Test
    void theCoverStaysInTheReadersRowBand() {
        BoundingBox box = merged(text(WORDS, How.READER_WORDS), vision(CELL));
        // The red side: before 0235 the cover's top was the cell's, 0.183, over the date above.
        assertTrue(box.top() > DATE_ABOVE_BOTTOM - 0.003, "top " + box.top());
        assertEquals(WORDS.top() - MARGIN, box.top(), 1e-9);
        assertEquals(WORDS.top() + WORDS.height(), box.top() + box.height(), 1e-9, "the union's bottom, within the band");
        assertEquals(CELL.left(), box.left(), 1e-9, "the width is the union's");
        assertEquals(CELL.left() + CELL.width(), box.left() + box.width(), 1e-9);
    }

    @Test
    void theCoverIsNeverSmallerThanTheReadersWordsAndTheMargin() {
        BoundingBox box = merged(text(WORDS, How.READER_WORDS), vision(CELL));
        assertTrue(box.top() <= WORDS.top() - MARGIN + 1e-9);
        assertTrue(box.top() + box.height() >= WORDS.top() + WORDS.height() - 1e-9);
        assertTrue(box.left() <= WORDS.left() && box.left() + box.width() >= WORDS.left() + WORDS.width());
    }

    @Test
    void withoutTheReadersOwnWordsTheBoxIsAsBefore() {
        BoundingBox box = merged(text(WORDS, How.MATCHED_WORDS), vision(CELL));
        assertEquals(CELL.top(), box.top(), 1e-9, "the union, as before");
    }
}
