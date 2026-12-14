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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The v6 leak of the benchmark of 4 Dec (B 03:44; v6-16 credit authorisation): a vision credit score covered with the
 * model's own box, which stood half a row high, so the cover took only the top of the score's characters and the
 * delivered copy still read it. A covered vision item now covers the whole of each value word (a word with a digit)
 * it was decided on: the words whose centre lies in its box. The box only grows, never shrinks or moves; an item for a
 * person keeps the model's box. Made-up values.
 */
class Task0198CoverWholeValueTest {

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
        // No characters and no label words from the model: a person decides (with 0199's widening the box stops short of
        // the score's row, so the reason is CHARACTERS_UNSURE; before 0199, LABEL_NOT_RECOGNISED). Either way not covered.
        Candidate held = vision(authorisation(),
                new VisionPageResult.Item(Kind.CREDIT_SCORE, HIGH_BOX, false, null, null)).get(0);
        assertNotNull(held.placement().reason(), "for a person");
        BoundingBox box = held.location().boundingBox();
        assertTrue(box.top() + box.height() < 0.339, "unchanged for a person: " + box);
    }

    @Test
    void aNumberReadInTwoPiecesIsCoveredWhole() {
        // OCR read the account number in two pieces; the model's box takes in the first, the model read all nine digits.
        // (0195 moves the box onto the model's characters on its own row; the cover keeps the whole run.)
        PageText page = new Page().row(0.400, 0.012, "Account", 0.084, "#:", 0.140, "12345678", 0.225, "9", 0.300).build();
        BoundingBox box = BoundingBox.of(0.226, 0.400, 0.058, 0.012);
        Candidate account = vision(page, new VisionPageResult.Item(Kind.BANK_ACCOUNT, box, false, "123456789", "Account #:"),
                EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER)).get(0);
        assertNull(account.placement().reason(), "covered under its own label");
        BoundingBox cover = account.location().boundingBox();
        assertTrue(cover.left() + cover.width() >= 0.300 + 0.0075 - 1e-9, "the last piece is covered: " + cover);
    }

    /** The model's characters a row below the covered box, within one box height (part 2 of 0198). */
    private static final PageText NEXT_ROW = new Page()
            .row(0.300, 0.010, "Score", 0.084, "742", 0.225)
            .row(0.318, 0.010, "7421", 0.225).build();
    private static final BoundingBox SCORE_BOX = BoundingBox.of(0.221, 0.296, 0.040, 0.016);

    @Test
    void theModelsOwnCharactersOnTheNextRowAreCoveredToo() {
        BoundingBox cover = VisionFindings.coverWholeValue(SCORE_BOX, NEXT_ROW,
                new VisionPageResult.Item(Kind.CREDIT_SCORE, SCORE_BOX, false, "7421", "Score"));
        assertTrue(cover.top() + cover.height() >= 0.328 - 1e-9, "grown over the next row's characters: " + cover);
        assertTrue(cover.top() <= SCORE_BOX.top() && cover.left() <= SCORE_BOX.left(), "never shrunk: " + cover);
    }

    @Test
    void theModelsCharactersTwiceOrTooShortAddNothing() {
        PageText twice = new Page()
                .row(0.300, 0.010, "Score", 0.084, "742", 0.225)
                .row(0.318, 0.010, "7421", 0.225)
                .row(0.284, 0.010, "7421", 0.225).build();
        assertEquals(SCORE_BOX, VisionFindings.coverWholeValue(SCORE_BOX, twice,
                new VisionPageResult.Item(Kind.CREDIT_SCORE, SCORE_BOX, false, "7421", "Score")), "two places: as it was");
        PageText shortOne = new Page().row(0.300, 0.010, "Score", 0.084, "742", 0.225).row(0.318, 0.010, "74", 0.225).build();
        assertEquals(SCORE_BOX, VisionFindings.coverWholeValue(SCORE_BOX, shortOne,
                new VisionPageResult.Item(Kind.CREDIT_SCORE, SCORE_BOX, false, "74", "Score")), "two characters: as it was");
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item) {
        return vision(page, item, EnumSet.of(EntityType.CREDIT_SCORE, EntityType.SSN, EntityType.DATE_OF_BIRTH));
    }

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item, EnumSet<EntityType> kinds) {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(), kinds, 0.8,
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
