package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0204 (C's R3 from 0201; v6d-12 W-2): the model listed box 15, the employer's state ID number ("15 State ID",
 * "CO" plus eight digits), as a driver's licence; the final check held it for a person and, accepted as proposed, it
 * covered the employer's number. On a page that names itself Form W-2, "State ID" is a rule-out label for a licence,
 * in detection and the final check; any other kind on that row goes its usual way. Made-up values.
 */
class Task0204StateIdOnFormW2Test {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    /** The model's box on box 15's value (it takes in "ID" before it and "16 State" after it, as in v6d-12). */
    private static final BoundingBox BOX = BoundingBox.of(0.160, 0.600, 0.180, 0.014);

    private static PageText w2() {
        return new Page()
                .row(0.050, 0.014, "Form", 0.080, "W-2", 0.120, "Wage", 0.160, "and", 0.200, "Tax", 0.230, "Statement", 0.260)
                .row(0.100, 0.014, "a", 0.080, "Employee's", 0.095, "social", 0.180, "security", 0.230, "number", 0.290)
                .row(0.600, 0.014, "15", 0.080, "State", 0.100, "ID", 0.150, "CO", 0.175, "48213377", 0.200, "16", 0.290,
                        "State", 0.310, "wages", 0.360)
                .build();
    }

    private static VisionPageResult.Item licence(String label) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, BOX, false, "CO 48213377", label);
    }

    @Test
    void boxFifteenOfAW2IsNoLicence() {
        assertTrue(VisionFindings.stateIdOnFormW2(EntityType.DRIVERS_LICENSE_NUMBER, BOX, w2(), false,
                licence("15 State ID")), "the model's label with the box number");
        assertTrue(VisionFindings.stateIdOnFormW2(EntityType.DRIVERS_LICENSE_NUMBER, BOX, w2(), false,
                licence("Employer's state ID number")), "the label in full");
        assertTrue(VisionFindings.stateIdOnFormW2(EntityType.DRIVERS_LICENSE_NUMBER, BOX, w2(), false,
                licence(null)), "no label from the model: the page's own \"State ID\" left of the box");
    }

    @Test
    void theFinalCheckReadsItAsNoHitAndDetectionDropsIt() {
        assertNull(VisionFindings.decideModelBox(EntityType.DRIVERS_LICENSE_NUMBER, BOX, w2(), false, TODAY, false,
                licence("State ID")), "the final check: no hit");
        assertNull(VisionFindings.decide(EntityType.DRIVERS_LICENSE_NUMBER, BOX, w2(), false, TODAY,
                com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.LastFour.OFF, licence("State ID")),
                "detection: dropped");
    }

    @Test
    void onlyTheLicenceKind() {
        // An SSN, an account or any other kind on that row goes its usual way.
        for (EntityType other : List.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER, EntityType.PASSPORT_NUMBER)) {
            assertFalse(VisionFindings.stateIdOnFormW2(other, BOX, w2(), false, licence("15 State ID")), other.name());
        }
        assertFalse(VisionFindings.stateIdOnFormW2(EntityType.DRIVERS_LICENSE_NUMBER, BOX, w2(), true,
                licence("15 State ID")), "never on a check line");
    }

    @Test
    void notOnAPageThatIsNoW2() {
        PageText application = new Page()
                .row(0.050, 0.014, "Loan", 0.080, "Application", 0.130)
                .row(0.600, 0.014, "15", 0.080, "State", 0.100, "ID", 0.150, "CO", 0.175, "48213377", 0.200)
                .build();
        assertFalse(VisionFindings.stateIdOnFormW2(EntityType.DRIVERS_LICENSE_NUMBER, BOX, application, false,
                licence("State ID")), "a state ID card's number elsewhere is still a licence-like ID");
    }

    @Test
    void aW2LicenceUnderItsOwnLabelIsStillHeld() {
        PageText page = new Page()
                .row(0.050, 0.014, "Form", 0.080, "W-2", 0.120)
                .row(0.600, 0.014, "Driver's", 0.080, "License", 0.115, "CO", 0.175, "48213377", 0.200)
                .build();
        VisionPageResult.Item item = licence("Driver's License");
        assertFalse(VisionFindings.stateIdOnFormW2(EntityType.DRIVERS_LICENSE_NUMBER, BOX, page, false, item));
        assertNotNull(VisionFindings.decideModelBox(EntityType.DRIVERS_LICENSE_NUMBER, BOX, page, false, TODAY, false,
                item), "a readable licence under its own label is still a hit");
        assertFalse(VisionFindings.stateIdOnFormW2(EntityType.DRIVERS_LICENSE_NUMBER, BOX, page, false,
                licence("State ID card number")), "a model label that is not box 15's");
    }

    // --------------------------------------------------------------------------------------------------- helpers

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
