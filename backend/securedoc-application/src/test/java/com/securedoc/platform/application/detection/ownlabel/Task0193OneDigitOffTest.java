package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0193 item 3 (final benchmark, design chat 3 Dec 23:48). A1: under its own SSN label, a 3-2-4 SSN that OCR read
 * with one digit added or missing (v6b-12, v6-26, v6d-06, real-24: SHAPE_NOT_VALID to a person) is covered at its place as
 * read. A2: under its own label with a valid or strong shape, unsure characters no longer send it to a person. Account
 * (answer A): an account has at least 5 digits; four digits alone are a last four, dropped. Made-up values.
 */
class Task0193OneDigitOffTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    /** One row: label word(s), then the value; {@code confidence} is the value's word confidence. */
    private static PageWords row(String label, String value, double confidence) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double left = 0.10;
        for (String w : label.split(" ")) {
            int start = text.length();
            text.append(w).append(' ');
            spans.add(new TextSpan(start, start + w.length(), left, 0.30, 0.04, 0.012, 0.96));
            left += 0.05;
        }
        int start = text.length();
        text.append(value);
        spans.add(new TextSpan(start, text.length(), left + 0.02, 0.30, 0.10, 0.012, confidence));
        return PageWords.fromPageText(new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9));
    }

    private static Outcome proposal(EntityType kind, String label, String value, double confidence) {
        PageWords page = row(label, value, confidence);
        int start = page.text().length() - value.length();
        return OwnLabelRule.evaluateProposal(kind, page, ValuePlace.ofText(start, page.text().length()), TODAY);
    }

    @Test
    void a1AnSsnOneDigitOffUnderItsOwnLabelIsCovered() {
        for (String v : List.of("412-551-7531", "41-55-7531", "412-5-7531", "412-55-753", "412-55-75310", "4120-55-7531")) {
            Outcome o = proposal(EntityType.SSN, "SSN", v, 0.9);
            assertTrue(o.covers(), v + " " + o);
            assertEquals("SSN", o.labelWords());
        }
        assertTrue(OwnLabelRule.evaluate(EntityType.SSN, row("Social Security No.", "412-551-7531", 0.9),
                ValuePlace.ofText(20, 32), TODAY).covers());
    }

    @Test
    void a1NeverForTwoDigitsOffAnItinADateOrAnotherLabel() {
        // Two groups off, or two digits off in one group: still a person (SHAPE_NOT_VALID).
        // (Nine digits in other groups, "41-551-7531", were a valid shape before 0193: covered under the label.)
        assertEquals(ReasonCode.SHAPE_NOT_VALID, proposal(EntityType.SSN, "SSN", "41-551-753", 0.9).reason());
        assertEquals(ReasonCode.SHAPE_NOT_VALID, proposal(EntityType.SSN, "SSN", "412-55-75", 0.9).reason());
        // 9xx is an ITIN, never an SSN.
        assertFalse(proposal(EntityType.SSN, "SSN", "912-551-7531", 0.9).covers());
        // A date written 2-2-4 is no SSN missing a digit.
        assertFalse(proposal(EntityType.SSN, "SSN", "12-25-2026", 0.9).covers());
        // Under another kind's label, or none: never covered by A1.
        assertFalse(proposal(EntityType.SSN, "Ref:", "412-551-7531", 0.9).covers());
        assertFalse(proposal(EntityType.SSN, "Memo:", "412-551-7531", 0.9).covers());
        assertFalse(OwnLabelRule.ssnOneDigitOff("412-55-7531"), "a whole SSN is not one digit off");
    }

    @Test
    void a2UnsureCharactersUnderTheOwnLabelWithAValidShapeAreCovered() {
        assertTrue(proposal(EntityType.SSN, "SSN", "412-55-7531", 0.31).covers());
        assertTrue(proposal(EntityType.DATE_OF_BIRTH, "Date of Birth", "07/05/1958", 0.31).covers());
        // Unsure characters with no label: still a person, never covered.
        assertFalse(proposal(EntityType.SSN, "Memo:", "412-55-7531", 0.31).covers());
        // Unsure characters with no valid shape under the own label: still a person.
        assertEquals(ReasonCode.SHAPE_NOT_VALID, proposal(EntityType.DATE_OF_BIRTH, "Date of Birth", "07/05/2958",
                0.31).reason());
    }

    @Test
    void anAccountNeedsFiveDigitsFourAloneAreALastFour() {
        assertTrue(proposal(EntityType.BANK_ACCOUNT_NUMBER, "Checking", "5205", 0.30).dropped(), "v6-26, stars lost");
        assertTrue(proposal(EntityType.BANK_ACCOUNT_NUMBER, "Account", "5205", 0.95).dropped());
        assertEquals(ValueShape.MASKED, OwnLabelRule.shapeOf(EntityType.BANK_ACCOUNT_NUMBER, "5205", TODAY));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.BANK_ACCOUNT_NUMBER, "52057", TODAY));
        assertTrue(proposal(EntityType.BANK_ACCOUNT_NUMBER, "Account", "4410098765", 0.95).covers());
    }
}
