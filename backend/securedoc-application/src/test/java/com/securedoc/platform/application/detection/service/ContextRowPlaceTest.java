package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.settings.DetectionSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * An AI value OCR misread is placed by its context's neighbour line, on the one word of its shape on the next row.
 * Made-up licence pages and values.
 */
class ContextRowPlaceTest {

    private static final String DOB = "07/08/1951";
    private static final String CONTEXT = "4d OLN 123HU4567\n3DOB " + DOB;

    @BeforeEach
    void startOn() {
        ContextRowPlace.on(true);
    }

    @AfterEach
    void backToDefault() {
        ContextRowPlace.on(Boolean.parseBoolean(DetectionSettings.CONTEXT_ROW_PLACEMENT_DEFAULT));
    }

    @Test
    void aMisreadDateIsPlacedOnTheWordOfItsShapeUnderTheContextsLine() {
        PageText page = page("DRIVER LICENSE", "4d OLN 123HU4567", "pon Q12/03/1966", "9 CLASS C");
        int[] at = ContextRowPlace.of(page, DOB, CONTEXT);
        assertNotNull(at);
        assertEquals("Q12/03/1966", page.text().substring(at[0], at[1]));
    }

    @Test
    void aMisreadDateIsPlacedOnTheRowAboveWhenTheContextsLineFollowsIt() {
        PageText page = page("DRIVER LICENSE", "pon 12/03/1966x", "4d OLN 123HU4567");
        int[] at = ContextRowPlace.of(page, DOB, "3DOB " + DOB + "\n4d OLN 123HU4567");
        assertNotNull(at);
        assertEquals("12/03/1966x", page.text().substring(at[0], at[1]));
    }

    @Test
    void aMisreadDateWhoseFirstDigitWasReadAsALetterIsPlaced() {
        PageText page = page("DRIVER LICENSE", "4d OLN 123HU4567", "pon Q2/03/1966", "9 CLASS C");
        int[] at = ContextRowPlace.of(page, DOB, CONTEXT);
        assertNotNull(at);
        assertEquals("Q2/03/1966", page.text().substring(at[0], at[1]));
    }

    @Test
    void aLetterInADigitsPlaceInsideTheWordOrNextToAGluedOnePlacesNothing() {
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "pon 12/O3/1966"), DOB, CONTEXT));
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "pon QQ2/03/1966"), DOB, CONTEXT));
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "pon Q2/03/196x"), DOB, CONTEXT));
    }

    @Test
    void switchedOffNothingIsPlaced() {
        ContextRowPlace.on(false);
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "pon Q12/03/1966"), DOB, CONTEXT));
    }

    @Test
    void twoWordsOfTheShapeOnThatRowPlaceNothing() {
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "12/03/1966 04/11/2031"), DOB, CONTEXT));
    }

    @Test
    void aNeighbourLineNotOnThePagePlacesNothing() {
        assertNull(ContextRowPlace.of(page("4d OLN 999XX0000", "pon Q12/03/1966"), DOB, CONTEXT));
    }

    @Test
    void aWordOfAnotherShapeOrTwoStrayLettersPlacesNothing() {
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "pon 12/03/66"), DOB, CONTEXT));
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "pon QQ12/03/1966"), DOB, CONTEXT));
    }

    @Test
    void aRowFarBelowTheNeighbourLinePlacesNothing() {
        assertNull(ContextRowPlace.of(page("4d OLN 123HU4567", "", "", "", "pon Q12/03/1966"), DOB, CONTEXT));
    }

    /** One line per row, a span per word, as OCR gives them. */
    private static PageText page(String... lines) {
        List<TextSpan> spans = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (int line = 0; line < lines.length; line++) {
            int offset = text.length();
            java.util.regex.Matcher word = java.util.regex.Pattern.compile("\\S+").matcher(lines[line]);
            while (word.find()) {
                spans.add(new TextSpan(offset + word.start(), offset + word.end(), 0.30 + word.start() * 0.01,
                        0.20 + line * 0.03, (word.end() - word.start()) * 0.01, 0.015, 0.6));
            }
            text.append(lines[line]).append('\n');
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.6);
    }
}
