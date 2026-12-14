package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W10 (ts1w-33's credit application, round 20261214-162642): the rules read a Washington licence under its label as
 * VALID, but the AI's two proposals of it were judged by {@link OwnLabelRule#shapeOf}, whose licence test wanted 4 digits
 * and at most 3 letters, and went to a person (SHAPE_NOT_VALID). Both paths now share one shape. Made-up values.
 */
class WashingtonLicenceShapeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @BeforeEach
    void on() {
        OwnLabelRule.washingtonLicence(true);
    }

    @AfterEach
    void off() {
        OwnLabelRule.washingtonLicence(false);
    }

    private static Outcome eval(String page, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, PageWords.fromText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    @DisplayName("both Washington forms have a licence's shape")
    void bothFormsAreValid() {
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DRIVERS_LICENSE_NUMBER, "SMITHJD123AB", TODAY));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DRIVERS_LICENSE_NUMBER, "LEE**PJ123AB", TODAY));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.DRIVERS_LICENSE_NUMBER, "WDLAB12CD34E", TODAY));
    }

    @Test
    @DisplayName("a word of letters, or one letter short of the form, still has no licence shape")
    void othersAreStillNone() {
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.DRIVERS_LICENSE_NUMBER, "SMITHJ123AB", TODAY));
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.DRIVERS_LICENSE_NUMBER, "ACKNOWLEDGED", TODAY));
    }

    @Test
    @DisplayName("under its own label, the AI's Washington licence is covered, not held")
    void underItsLabelItIsCovered() {
        Outcome o = eval("Applicant: Pat Sample\nDriver's License No.: SMITHJD123AB\n", "SMITHJD123AB");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    @DisplayName("off (the default): as before, no licence shape, and the AI's proposal goes to a person")
    void offAsBefore() {
        OwnLabelRule.washingtonLicence(false);
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.DRIVERS_LICENSE_NUMBER, "SMITHJD123AB", TODAY));
        assertEquals(Outcome.Decision.PERSON,
                eval("Applicant: Pat Sample\nDriver's License No.: SMITHJD123AB\n", "SMITHJD123AB").decision());
    }
}
