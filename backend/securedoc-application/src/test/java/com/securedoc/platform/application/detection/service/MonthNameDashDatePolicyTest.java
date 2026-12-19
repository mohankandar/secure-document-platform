package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The AI's date of birth written "14-MAR-1962" is a date to the plausibility check with the switch on. Made-up dates. */
class MonthNameDashDatePolicyTest {

    private final SensitiveCandidatePlausibilityPolicy policy = new SensitiveCandidatePlausibilityPolicy();

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.monthNameDashDate(false);
    }

    @AfterEach
    void off() {
        OwnLabelRule.monthNameDashDate(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.MONTH_NAME_DASH_DATE_DEFAULT));
    }

    private SensitiveCandidatePlausibilityPolicy.Evaluation dob(String value) {
        return policy.evaluate(EntityType.DATE_OF_BIRTH, value, "Date of birth Address\n" + value + " 100 Sample Rd",
                false, ValidationOutcome.NOT_APPLICABLE);
    }

    @Test
    void offItIsNoDate() {
        assertEquals("DOB_VALUE_NOT_DATE", dob("14-MAR-1962").reasonCode());
    }

    @Test
    void onItIsADateUnderItsBirthLabel() {
        OwnLabelRule.monthNameDashDate(true);
        assertTrue(dob("14-MAR-1962").plausible());
        assertEquals(LocalDate.of(1962, 3, 14), OwnLabelRule.date("14-MAR-1962"));
    }

    @Test
    void onADayFirstNumericDateIsJudgedAsWithTheSwitchOff() {
        for (String value : java.util.List.of("26/04/1938", "26.04.1938", "13-05-1971")) {
            var off = dob(value);
            OwnLabelRule.monthNameDashDate(true);
            var on = dob(value);
            OwnLabelRule.monthNameDashDate(false);
            assertEquals(off.plausible(), on.plausible(), value);
            assertEquals(off.reasonCode(), on.reasonCode(), value);
        }
    }

    @Test
    void onAFutureDateIsStillNoBirthDate() {
        OwnLabelRule.monthNameDashDate(true);
        assertFalse(dob("14-MAR-" + (LocalDate.now().getYear() + 1)).plausible());
    }
}
