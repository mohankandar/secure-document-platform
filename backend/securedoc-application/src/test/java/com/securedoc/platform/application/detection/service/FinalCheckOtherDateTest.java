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

    @AfterEach
    void off() {
        VisionFindings.finalCheckOtherDate(false);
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
}
