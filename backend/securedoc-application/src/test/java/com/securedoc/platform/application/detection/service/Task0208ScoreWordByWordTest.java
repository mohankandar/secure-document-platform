package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0208 (F2, A's 0207 audit; L2): 0202's "no score in either reading" read the page's words in the box joined. Words
 * lying on top of each other (a row read twice: an OCR word "742" with the characters "7", "4", "2" over it) join without
 * a space and lose the score, so an item whose model characters hold none ("7421") was dropped while the page showed a
 * readable score. Each word is now also tested alone. Made-up values.
 */
class Task0208ScoreWordByWordTest {

    private static final double CW = 0.0075;
    private static final BoundingBox BOX = BoundingBox.of(0.223, 0.298, 0.030, 0.016);

    /** "Credit Score 742": the score as one OCR word, and, if {@code twice}, its characters again a hair off. */
    private static PageText page(boolean twice) {
        StringBuilder text = new StringBuilder("Credit Score 742");
        List<TextSpan> spans = new ArrayList<>(List.of(
                new TextSpan(0, 6, 0.120, 0.300, 6 * CW, 0.012, 0.95),
                new TextSpan(7, 12, 0.170, 0.300, 5 * CW, 0.012, 0.95),
                new TextSpan(13, 16, 0.225, 0.300, 3 * CW, 0.012, 0.95)));
        if (twice) {
            text.append("\n742");
            int at = text.length() - 3;
            for (int k = 0; k < 3; k++) {
                spans.add(new TextSpan(at + k, at + k + 1, 0.2255 + k * CW, 0.3003, CW, 0.0115, 1.0));
            }
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static VisionPageResult.Item item(String text) {
        return new VisionPageResult.Item(Kind.CREDIT_SCORE, BOX, false, text, "Credit Score");
    }

    @Test
    void aScoreReadTwiceOnTopOfItselfIsStillAScore() {
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, BOX, page(true), false, item("7421")),
                "the page's own word \"742\" holds a score: not dropped");
    }

    @Test
    void readOnceAsBefore() {
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, BOX, page(false), false, item("7421")));
    }

    @Test
    void stillNoScoreWhereNoWordHoldsOne() {
        PageText fico = new PageText(1, 612, 792, "Model FICO 8", List.of(
                new TextSpan(0, 5, 0.120, 0.300, 5 * CW, 0.012, 0.95),
                new TextSpan(6, 10, 0.225, 0.300, 4 * CW, 0.012, 0.95),
                new TextSpan(11, 12, 0.258, 0.300, CW, 0.012, 0.95)), ExtractionSource.OCR, 0.9);
        assertTrue(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, BoundingBox.of(0.223, 0.298, 0.045, 0.016),
                fico, false, item("FICO 8")), "0202 unchanged: neither reading holds a score");
    }
}
