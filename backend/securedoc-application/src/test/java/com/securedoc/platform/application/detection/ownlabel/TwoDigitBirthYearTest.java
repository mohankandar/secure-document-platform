package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.service.ValueShapes;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W10 (ts1w-05's handwritten credit application, round 20261214-162642): a date of birth written "MM/DD/29" was read as
 * 2029, in the future, so its shape was NONE and it went to a person (SHAPE_NOT_VALID). With
 * {@code securedoc.detection.two-digit-birth-year.enabled} on, such a year is of the century before. Made-up values.
 */
class TwoDigitBirthYearTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final String PAGE = "Applicant: Pat Sample\nDOB: 03/14/29\n";

    @AfterEach
    void off() {
        ValueShapes.twoDigitBirthYear(false);
    }

    private static Outcome eval(String page, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    @DisplayName("off: a 2-digit year read into the future has no birth date's shape, as before")
    void offAsBefore() {
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "03/14/29", TODAY));
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.DATE_OF_BIRTH, "03/14/29", TODAY));
        assertEquals(Outcome.Decision.PERSON, eval(PAGE, "03/14/29").decision());
    }

    @Test
    @DisplayName("on: it is of the century before, in both shape tests, and covered under its label")
    void onTheCenturyBefore() {
        ValueShapes.twoDigitBirthYear(true);
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "03/14/29", TODAY));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "3-14-29.", TODAY));
        assertEquals(ValueShapes.Shape.VALID, ValueShapes.of(EntityType.DATE_OF_BIRTH, "03/14/29", TODAY));
        Outcome o = eval(PAGE, "03/14/29");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    @DisplayName("on: a 4-digit year in the future, and a 2-digit year in the past, are unchanged")
    void othersUnchanged() {
        ValueShapes.twoDigitBirthYear(true);
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "03/14/2029", TODAY));
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.DATE_OF_BIRTH, "03/14/2029", TODAY));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "03/14/85", TODAY));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, "03/14/05", TODAY));
    }
}
