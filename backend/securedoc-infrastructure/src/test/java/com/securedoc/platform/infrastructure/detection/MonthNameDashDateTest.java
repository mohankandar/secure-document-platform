package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A date written day, month's name, year with dashes ("01-SEP-1941", a credit report's way) under its "Date of birth"
 * label is read as that date of birth with the switch on; off, as before. Made-up names and dates.
 */
class MonthNameDashDateTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** A credit report's applicant block: the labels on one row, the values on the next. */
    private static final String REPORT = "MERGED INFILE CREDIT REPORT\nApplicant SSN\nJane Q. Sample 123-45-6789\n"
            + "Date of birth Address\n%s 100 Sample Rd\nScores";

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.monthNameDashDate(false);
    }

    @AfterEach
    void off() {
        OwnLabelRule.monthNameDashDate(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.MONTH_NAME_DASH_DATE_DEFAULT));
    }

    private String dates(String date) {
        String text = REPORT.formatted(date);
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("DATE_OF_BIRTH")) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset()).append('@').append(e.confidence());
        }
        return b.toString();
    }

    @Test
    void offTheDashedDateIsNotRead() {
        assertEquals("", dates("14-MAR-1962"));
    }

    @Test
    void onTheDashedDateUnderItsLabelIsTheDateOfBirth() {
        OwnLabelRule.monthNameDashDate(true);
        assertEquals("14-MAR-1962@0.95", dates("14-MAR-1962"));
        assertEquals("14.Mar.1962@0.95", dates("14.Mar.1962"));
    }

    @Test
    void onTheSpacedDateIsReadAsBefore() {
        assertEquals("14 MAR 1962@0.95", dates("14 MAR 1962"));
    }

    @Test
    void onMixedSeparatorsOrNoMonthAreNoDate() {
        OwnLabelRule.monthNameDashDate(true);
        assertEquals("", dates("14-MAR.1962"));
        assertEquals("", dates("14-MRZ-1962"));
        assertEquals(null, OwnLabelRule.date("31-FEB-1962"));
    }
}
