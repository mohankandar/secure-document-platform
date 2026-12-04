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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The v6 leak of the benchmark of 4 Dec (B 03:44; v6-16 credit authorisation): a vision credit score covered with the
 * model's own box, which stood half a row high, so the cover took only the top of the score's characters and the
 * delivered copy still read it. A covered vision item now covers the whole of each value word (a word with a digit)
 * it was decided on: the words whose centre lies in its box. The box only grows, never shrinks or moves; an item for a
 * person keeps the model's box. Made-up values.
 */
class VisionCoverValueWordsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    /** v6-16's model box; widened (0.004 each side) it runs from 0.313 to 0.336, the score from 0.331 to 0.339. */
    private static final BoundingBox HIGH_BOX = BoundingBox.of(0.210, 0.317, 0.040, 0.015);

    /** The credit authorisation's rows as OCR read them: no "Credit Score" label read, the score alone. */
    private static PageText authorisation() {
        return new Page()
                .row(0.300, 0.010, "Bureau", 0.084, "TransUnion", 0.223)
                .row(0.331, 0.008, "742", 0.225)
                .row(0.350, 0.012, "Decision", 0.084, "Approved", 0.229)
                .build();
    }

    @Test
    void aCoveredScoreBoxedHalfARowHighCoversTheWholeScore() {
        List<Candidate> found = vision(authorisation(),
                new VisionPageResult.Item(Kind.CREDIT_SCORE, HIGH_BOX, false, "742", "Credit Score"));
        assertEquals(1, found.size());
        Candidate score = found.get(0);
        assertNull(score.placement().reason(), "covered on the model's own label (0184)");
        BoundingBox cover = score.location().boundingBox();
        assertTrue(cover.top() <= 0.331 + 1e-9 && cover.top() + cover.height() >= 0.339 - 1e-9,
                "the cover reaches over the score's whole height: " + cover);
        assertTrue(cover.left() <= 0.225 + 1e-9 && cover.left() + cover.width() >= 0.225 + 3 * 0.0075 - 1e-9,
                "and its whole width: " + cover);
        assertTrue(cover.top() <= 0.313 + 1e-9, "never shrunk: the model's box stays inside the cover");
    }

    @Test
    void aWordWithoutADigitIsNeverAddedToTheCover() {
        // "TransUnion" (0.300 to 0.310) has its centre outside the box; a word with no digit is no value either way.
        Candidate score = vision(authorisation(),
                new VisionPageResult.Item(Kind.CREDIT_SCORE, HIGH_BOX, false, "742", "Credit Score")).get(0);
        assertTrue(score.location().boundingBox().top() >= 0.300 + 0.010 - 0.0035,
                "the cover does not grow up over the bureau row: " + score.location().boundingBox());
    }

    @Test
    void aBoxThatAlreadyHoldsTheValueIsUnchanged() {
        BoundingBox around = BoundingBox.of(0.215, 0.325, 0.045, 0.020);
        Candidate score = vision(authorisation(),
                new VisionPageResult.Item(Kind.CREDIT_SCORE, around, false, "742", "Credit Score")).get(0);
        BoundingBox before = vision(authorisation(),
                new VisionPageResult.Item(Kind.CREDIT_SCORE, around, false, null, null)).get(0).location().boundingBox();
        assertEquals(before, score.location().boundingBox(), "the value already inside: the box as before");
    }

    @Test
    void anItemForAPersonKeepsTheModelsBox() {
        // No characters and no label words from the model: the page shows no label, so a person decides.
        Candidate held = vision(authorisation(),
                new VisionPageResult.Item(Kind.CREDIT_SCORE, HIGH_BOX, false, null, null)).get(0);
        assertEquals("LABEL_NOT_RECOGNISED", held.placement().reason());
        BoundingBox box = held.location().boundingBox();
        assertTrue(box.top() + box.height() < 0.339, "unchanged for a person: " + box);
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
