package com.securedoc.platform.domain.casefield.check;

import org.junit.jupiter.api.Test;

import static com.securedoc.platform.domain.casefield.check.NameComparison.Result.CLOSE;
import static com.securedoc.platform.domain.casefield.check.NameComparison.Result.DIFFERENT;
import static com.securedoc.platform.domain.casefield.check.NameComparison.Result.MATCHES;
import static com.securedoc.platform.domain.casefield.check.NameComparison.compare;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0268 part 6: the owner's name rules (made-up names). */
class NameComparisonTest {

    @Test
    void caseSpacingPunctuationAndAccentsAreIgnored() {
        assertEquals(MATCHES, compare("Maria Alvarez", "MARIA ALVAREZ"));
        assertEquals(MATCHES, compare("María Álvarez", "Maria Alvarez"));
        assertEquals(MATCHES, compare("Maria  Alvarez-Ruiz", "Maria Alvarez Ruiz"));
        assertEquals(MATCHES, compare("Sean McDonald", "Sean Mc Donald"));
        assertEquals(MATCHES, compare("Maria Alvarez", "Alvarez, Maria"), "Last, First");
        assertEquals(MATCHES, compare("Dan O'Neil", "Dan ONeil"));
    }

    @Test
    void aMiddleNameOnOneSideOnlyStillMatches() {
        assertEquals(MATCHES, compare("Maria Alvarez", "Maria Jose Alvarez"));
        assertEquals(MATCHES, compare("Maria Jose Alvarez", "Maria Alvarez"));
        assertEquals(MATCHES, compare("Maria J. Alvarez", "Maria Jose Alvarez"), "an initial fits its name");
        assertEquals(CLOSE, compare("Maria Ana Alvarez", "Maria Jose Alvarez"),
                "two different middle names are not a match: a person decides");
    }

    @Test
    void oneOrTwoLettersOffIsCloseForAPersonMoreIsDifferent() {
        assertEquals(CLOSE, compare("Maria Alvarez", "Maria Alvares"));
        assertEquals(CLOSE, compare("Maria Alvarez", "Mara Alvares"));
        assertEquals(CLOSE, compare("Maria Jose Alvarez", "Maria Alvares"), "middle name left out, one letter off");
        assertEquals(DIFFERENT, compare("Maria Alvarez", "Marta Alvares Ruiz"));
        assertEquals(DIFFERENT, compare("Maria Alvarez", "John Alvarez"));
        assertEquals(DIFFERENT, compare("Maria Alvarez", ""));
        assertEquals(DIFFERENT, compare("", "Maria Alvarez"));
    }

    @Test
    void thePrimaryOwnerOnlyUnlessTheCaseGivesASecond() {
        assertEquals(MATCHES, compare("Maria Alvarez", "Maria Alvarez and John Alvarez"), "the co-owner is not compared");
        assertEquals(MATCHES, compare("Maria Alvarez", "Maria Alvarez & Peter Smith"));
        assertEquals(DIFFERENT, compare("Maria Alvarez", "John Alvarez and Maria Alvarez"), "the primary owner is the first printed");
        assertEquals(MATCHES, compare("Maria Alvarez and John Alvarez", "Maria Alvarez; John Alvarez"));
        assertEquals(DIFFERENT, compare("Maria Alvarez and John Alvarez", "Maria Alvarez and Peter Smith"),
                "the case gives a second owner: it is compared too");
        assertEquals(CLOSE, compare("Maria Alvarez and John Alvarez", "Maria Alvarez and Jon Alvarez"));
        assertEquals(MATCHES, compare("Maria Alvarez and John Alvarez", "Maria Alvarez"), "a second owner not printed is not a mismatch");
    }
}
