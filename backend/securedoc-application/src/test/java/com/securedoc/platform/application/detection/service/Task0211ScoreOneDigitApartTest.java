package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0211 (v6-13, design chat 4 Dec 14:10): a covered vision credit score left to a person as SHAPE_NOT_VALID is
 * covered with no person when the model reads three digits in 300-850, the page shows the kind's own label on the box's
 * row, and OCR read the same three places with at most one digit different. Anything else goes its usual way; the
 * cover is never changed. Made-up values.
 */
class Task0211ScoreOneDigitApartTest {

    private static final double CW = 0.0075;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final BoundingBox BOX = BoundingBox.of(0.223, 0.298, 0.030, 0.016);

    /** "Credit Score" and the score OCR read, on one row. */
    private static PageText sameRow(String read) {
        return new PageText(1, 612, 792, "Credit Score " + read, List.of(
                new TextSpan(0, 6, 0.120, 0.300, 6 * CW, 0.012, 0.95),
                new TextSpan(7, 12, 0.170, 0.300, 5 * CW, 0.012, 0.95),
                new TextSpan(13, 16, 0.225, 0.300, 3 * CW, 0.012, 0.95)), ExtractionSource.OCR, 0.9);
    }

    /** "Credit Score" on the row above the score, nothing left of the score on its row. */
    private static PageText labelAbove(String read) {
        return new PageText(1, 612, 792, "Credit Score\n" + read, List.of(
                new TextSpan(0, 6, 0.200, 0.270, 6 * CW, 0.012, 0.95),
                new TextSpan(7, 12, 0.250, 0.270, 5 * CW, 0.012, 0.95),
                new TextSpan(13, 16, 0.225, 0.300, 3 * CW, 0.012, 0.95)), ExtractionSource.OCR, 0.9);
    }

    private static VisionFindings.Decision decide(PageText page, String model) {
        return VisionFindings.decide(EntityType.CREDIT_SCORE, BOX, page, false, TODAY, OwnLabelRule.LastFour.OFF,
                new VisionPageResult.Item(Kind.CREDIT_SCORE, BOX, false, model, "Credit Score"));
    }

    @Test
    void oneDigitApartUnderItsOwnLabelIsCoveredWithNoPerson() {
        VisionFindings.Decision d = decide(sameRow("142"), "742");
        assertNotNull(d, "covered");
        assertNull(d.reason(), "no person: " + d.reason());
    }

    @Test
    void twoDigitsApartStillGoesToAPerson() {
        VisionFindings.Decision d = decide(sameRow("152"), "742");
        assertNotNull(d, "still covered");
        assertEquals("SHAPE_NOT_VALID", d.reason());
    }

    @Test
    void aModelValueOutOfRangeIsNotLifted() {
        VisionFindings.Decision d = decide(sameRow("150"), "950");
        if (d != null) assertNotNull(d.reason(), "never covered with no person on a model value out of range");
    }

    @Test
    void theLabelOnAnotherRowIsNotEnough() {
        VisionFindings.Decision d = decide(labelAbove("142"), "742");
        if (d != null) assertNotNull(d.reason(), "a person decides: " + d);
    }

    @Test
    void onlyTheCreditScoreKind() {
        assertFalse(VisionFindings.scoreOneDigitApart(EntityType.CVV, sameRow("142"), BOX, "142", "742"));
        assertFalse(VisionFindings.scoreOneDigitApart(EntityType.PIN, sameRow("142"), BOX, "142", "742"));
    }
}
