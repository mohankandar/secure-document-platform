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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0202 (v6d-23 credit authorisation): the model listed "FICO 8" under "Model" as a credit score beside the real
 * score; OCR read those words unsurely, so a person was asked. A credit-score item is no finding when neither the
 * model's own characters nor the page's words in its box hold a three-digit number from 300 to 850; a score in either
 * reading goes its usual way. Made-up values.
 */
class Task0202NoScoreEitherReaderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    /** v6d-23's box on "FICO 8". */
    private static final BoundingBox MODEL_BOX = BoundingBox.of(0.650, 0.319, 0.057, 0.013);

    /** The credit authorisation's rows: the score under "Credit Score", the scoring model under "Model". */
    private static PageText authorisation(String modelWord, String modelNumber) {
        return new Page()
                .row(0.300, 0.012, "Credit", 0.227, "Score", 0.270, "Model", 0.600)
                .row(0.319, 0.013, "712", 0.232, modelWord, 0.650, modelNumber, 0.690)
                .build();
    }

    private static VisionPageResult.Item item(String text, String label) {
        return new VisionPageResult.Item(Kind.CREDIT_SCORE, MODEL_BOX, false, text, label);
    }

    @Test
    void theScoringModelsNameUnderModelIsNoScore() {
        assertTrue(vision(authorisation("FICO", "8"), item("FICO 8", "Model")).isEmpty(),
                "neither reader holds a score: dropped");
    }

    @Test
    void aScoreInTheModelsCharactersKeepsTheUsualWay() {
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, MODEL_BOX, authorisation("FICO", "8"), false,
                item("742", "Credit Score")));
    }

    @Test
    void aScoreInThePagesWordsKeepsTheUsualWay() {
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, MODEL_BOX, authorisation("Score", "742"),
                false, item("FICO 8", "Model")));
        // End to end, this made-up item then goes the usual way: the older rules decide it (here SHAPE_NOT_VALID, the
        // model's own "FICO 8" being no score's shape), not 0202.
    }

    @Test
    void oneReaderAloneNeverDrops() {
        PageText page = authorisation("FICO", "8");
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, MODEL_BOX, page, false, item(null, "Model")),
                "no characters from the model");
        PageText empty = new Page().row(0.100, 0.012, "Credit", 0.227, "Score", 0.270).build();
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, MODEL_BOX, empty, false, item("FICO 8", "Model")),
                "no words read in the box");
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, MODEL_BOX, null, false, item("FICO 8", "Model")),
                "no page read");
    }

    @Test
    void onlyACreditScoreAndNeverACheckLine() {
        PageText page = authorisation("FICO", "8");
        assertFalse(VisionFindings.noScoreEither(EntityType.SSN, MODEL_BOX, page, false, item("FICO 8", "Model")));
        assertFalse(VisionFindings.noScoreEither(EntityType.CREDIT_SCORE, MODEL_BOX, page, true, item("FICO 8", "Model")));
    }

    @Test
    void aScoreIsThreeDigitsFrom300To850() {
        assertTrue(VisionFindings.holdsAScore("742"));
        assertTrue(VisionFindings.holdsAScore("Score: 300"));
        assertTrue(VisionFindings.holdsAScore("850/850"));
        assertFalse(VisionFindings.holdsAScore("FICO 8"));
        assertFalse(VisionFindings.holdsAScore("299"));
        assertFalse(VisionFindings.holdsAScore("851"));
        assertFalse(VisionFindings.holdsAScore("7421"), "four digits are no score");
        assertFalse(VisionFindings.holdsAScore("2026"));
    }

    @Test
    void theFinalCheckReadsNoScoreAsNoHit() {
        assertNull(VisionFindings.decideModelBox(EntityType.CREDIT_SCORE, MODEL_BOX, authorisation("FICO", "8"), false,
                TODAY, false, item("FICO 8", "Model")), "neither reader holds a score: no hit");
    }

    @Test
    void theFinalCheckStillSeesAReadableScore() {
        BoundingBox scoreBox = BoundingBox.of(0.230, 0.319, 0.030, 0.013);
        VisionPageResult.Item score = new VisionPageResult.Item(Kind.CREDIT_SCORE, scoreBox, false, "712", "Credit Score");
        assertNotNull(VisionFindings.decideModelBox(EntityType.CREDIT_SCORE, scoreBox, authorisation("FICO", "8"), false,
                TODAY, false, score), "a score left readable is still a hit");
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item) {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(),
                EnumSet.of(EntityType.CREDIT_SCORE, EntityType.SSN, EntityType.DATE_OF_BIRTH), 0.8,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy, page, false, TODAY);
    }

    /** A read page built row by row: top, height, then word, left, word, left, … */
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
