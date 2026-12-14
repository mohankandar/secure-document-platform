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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0356 (design chat 13 Dec 15:00, batch 1): a passport or ID card prints a date as "19 10 1949". With the switch
 * off it is no date, so its own label "Date of birth" on the line above proves nothing and the proposal is dropped
 * (OTHER_LABEL: the case's leak). With it on it is a date: the birth label covers it, and a date under another label
 * (expiry) stays visible. Made-up values and a general layout, never a test set's page.
 */
class Task0356SpacedDateTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    @AfterEach
    void switchOff() {
        OwnLabelRule.spacedDates(false);
    }

    /** A passport's field column: each label with its value on the line below. */
    private static PageText passport() {
        String[][] rows = {{"0.266", "Nationality"}, {"0.279", "MEX"}, {"0.296", "Date of birth"}, {"0.309", "19 10 1949"},
                {"0.326", "Sex"}, {"0.339", "F"}, {"0.356", "Date of expiry"}, {"0.369", "05 03 2031"}};
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (String[] row : rows) {
            double x = 0.35;
            for (String w : row[1].split(" ")) {
                if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
                int start = text.length();
                text.append(w);
                double width = 0.008 * w.length();
                spans.add(new TextSpan(start, text.length(), x, Double.parseDouble(row[0]), width, 0.012, 0.95));
                x += width + 0.006;
            }
            text.append('\n');
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
    }

    private static ValuePlace at(PageText page, String value) {
        int from = page.text().indexOf(value);
        return ValuePlace.ofText(from, from + value.length());
    }

    @Test
    void offASpacedDateIsNoDateAndTheBirthDateIsDroppedAsBefore() {
        assertNull(OwnLabelRule.date("19 10 1949"));
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "19 10 1949", TODAY));
        PageText page = passport();
        assertFalse(OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page), at(page, "19 10 1949"),
                TODAY).covers());
    }

    @Test
    void onASpacedDateIsReadDayOrMonthFirst() {
        OwnLabelRule.spacedDates(true);
        assertEquals(LocalDate.of(1949, 10, 19), OwnLabelRule.date("19 10 1949"));
        assertEquals(LocalDate.of(1949, 10, 19), OwnLabelRule.date("10 19 1949"));
        // both could be: read as numeric dates are (month first, then day first); either way it is a date
        assertEquals(LocalDate.of(1985, 9, 3), OwnLabelRule.date("09 03 1985"));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "19 10 1949", TODAY));
    }

    @Test
    void onNothingElseBecomesADate() {
        OwnLabelRule.spacedDates(true);
        assertNull(OwnLabelRule.date("123 45 6789"), "an SSN's 3-2-4 is never a date");
        // C's second look (15:47): a 2-2-4 number with no plausible year stays no date (an SSN missing a digit, an ID).
        assertNull(OwnLabelRule.date("01 23 4567"), "year 4567");
        assertNull(OwnLabelRule.date("12 05 1899"), "before 1900");
        assertEquals(LocalDate.of(1900, 12, 5), OwnLabelRule.date("12 05 1900"), "1900 is the first year (month first, as before)");
        assertNull(OwnLabelRule.date("19 10 49"), "a two-digit year with spaces is not read");
        assertNull(OwnLabelRule.date("31 31 1949"));
        assertNull(OwnLabelRule.date("1 2 3 1949"));
        assertNull(OwnLabelRule.date("19  10 1949x"));
    }

    @Test
    void onTheBirthLabelCoversItsDateAndTheExpiryDateStaysVisible() {
        OwnLabelRule.spacedDates(true);
        PageText page = passport();
        PageWords words = PageWords.fromPageText(page);
        assertTrue(OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, words, at(page, "19 10 1949"), TODAY).covers());
        assertFalse(OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, words, at(page, "05 03 2031"), TODAY).covers(),
                "a date in the future under another label is no date of birth");
    }
}
