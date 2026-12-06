package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0244 (v6e-12's bank application p1): the reading service read "Date of Birth" as "Date off Birth". The bare
 * "Date" then counted as another date's label and the AI's date of birth was rejected (DOB_CONTEXT_NOT_BIRTH) before the
 * own-label rule saw it. Synthetic values only.
 */
class DateOffBirthContext0244Test {

    private final SensitiveCandidatePlausibilityPolicy policy = new SensitiveCandidatePlausibilityPolicy();

    private SensitiveCandidatePlausibilityPolicy.Evaluation dob(String value, String context) {
        return policy.evaluate(EntityType.DATE_OF_BIRTH, value, context, true, ValidationOutcome.SUPPORTS);
    }

    @Test
    void dateOffBirthIsTheBirthLabel() {
        assertTrue(dob("05/06/1990", "05/06/1990 (Date off Birth (mm/dd/yyyy))").plausible());
    }

    @Test
    void anotherDatesLabelStillWins() {
        // The other way: "First Payment Date" right before the value still names another date.
        var result = dob("05/06/2024", "Date off Birth: 01/02/1980 ................................................ "
                + "First Payment Date: 05/06/2024");
        assertFalse(result.plausible());
        assertEquals("DOB_CONTEXT_NOT_BIRTH", result.reasonCode());
    }

    @Test
    void dateOffAloneIsNoBirthLabel() {
        var result = dob("05/06/2024", "Signed 05/06/2024 (Date off)");
        assertFalse(result.plausible());
    }
}
