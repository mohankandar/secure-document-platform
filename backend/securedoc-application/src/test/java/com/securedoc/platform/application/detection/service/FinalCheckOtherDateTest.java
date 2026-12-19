package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The final check's picture date of birth whose date the page's own label gives another meaning (a two-column form:
 * "Wire date" over the date in the right column) is let go; a birth label, no label at all, or no date in the box keeps
 * it held. Made-up names and dates.
 */
class FinalCheckOtherDateTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    /** One word placed at (left, top). */
    private record W(String text, double left, double top) { }

    private static PageText page(W... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double lastTop = -1;
        for (W w : words) {
            if (text.length() > 0) text.append(Math.abs(w.top() - lastTop) > 0.004 ? '\n' : ' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), 0.0075 * w.text().length(), 0.008, 0.96));
            lastTop = w.top();
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
    }

    /** The two-column form: the left column's name, the right column's labelled date under {@code label}. */
    private static PageText form(String... label) {
        List<W> words = new ArrayList<>();
        words.add(new W("Beneficiary", 0.094, 0.159));
        double left = 0.553;
        for (String l : label) {
            words.add(new W(l, left, 0.163));
            left += 0.0075 * l.length() + 0.008;
        }
        words.add(new W("a", 0.543, 0.175));
        words.add(new W("Jane", 0.098, 0.182));
        words.add(new W("Doe", 0.14, 0.182));
        words.add(new W("3/14/79", 0.555, 0.183));
        return page(words.toArray(W[]::new));
    }

    /** The picture reader's box over the date, with the stray mark above it. */
    private static final BoundingBox BOX = BoundingBox.of(0.543, 0.174, 0.095, 0.025);

    @BeforeEach
    void on() {
        VisionFindings.finalCheckOtherDate(true);
    }

    /** Afterwards the switch is back at the app's default. */
    @AfterEach
    void backToDefault() {
        VisionFindings.finalCheckOtherDate(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_OTHER_DATE_DEFAULT));
    }

    @Test
    void aDateUnderAWireDateLabelIsNoDateOfBirth() {
        assertTrue(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH, BOX, form("Wire", "date"), TODAY));
    }

    @Test
    void offItIsHeldAsBefore() {
        VisionFindings.finalCheckOtherDate(false);
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH, BOX, form("Wire", "date"), TODAY));
    }

    @Test
    void aBirthLabelKeepsItHeld() {
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH, BOX,
                form("Date", "of", "birth"), TODAY));
    }

    @Test
    void noLabelAtAllKeepsItHeld() {
        PageText page = page(new W("Jane", 0.098, 0.182), new W("Doe", 0.14, 0.182), new W("3/14/79", 0.555, 0.183));
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH, BOX, page, TODAY));
    }

    @Test
    void aBoxWithNoDateInItsWordsOrAnotherKindKeepsItHeld() {
        PageText page = form("Wire", "date");
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH,
                BoundingBox.of(0.09, 0.178, 0.1, 0.015), page, TODAY));
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.SSN, BOX, page, TODAY));
    }

    @Test
    void aSecondDateInTheBoxUnderABirthLabelKeepsItHeld() {
        PageText page = page(new W("Wire", 0.553, 0.163), new W("date", 0.59, 0.163), new W("Date", 0.66, 0.163),
                new W("of", 0.70, 0.163), new W("birth", 0.72, 0.163), new W("3/14/79", 0.555, 0.183),
                new W("5/2/61", 0.66, 0.183));
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH,
                BoundingBox.of(0.54, 0.178, 0.2, 0.015), page, TODAY));
    }

    @Test
    void aDateOfSeveralWordsInTheBoxKeepsItHeld() {
        PageText page = page(new W("Wire", 0.553, 0.163), new W("date", 0.59, 0.163), new W("3/14/79", 0.555, 0.183),
                new W("March", 0.62, 0.183), new W("14,", 0.66, 0.183), new W("1979", 0.69, 0.183));
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH,
                BoundingBox.of(0.54, 0.178, 0.2, 0.015), page, TODAY));
    }

    @Test
    void onlyFaintMarksWithoutADigitAreSetAside() {
        PageText page = new PageText(1, 612, 792, "Wire date\nnn 7 a\n3/14/79", List.of(
                new TextSpan(0, 4, 0.55, 0.163, 0.03, 0.007, 0.96), new TextSpan(5, 9, 0.59, 0.163, 0.03, 0.007, 0.96),
                new TextSpan(10, 12, 0.48, 0.175, 0.05, 0.001, 0.30), new TextSpan(13, 14, 0.50, 0.175, 0.01, 0.001, 0.30),
                new TextSpan(15, 16, 0.54, 0.175, 0.03, 0.005, 0.28), new TextSpan(17, 24, 0.555, 0.183, 0.06, 0.008, 0.95)),
                ExtractionSource.OCR, 0.85);
        PageText clean = VisionFindings.withoutFaintMarks(page);
        // "nn" and "a" are blanked where they stand; the faint "7" (a digit) and every other word stay.
        assertEquals("Wire date\n   7  \n3/14/79", clean.text());
        assertEquals(4, clean.spans().size());
    }

    @Test
    void aBirthLabelReadFaintlyIsStillTheDatesOwn() {
        // "Wire date" over the date; "Date of birth" before it on its row, read faintly. Blanked, only "Wire date" would
        // be left; the birth label is looked for on the page as read, so the date stays held.
        PageText page = new PageText(1, 612, 792, "Wire date\nDate of birth 3/14/79", List.of(
                new TextSpan(0, 4, 0.553, 0.163, 0.029, 0.007, 0.96), new TextSpan(5, 9, 0.59, 0.163, 0.029, 0.007, 0.96),
                new TextSpan(10, 14, 0.43, 0.183, 0.03, 0.008, 0.30), new TextSpan(15, 17, 0.464, 0.183, 0.015, 0.008, 0.30),
                new TextSpan(18, 23, 0.483, 0.183, 0.035, 0.008, 0.30), new TextSpan(24, 31, 0.555, 0.183, 0.059, 0.008, 0.95)),
                ExtractionSource.OCR, 0.85);
        assertFalse(VisionFindings.dateUnderAnotherDatesLabel(EntityType.DATE_OF_BIRTH, BOX, page, TODAY));
    }
}
