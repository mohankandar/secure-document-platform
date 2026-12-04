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
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0194: the final benchmark's over-redaction on the vision path and in the final check. An ID card's issue and
 * expiry dates and its document discriminator are never a licence (0177's rule-outs, ISS, EXP, DD); a value under a
 * rule-out label the model read is no finding where OCR missed the label; a model box a row away from its own
 * characters is decided where they are (v6-19: the SSN last four boxed on the loan number). Leak guards stay: a strong
 * shape under a rule-out label still goes to a person (option B, D3). Made-up values.
 */
class Task0194OverRedactionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v4", "d".repeat(64));
    private static final BoundingBox VALUE_BOX = BoundingBox.of(0.343, 0.301, 0.194, 0.028);

    // ------------------------------------------------------------------------------------------ item 2: dates (fix A)

    @Test
    void aDateWithItsFieldCodeIsADate() {
        assertTrue(VisionFindings.dateWithFieldCode("11/20/20244a"), "the field code glued after the year (v6-19)");
        assertTrue(VisionFindings.dateWithFieldCode("4a 11/20/2024"));
        assertTrue(VisionFindings.dateWithFieldCode("06/09/2024 4aISs"));
        assertTrue(VisionFindings.dateWithFieldCode("EXP 08/10/2032"));
        assertTrue(VisionFindings.dateWithFieldCode("08/10/2032"));
        assertFalse(VisionFindings.dateWithFieldCode("11/20/2024 123456"), "another number beside it");
        assertFalse(VisionFindings.dateWithFieldCode("3286958564"), "no date");
        assertFalse(VisionFindings.dateWithFieldCode("13/45/2024"), "no real date");
        assertFalse(VisionFindings.dateWithFieldCode(null));
    }

    @Test
    void theIssueDateReadWithItsFieldCodeGluedIsNoLicence() {
        // v6-19: OCR missed "ISS"; the box's words read "11/20/20244a"; the model's own label "4a ISS".
        PageText page = new Page().row(0.307, "11/20/20244a", 0.36).build();
        assertTrue(vision(page, item(Kind.GOVERNMENT_ID, VALUE_BOX, "11/20/2024", "4a ISS"), licences()).isEmpty());
        assertTrue(vision(page, item(Kind.GOVERNMENT_ID, VALUE_BOX, null, null), licences()).isEmpty(),
                "also without the model's own words: a date is never a licence");
    }

    @Test
    void theFinalCheckNeverHoldsADateAsALicence() {
        PageText redacted = new Page().row(0.307, "4aISs", 0.30, "06/09/2024", 0.36).build();
        assertNull(VisionFindings.decideModelBox(EntityType.DRIVERS_LICENSE_NUMBER, VALUE_BOX, redacted, false, TODAY),
                "no value left readable");
    }

    /** v6-12's card on the finished copy: the licence and the date of birth covered, the rest readable. */
    private static PageText finishedCard() {
        return new Page()
                .row(0.120, "GA", 0.36, "DRIVER", 0.39, "LICENSE", 0.45)
                .row(0.165, "4d", 0.30, "DLN", 0.32)
                .row(0.185, "3", 0.30, "DOB", 0.32)
                .row(0.205, "BRANDT", 0.36)
                .row(0.303, "4aISs", 0.30, "06/09/2024", 0.36)
                .row(0.325, "4b", 0.30, "EXP", 0.32, "07/22/2032", 0.36)
                .row(0.345, "15", 0.30, "SEX", 0.32, "M", 0.36)
                .row(0.395, "5DD", 0.30, "9718620041", 0.36)
                .build();
    }

    @Test
    void theFinalCheckNeverHoldsTheCardsDatesAndDiscriminatorAsALicence() {
        // v6-12: one final-check licence box over the issue date, the expiry date and the DD (SHAPE_NOT_VALID), which
        // a person accepted and so covered all three.
        BoundingBox tall = BoundingBox.of(0.343, 0.29, 0.2, 0.125);
        assertNull(VisionFindings.decideModelBox(EntityType.DRIVERS_LICENSE_NUMBER, tall, finishedCard(), false, TODAY));
        for (double top : new double[]{0.298, 0.320, 0.390}) {
            assertNull(VisionFindings.decideModelBox(EntityType.DRIVERS_LICENSE_NUMBER,
                    BoundingBox.of(0.343, top, 0.2, 0.024), finishedCard(), false, TODAY), "row at " + top);
        }
    }

    // --------------------------------------------- leak guards: a strong shape under a rule-out label goes to a person

    @Test
    void aStrongShapeUnderTheModelsRuleOutLabelStillGoesToAPerson() {
        // Option B (30 Nov): an issued-range SSN under a business label goes to a person; never dropped.
        PageText page = new Page().row(0.307, "412-55-7531", 0.36).build();
        List<Candidate> ssn = vision(page, item(Kind.SSN, VALUE_BOX, "412-55-7531", "Loan #"), licences());
        assertEquals(1, ssn.size(), "a person decides");
        assertFalse(ssn.get(0).placement().reason() == null, "not covered either");
        // D3: an ABA-valid routing number under another label goes to a person.
        PageText batch = new Page().row(0.307, "032000719", 0.36).build();
        List<Candidate> routing = vision(batch, item(Kind.ROUTING_NUMBER, VALUE_BOX, "032000719", "Batch"),
                policy(EnumSet.of(EntityType.BANK_ROUTING_NUMBER)));
        assertEquals(1, routing.size(), "a person decides");
    }

    // -------------------------------------------------------- item 3: the model's box a row off its characters (fix C)

    /** v6-19's credit authorisation: the SSN last four on one row, the loan number below it. */
    private static PageText authorisation() {
        return new Page()
                .row(0.157, "Social", 0.33, "Security", 0.37, "number", 0.42, "ending", 0.507, "in", 0.552, "6571,",
                        0.569, "authorize", 0.61)
                .row(0.175, "connection", 0.33, "with", 0.395, "Loan", 0.4275, "589262241288.", 0.4617)
                .build();
    }

    @Test
    void theLastFourBoxedOnTheLoanNumberIsDecidedWhereItIs() {
        BoundingBox low = BoundingBox.of(0.547, 0.173, 0.053, 0.011);
        List<Candidate> ssn = vision(authorisation(), item(Kind.SSN, low, "6571", "Social Security number"), licences());
        assertEquals(1, ssn.size());
        BoundingBox at = ssn.get(0).location().boundingBox();
        assertTrue(at.top() + at.height() < 0.175, "moved onto its own row, off the loan number: " + at);
        assertTrue(at.left() <= 0.569 && at.left() + at.width() >= 0.569 + 0.0075 * 4, "around 6571: " + at);
    }

    @Test
    void theBoxStaysWhereTheModelsCharactersAreNotFoundOnce() {
        BoundingBox low = BoundingBox.of(0.547, 0.173, 0.053, 0.011);
        PageText twice = new Page().row(0.157, "6571", 0.55, "6571", 0.58).row(0.175, "Loan", 0.4275).build();
        assertEquals(low.top(), VisionFindings.placedOnOwnCharacters(low, twice,
                item(Kind.SSN, low, "6571", "SSN")).top(), 1e-9, "two places: not moved");
        assertEquals(low.top(), VisionFindings.placedOnOwnCharacters(low, authorisation(),
                item(Kind.SSN, low, "9999", "SSN")).top(), 1e-9, "not on the page: not moved");
        assertEquals(low.top(), VisionFindings.placedOnOwnCharacters(low, authorisation(),
                item(Kind.SSN, low, null, null)).top(), 1e-9, "no characters from the model: not moved");
        BoundingBox far = BoundingBox.of(0.547, 0.60, 0.053, 0.011);
        assertEquals(far.top(), VisionFindings.placedOnOwnCharacters(far, authorisation(),
                item(Kind.SSN, far, "6571", "SSN")).top(), 1e-9, "far from its characters: not moved");
    }

    @Test
    void aBoxThatHoldsWordsIsNeverMoved() {
        BoundingBox onLoan = BoundingBox.of(0.46, 0.172, 0.1, 0.016);
        assertEquals(onLoan.top(), VisionFindings.placedOnOwnCharacters(onLoan, authorisation(),
                item(Kind.SSN, onLoan, "6571", "SSN")).top(), 1e-9);
    }

    /** v6d-16: the final check's account box on the report reference, with the row read: "Ref." claims it, no hit. */
    @Test
    void theFinalCheckHoldsNoAccountUnderAReportReference() {
        PageText page = new Page().row(0.10, "Harborline", 0.1, "Federal", 0.2, "Savings", 0.3, "Bank", 0.4)
                .row(0.2843, "Bureau", 0.38, "Equifax", 0.43, "Report", 0.5118, "Ref.", 0.5594, "9489-686669-36", 0.6508)
                .build();
        BoundingBox box = BoundingBox.of(0.648, 0.280, 0.096, 0.014);
        VisionFindings.Decision d = VisionFindings.decideModelBox(EntityType.BANK_ACCOUNT_NUMBER, box, page, false, TODAY);
        assertNull(d, "decision: " + (d == null ? null : d.reason()));
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static VisionPageResult.Item item(Kind kind, BoundingBox box, String text, String label) {
        return new VisionPageResult.Item(kind, box, false, text, label);
    }

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item, TenantRedactionPolicy policy) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy, page, false, TODAY);
    }

    private static TenantRedactionPolicy licences() {
        return policy(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.BANK_ACCOUNT_NUMBER));
    }

    private static TenantRedactionPolicy policy(Set<EntityType> kinds) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.copyOf(kinds), 0.8, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
    }

    /** A read page built row by row: word, left, word, left, … at the row's top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                double width = i + 3 < wordsAndLefts.length
                        ? Math.min(0.0075 * word.length(), (Double) wordsAndLefts[i + 3] - left - 0.004)
                        : 0.0075 * word.length();
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
