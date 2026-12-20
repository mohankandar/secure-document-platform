package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A household form's member rows on a striped scan: the vision model read a member's social security number, valid and
 * under its label, while OCR read one of its digits as another mark ("$" for 9, "S" for 5) and the stripes into the
 * label's first word, so the page's label does not bind. The box's words fail the
 * shape only by those marks: the same value, read worse by one reader. With the switch on it goes to a person on the
 * model's box instead of being dropped. Made-up values.
 */
class LookAlikeDigitsToPersonTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    private static final BoundingBox ON_THE_VALUE = BoundingBox.of(0.448, 0.296, 0.09, 0.02);

    @BeforeEach
    void startOff() {
        VisionFindings.lookAlikeDigitsToPerson(false);
    }

    @AfterEach
    void backToDefault() {
        VisionFindings.lookAlikeDigitsToPerson(Boolean.parseBoolean(DetectionSettings.LOOK_ALIKE_DIGITS_TO_PERSON_DEFAULT));
    }

    /** The member's rows; {@code valueRead} is the number as OCR read it, right of its label. */
    private static PageText member(String valueRead) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        Object[][] words = {{"Member", 0.100, 0.220}, {"name", 0.160, 0.220}, {"Jordan", 0.450, 0.220},
                {"Example", 0.500, 0.220}, {"Mobile", 0.100, 0.260}, {"(555)", 0.450, 0.260}, {"010-0199", 0.490, 0.260},
                {"—_——sociat", 0.100, 0.300}, {"Security", 0.190, 0.300}, {"Number", 0.260, 0.300}, {valueRead, 0.450, 0.300}};
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            String word = (String) w[0];
            text.append(word);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], 0.0075 * word.length(), 0.012,
                    word.equals(valueRead) ? 0.6 : 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    private static Optional<Candidate> number(PageText page, String modelRead) {
        return number(page, modelRead, EnumSet.of(EntityType.SSN, EntityType.ITIN));
    }

    private static Optional<Candidate> number(PageText page, String modelRead, EnumSet<EntityType> on) {
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(), on, 0.8, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.SSN, ON_THE_VALUE, false, modelRead,
                "Social Security Number");
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy, page,
                false, TODAY);
        return found.stream().filter(c -> c.type() == EntityType.SSN || c.type() == EntityType.ITIN).findFirst();
    }

    @Test
    void switchedOffAValueOcrReadWithAMarkForADigitIsDroppedAsBefore() {
        assertTrue(number(member("$87-65-4320"), "587-65-4320").isEmpty());
    }

    @Test
    void aValueOcrReadWithAMarkForADigitGoesToAPersonOnTheModelsBox() {
        VisionFindings.lookAlikeDigitsToPerson(true);
        Candidate c = number(member("$87-65-4320"), "587-65-4320").orElseThrow(() -> new AssertionError("dropped"));
        assertEquals("CHARACTERS_UNSURE", c.placement().reason());
        BoundingBox b = c.location().boundingBox();
        assertTrue(b.left() <= 0.450 && b.left() + b.width() >= 0.450 + 0.0075 * 11, "the box covers the value: " + b);
    }

    @Test
    void aLetterReadForADigitAlsoGoesToAPerson() {
        VisionFindings.lookAlikeDigitsToPerson(true);
        Candidate c = number(member("587-6S-4320"), "587-65-4320").orElseThrow(() -> new AssertionError("dropped"));
        assertTrue(c.placement().reason() != null, "a person decides");
    }

    @Test
    void aNumberInTheTaxpayerRangeUnderTheSameLabelAlsoGoesToAPerson() {
        VisionFindings.lookAlikeDigitsToPerson(true);
        Candidate c = number(member("$87-65-4320"), "987-65-4320").orElseThrow(() -> new AssertionError("dropped"));
        assertTrue(c.placement().reason() != null, "a person decides");
        assertEquals(EntityType.ITIN, c.type(), "with the taxpayer kind on, held as it");
    }

    @Test
    void aNumberInTheTaxpayerRangeWithThatKindOffStillGoesToAPerson() {
        VisionFindings.lookAlikeDigitsToPerson(true);
        Candidate c = number(member("$87-65-4320"), "987-65-4320", EnumSet.of(EntityType.SSN))
                .orElseThrow(() -> new AssertionError("no finding: the kind is as unsure as the digit"));
        assertEquals(EntityType.SSN, c.type());
        assertTrue(c.placement().reason() != null, "a person decides");
    }

    @Test
    void aBoxOnAnotherValueIsStillDropped() {
        VisionFindings.lookAlikeDigitsToPerson(true);
        assertTrue(number(member("$23-45-6789"), "587-65-4320").isEmpty(), "a digit read as another digit is another value");
    }

    @Test
    void aMarkInASeparatorsPlaceIsStillDropped() {
        VisionFindings.lookAlikeDigitsToPerson(true);
        assertTrue(number(member("$87.65-4320"), "587-65-4320").isEmpty(), "the separators must stand as the model read them");
    }

    @Test
    void aBoxOnWordsWithNoDigitIsNotTakenAsALookAlike() {
        VisionFindings.lookAlikeDigitsToPerson(true);
        assertTrue(!VisionFindings.lookAlikeDigits(EntityType.SSN, member("N/A"), ON_THE_VALUE,
                new VisionPageResult.Item(Kind.SSN, ON_THE_VALUE, false, "587-65-4320", "Social Security Number"),
                TODAY, OwnLabelRule.LastFour.detect(false)));
    }
}
