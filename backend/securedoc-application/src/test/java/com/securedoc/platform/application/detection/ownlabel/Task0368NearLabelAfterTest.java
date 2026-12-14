package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0368 (design chat 13 Dec 17:45/18:45; b1 rerun 215952, ts1w-02's points contract): a date of birth under its own
 * "Date of Birth" in the table cell above was dropped, because "Mobile", the header of the next column (far right on the
 * value's row, its phone below it), was read as a label after the value. Behind {@code near-label-after}, a label after
 * the value counts only when it starts near it. And every drop names its reason. Word places from the page's trace;
 * made-up values.
 */
class Task0368NearLabelAfterTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final String DOB = "03/21/1958";

    @AfterEach
    void reset() {
        OwnLabelRule.nearLabelAfter(false);
    }

    /** The points contract's two columns: "Date of Birth" over the date; "Mobile" over the phone, on the date's row. */
    private static PageText twoColumns() {
        return new Page()
                .line().word("Date", 0.1021, 0.3003, 0.0315, 0.0117).word("of", 0.1358, 0.3013, 0.0187, 0.0113)
                .word("Birth", 0.1550, 0.3018, 0.0395, 0.0119)
                .line().word("Mobile", 0.5830, 0.3145, 0.0471, 0.0134)
                .line().word(DOB, 0.1011, 0.3193, 0.0915, 0.0155)
                .line().word("(208)", 0.5830, 0.3323, 0.0462, 0.0166).word("555-0187", 0.6339, 0.3338, 0.0750, 0.0162)
                .build();
    }

    private static Outcome dob(PageText page) {
        int start = page.text().indexOf(DOB);
        return OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page),
                ValuePlace.ofText(start, start + DOB.length()), TODAY);
    }

    @Test
    void theNextColumnsHeaderFarRightIsNoLabelOfTheValueSoItsOwnLabelAboveCovers() {
        Outcome off = dob(twoColumns());
        assertTrue(off.dropped(), "switch off: dropped as today, " + off);
        assertEquals(DropReason.OTHER_LABEL, off.dropReason(), "and now it says why");
        OwnLabelRule.nearLabelAfter(true);
        Outcome on = dob(twoColumns());
        assertTrue(on.covers(), "switch on: " + on);
        assertEquals("Date of Birth", on.labelWords());
    }

    @Test
    void aLabelRightAfterTheValueStillCounts() {
        // "01/02/1980 DOB": the label one space after the value is its own, with the switch on as off.
        String value = "07/14/1961";
        PageText page = new Page().line().word(value, 0.10, 0.30, 0.09, 0.015).word("DOB", 0.195, 0.30, 0.03, 0.015)
                .build();
        int start = page.text().indexOf(value);
        for (boolean on : new boolean[] {false, true}) {
            OwnLabelRule.nearLabelAfter(on);
            Outcome o = OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page),
                    ValuePlace.ofText(start, start + value.length()), TODAY);
            assertTrue(o.covers(), "switch " + on + ": " + o);
        }
    }

    @Test
    void theValuesOwnLabelFarRightStillCovers() {
        // C's second look (18:57): a right-aligned row, "447100982231 ...... Account Number" 5 heights to the right.
        // A weak shape with only that label: covered with the switch off and on (the far rule ignores only another
        // kind's label there).
        String value = "447100982231";
        PageText page = new Page().line().word(value, 0.10, 0.30, 0.11, 0.015)
                .word("Account", 0.285, 0.30, 0.06, 0.015).word("Number", 0.35, 0.30, 0.06, 0.015).build();
        int start = page.text().indexOf(value);
        PageWords words = PageWords.fromPageText(page);
        assertTrue(OwnLabelRule.farRight(words.words().get(0), words.words().get(1)), "the label starts 5 heights away");
        for (boolean on : new boolean[] {false, true}) {
            OwnLabelRule.nearLabelAfter(on);
            Outcome o = OwnLabelRule.evaluate(EntityType.BANK_ACCOUNT_NUMBER, words,
                    ValuePlace.ofText(start, start + value.length()), TODAY);
            assertTrue(o.covers(), "switch " + on + ": " + o);
            assertEquals("Account Number", o.labelWords());
        }
    }

    @Test
    void farRightIsMeasuredInTheValuesHeights() {
        PageWords words = PageWords.fromPageText(new Page().line().word("12345", 0.10, 0.30, 0.05, 0.02)
                .word("near", 0.20, 0.30, 0.04, 0.02).word("far", 0.40, 0.30, 0.03, 0.02).build());
        PageWord value = words.words().get(0);
        assertTrue(!OwnLabelRule.farRight(value, words.words().get(1)), "0.05 past it: 2.5 heights, near");
        assertTrue(OwnLabelRule.farRight(value, words.words().get(2)), "0.25 past it: 12.5 heights, far");
    }

    @Test
    void everyDropNamesItsReason() {
        // A masked value, no label, another label, not this kind: each drop carries its reason.
        assertEquals(DropReason.MASKED, OwnLabelRule.decide(new Evidence(null, ValueShape.MASKED, null, false)).dropReason());
        Outcome noLabel = OwnLabelRule.decide(new Evidence(null, ValueShape.VALID, null, false));
        assertEquals(DropReason.NO_LABEL, noLabel.dropReason());
        PageText page = new Page().line().word("Reference", 0.10, 0.30, 0.08, 0.015).word("ABCDEFGH", 0.20, 0.30, 0.09, 0.015)
                .build();
        int start = page.text().indexOf("ABCDEFGH");
        Outcome notKind = OwnLabelRule.evaluate(EntityType.SSN, PageWords.fromPageText(page),
                ValuePlace.ofText(start, start + 8), TODAY);
        assertTrue(notKind.dropped(), notKind.toString());
        assertNotNull(notKind.dropReason());
    }

    /** Lines of words with their boxes (page fractions), OCR-read. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page line() {
            if (!text.isEmpty()) text.append('\n');
            return this;
        }

        Page word(String word, double left, double top, double width, double height) {
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, height, 0.95));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
        }
    }
}
