package com.securedoc.platform.application.detection.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0147 (owner, D14, D15): the case's own values found as OCR reads them, on the real text of the v4 ID copy
 * 610098955906 (case: contract 610098955906, member 14893822130). Synthetic test values.
 */
class CaseValuePlacesTest {

    private static final Set<String> CASE = Set.of("610098955906", "14893822130");

    private static List<String> found(String text) {
        return CaseValuePlaces.in(text, CASE).stream().map(p -> text.substring(p[0], p[1])).toList();
    }

    @Test
    void theContractNumberSplitByOcrIsStillTheCasesOwn() {
        // Tesseract (psm 3) of the page: "Contract No. 61 0098955906".
        assertEquals(List.of("61 0098955906"), found("- Copy of Identification - attached to Contract No. 61 0098955906"));
        assertEquals(List.of("610098955906"), found("attached to Contract No. 610098955906"), "exact, as before");
        assertEquals(List.of("61\n0098955906"), found("Contract No. 61\n0098955906"), "across a line break");
    }

    @Test
    void theMemberNumberSplitAndOneDigitOffIsStillTheCasesOwn() {
        // The owner's run: "Member Number 148936221 30" (split, and 8 read as 6).
        assertEquals(List.of("148936221 30"), found("Member Number 148936221 30 - verified by sales office"));
        // Tesseract here: "148938221 30" (exact once joined).
        assertEquals(List.of("148938221 30"), found("oe Number r 148938221 30 - verified by' sales off ice"));
        assertEquals(List.of("14893822I30"), found("Member 14893822I30"), "an OCR look-alike (I for 1)");
    }

    @Test
    void otherNumbersAreNot() {
        assertTrue(found("Account Number 93170012131").isEmpty(), "another number of the same length");
        assertTrue(found("Member Number 14893822130999").isEmpty(), "inside a longer number");
        assertTrue(found("Member Number 9914893822130").isEmpty(), "at the end of a longer number");
        assertTrue(found("148936621 30").isEmpty(), "two characters off");
        assertTrue(CaseValuePlaces.in("Batch 1235", Set.of("1234")).isEmpty(), "short values match exactly only");
        assertEquals(1, CaseValuePlaces.in("Batch 1234", Set.of("1234")).size());
    }

    @Test
    void overlapsIsAboutSpans() {
        List<int[]> places = CaseValuePlaces.in("No. 61 0098955906 end", CASE);
        assertTrue(CaseValuePlaces.overlaps(places, 7, 17), "the finding \"0098955906\" overlaps the case's number");
        assertTrue(!CaseValuePlaces.overlaps(places, 18, 21));
    }
}
