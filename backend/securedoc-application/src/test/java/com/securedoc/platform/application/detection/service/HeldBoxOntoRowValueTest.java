package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A loan application row: "Credit score (current)" and the score to its right. The vision model read the score, but
 * its box stands on the label's letters, and OCR read one digit of the score differently, so the item goes to a person
 * with the box on the label: a person's yes would cover the label and leave the score readable. With the switch on, the
 * held box also takes in the row's value of the item's kind. Made-up values.
 */
class HeldBoxOntoRowValueTest {

    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v4", "d".repeat(64));
    /** The score's word on the page as OCR read it: left, top, width, height. */
    private static final double[] SCORE = {0.45, 0.200, 0.0225, 0.012};

    @BeforeEach
    void startOff() {
        VisionFindings.heldBoxOntoRowValue(false);
    }

    @AfterEach
    void backToDefault() {
        VisionFindings.heldBoxOntoRowValue(Boolean.parseBoolean(DetectionSettings.HELD_BOX_ONTO_ROW_VALUE_DEFAULT));
    }

    /**
     * The application's rows. OCR read the score's label as two stray letters; {@code scoreRead} is the score as OCR
     * read it, further right on the label's row (null: none). The next row holds the loan amount.
     */
    private static PageText application(String scoreRead, Object[]... more) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        List<Object[]> words = new ArrayList<>(List.of(new Object[][]{{"Applicant", 0.100, 0.150, 0.9},
                {"name", 0.170, 0.150, 0.9}, {"C", 0.100, 0.200, 0.4}, {"H", 0.130, 0.200, 0.4},
                {scoreRead, SCORE[0], SCORE[1], 0.6}, {"Loan", 0.100, 0.240, 0.9}, {"amount", 0.140, 0.240, 0.9},
                {"250,000", 0.45, 0.240, 0.9}}));
        words.addAll(List.of(more));
        words.removeIf(w -> w[0] == null);
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            String word = (String) w[0];
            text.append(word);
            double width = word.equals(scoreRead) ? SCORE[2] : 0.0075 * word.length();
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], width, 0.012, (double) w[3]));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    /** The vision item: the score "742" read with its label, its box on the label's two letters. */
    private static Candidate held(PageText page) {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.CREDIT_SCORE),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.CREDIT_SCORE,
                BoundingBox.of(0.098, 0.196, 0.045, 0.02), false, "742", "Credit score (current)");
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy, page,
                false, LocalDate.of(2026, 12, 19));
        Candidate c = found.stream().filter(f -> f.type() == EntityType.CREDIT_SCORE).findFirst()
                .orElseThrow(() -> new AssertionError("no held score: " + found));
        assertNotNull(c.placement().reason(), "held for a person");
        return c;
    }

    /** The share of the score's word inside the item's box. */
    private static double scoreInBox(Candidate c) {
        BoundingBox b = c.location().boundingBox();
        double across = Math.max(0, Math.min(b.left() + b.width(), SCORE[0] + SCORE[2]) - Math.max(b.left(), SCORE[0]));
        double down = Math.max(0, Math.min(b.top() + b.height(), SCORE[1] + SCORE[3]) - Math.max(b.top(), SCORE[1]));
        return across * down / (SCORE[2] * SCORE[3]);
    }

    @Test
    void offAHeldBoxOnTheLabelLeavesTheScoreOutside() {
        assertEquals(0.0, scoreInBox(held(application("748"))), 1e-9);
    }

    @Test
    void onAHeldBoxOnTheLabelAlsoTakesInTheRowsScore() {
        VisionFindings.heldBoxOntoRowValue(true);
        Candidate c = held(application("748"));
        assertEquals(1.0, scoreInBox(c), 1e-9);
        BoundingBox b = c.location().boundingBox();
        assertTrue(b.left() <= 0.098 && b.top() <= 0.196, "the box only grows");
    }

    @Test
    void onAWordWithNeitherTheShapeNorTheDigitCountIsNotTaken() {
        VisionFindings.heldBoxOntoRowValue(true);
        assertEquals(0.0, scoreInBox(held(application("7A8"))), 1e-9, "two digits, not the model's three");
        assertEquals(0.0, scoreInBox(held(application("1742"))), 1e-9, "four digits, of no score's shape");
    }

    @Test
    void onAWordOfAnotherRowIsNotTaken() {
        VisionFindings.heldBoxOntoRowValue(true);
        Candidate c = held(application("N/A"));
        BoundingBox b = c.location().boundingBox();
        assertTrue(b.top() + b.height() < 0.240, "the loan amount's row is not taken");
        assertTrue(b.left() + b.width() < SCORE[0], "nothing of the score's shape on the row");
    }

    @Test
    void onAValueInTheFormsOtherColumnIsNotTaken() {
        VisionFindings.heldBoxOntoRowValue(true);
        Candidate c = held(application(null, new Object[]{"Fee", 0.40, 0.200, 0.9}, new Object[]{"125", 0.47, 0.200, 0.9}));
        BoundingBox b = c.location().boundingBox();
        assertTrue(b.left() + b.width() < 0.40, "the other column's label and value are not taken: " + b);
    }

    @Test
    void onAValueAfterTheLabelIsTakenBeforeOneBeforeIt() {
        VisionFindings.heldBoxOntoRowValue(true);
        Candidate c = held(application("748", new Object[]{"601", 0.055, 0.200, 0.9}));
        BoundingBox b = c.location().boundingBox();
        assertEquals(1.0, scoreInBox(c), 1e-9);
        assertTrue(b.left() > 0.055 + 0.0075 * 3, "the word before the label is not taken: " + b);
    }

    @Test
    void onANumberInsideTheLabelIsSteppedOverToTheScore() {
        VisionFindings.heldBoxOntoRowValue(true);
        Candidate c = held(application("748", new Object[]{"(300-850)", 0.160, 0.200, 0.9}));
        assertEquals(1.0, scoreInBox(c), 1e-9, "the label's range is part of the label");
    }

    @Test
    void onANumberOfAnotherKindAfterAWideGapStillStopsTheWalk() {
        VisionFindings.heldBoxOntoRowValue(true);
        Candidate c = held(application("748", new Object[]{"12/2026", 0.300, 0.200, 0.9}));
        assertEquals(0.0, scoreInBox(c), 1e-9, "another field's value parts the row");
    }
}
