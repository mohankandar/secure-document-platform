package com.securedoc.platform.domain.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LookAlikesTest {

    private static final String LETTERS = "OoIl|SBbZzDQGgLi";

    private static String each(String text, java.util.function.IntUnaryOperator table) {
        StringBuilder out = new StringBuilder();
        text.chars().map(table).forEach(c -> out.append((char) c));
        return out.toString();
    }

    @Test
    void runningTextReadsOnlyTheNeverLetterConfusionsAsDigits() {
        assertEquals("00111SBbZzDQGgLi", each(LETTERS, c -> LookAlikes.narrow((char) c)));
        assertEquals("00111SBbZzDQGgLi", LookAlikes.narrow(LETTERS));
        assertEquals("01/02/1980", LookAlikes.narrow("O1/O2/198O"));
    }

    @Test
    void aKnownNumberAlsoReadsSAndBAsDigits() {
        assertEquals("0011158bZzDQGgLi", each(LETTERS, c -> LookAlikes.wide((char) c)));
    }

    @Test
    void aMicrLineReadsBAsSixAndKeepsTheSymbolsBar() {
        assertEquals("0011|586ZzDQGgLi", each(LETTERS, c -> LookAlikes.micr((char) c)));
    }

    @Test
    void comparingWithoutCaseReadsEitherCaseOfOIAndLAsDigits() {
        assertEquals("0011|SBBZZDQGG11", LookAlikes.upperCased(LETTERS));
        assertEquals("STRASSE", LookAlikes.upperCased("straße"), "upper-casing may lengthen a word");
    }

    @Test
    void aLooseCompareReadsTheZonesConfusionsAndTheBarAsDigits() {
        assertEquals("0o1l158b2z006g1i", each(LETTERS, c -> LookAlikes.loose((char) c)));
    }

    @Test
    void digitsAndOtherCharactersStayAsTheyAre() {
        String other = "0123456789-/. aAéß";
        assertEquals(other, each(other, c -> LookAlikes.narrow((char) c)));
        assertEquals(other, each(other, c -> LookAlikes.wide((char) c)));
        assertEquals(other, each(other, c -> LookAlikes.micr((char) c)));
        assertEquals(other, each(other, c -> LookAlikes.loose((char) c)));
    }
}
