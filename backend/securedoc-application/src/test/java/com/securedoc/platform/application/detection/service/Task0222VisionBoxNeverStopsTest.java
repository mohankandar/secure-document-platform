package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0222 (design chat 5 Dec 00:19, option a; the v6-16 stop of the benchmark of 5 Dec): a vision item whose box
 * cannot be built (outside the page, or no size: LV-REV-006) never stops the document. The page goes to a person as a
 * page check naming the cause, and the other items on the page are kept. And the box a row read twice gave (task 0099
 * adds the page's stored text after OCR's, so a later word can stand left of an earlier one) is now the union of its
 * words. Made-up values.
 */
class Task0222VisionBoxNeverStopsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    private static final BoundingBox SCORE_BOX = BoundingBox.of(0.195, 0.317, 0.060, 0.015);
    private static final BoundingBox SSN_BOX = BoundingBox.of(0.220, 0.500, 0.090, 0.012);

    @Test
    void aRowReadTwiceGivesTheRunTheBoxOverAllItsWords() {
        // A row read twice (0099 adds the page's stored text after OCR's): "74" at 0.225, then "2" at 0.200, left of
        // it. Before: the run's box ran from 0.225 to 0.2075, below zero wide, and the document stopped (LV-REV-006).
        VisionPageResult.Item score = new VisionPageResult.Item(Kind.CREDIT_SCORE, SCORE_BOX, false, "742",
                "Credit Score");
        BoundingBox run = VisionFindings.ownCharactersNear(SCORE_BOX, rowReadTwice(), score);
        assertNotNull(run, "the model's characters stand once near its box");
        assertEquals(0.200, run.left(), 1e-9, "from the leftmost word: " + run);
        assertEquals(0.225 + 2 * 0.0075, run.left() + run.width(), 1e-9, "to the rightmost word's end: " + run);
    }

    @Test
    void aRowReadTwiceNeverStopsTheDocument() {
        // What the item becomes is decided by the rules as before (here its box's words, "2 74", hold no score); the
        // document is never stopped and the page gets no page check for its box.
        List<Candidate> found = vision(rowReadTwice(), new VisionPageResult.Item(Kind.CREDIT_SCORE, SCORE_BOX, false,
                "742", "Credit Score"));
        assertTrue(found.stream().noneMatch(c -> c.type() == EntityType.UNREAD_PAGE), "no page check: " + found);
    }

    private static PageText rowReadTwice() {
        return new Page()
                .row(0.300, 0.010, "Bureau", 0.084)
                .row(0.331, 0.008, "74", 0.225)
                .row(0.331, 0.008, "2", 0.200)
                .build();
    }

    @Test
    void aBoxWithNoSizeSendsThePageToAPersonAndKeepsTheOtherItems() {
        // The score's word was read with no height: a box over it has none, and cannot be built.
        PageText page = new Page()
                .row(0.331, 0.0, "742", 0.225)
                .row(0.500, 0.012, "078-05-1120", 0.222)
                .build();
        List<Candidate> found = vision(page,
                new VisionPageResult.Item(Kind.CREDIT_SCORE, SCORE_BOX, false, "742", "Credit Score"),
                new VisionPageResult.Item(Kind.SSN, SSN_BOX, false, "078-05-1120", "SSN"));
        Candidate check = found.stream().filter(c -> c.type() == EntityType.UNREAD_PAGE).findFirst().orElseThrow(
                () -> new AssertionError("a page check is raised: " + found));
        assertEquals(VisionFindings.BOX_NOT_VALID, check.placement().reason(), "the cause is named");
        assertEquals("LV-REV-006", check.placement().reason());
        assertFalse(check.location().hasBoundingBox(), "the page check has no place, so nothing is delivered unread");
        assertTrue(found.stream().anyMatch(c -> c.type() == EntityType.SSN), "the page's other items are kept: " + found);
        assertEquals(1, found.stream().filter(c -> c.type() == EntityType.UNREAD_PAGE).count(), "one check a page");
    }

    @Test
    void aPageWithGoodBoxesRaisesNoCheck() {
        PageText page = new Page().row(0.331, 0.008, "742", 0.225).build();
        List<Candidate> found = vision(page, new VisionPageResult.Item(Kind.CREDIT_SCORE, SCORE_BOX, false, "742",
                "Credit Score"));
        assertTrue(found.stream().noneMatch(c -> c.type() == EntityType.UNREAD_PAGE), "no check: " + found);
        assertNull(found.get(0).placement().reason(), "covered on the model's own label");
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static List<Candidate> vision(PageText page, VisionPageResult.Item... items) {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(),
                EnumSet.of(EntityType.CREDIT_SCORE, EntityType.SSN, EntityType.DATE_OF_BIRTH), 0.8,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(items), false), policy, page, false, TODAY);
    }

    /** A read page built line by line: top, word height, then word, left, … */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, double height, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                spans.add(new TextSpan(start, text.length(), (Double) wordsAndLefts[i + 1], top, 0.0075 * word.length(),
                        height, 0.95));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        }
    }
}
