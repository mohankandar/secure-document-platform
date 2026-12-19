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
 * An identity document's ways of writing a date of birth: its label in several languages read with the slashes glued
 * to the words, and the date written day, month and year with spaces. With the switch off neither is found, as before.
 */
class IdDateFormsTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.idDateForms(false);
    }

    @AfterEach
    void off() {
        OwnLabelRule.idDateForms(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.ID_DATE_FORMS_DEFAULT));
    }

    private String birthDates(String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("DATE_OF_BIRTH")) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    void aDateUnderASlashGluedLabelOfSeveralLanguagesIsADateOfBirth() {
        // As read: its first label misread and only the slash-glued English one left.
        String card = "APELLIDOS/SURNAME/NOM\nSAMPLE\nFECHAI DE NACIMIENTO/DATE OF BIRTH/DATE DE NAISSANCE\n14 MAR 1962";
        assertEquals("", birthDates(card));
        OwnLabelRule.idDateForms(true);
        assertEquals("14 MAR 1962", birthDates(card));
    }

    @Test
    void aSpacedDayMonthYearAfterItsOwnLabelIsADateOfBirth() {
        String card = "DATE OF BIRTH 14 03 1962";
        assertEquals("", birthDates(card));
        OwnLabelRule.idDateForms(true);
        assertEquals("14 03 1962", birthDates(card));
        assertEquals("14 03 1962", birthDates("FECHA DE NACIMIENTO/DATE OF BIRTH/DATE DE NAISSANCE\n14 03 1962"));
    }

    @Test
    void aSpacedDateWithoutABirthLabelIsNoDateOfBirth() {
        OwnLabelRule.idDateForms(true);
        assertEquals("", birthDates("DATE OF ISSUE 14 03 2020"));
        assertEquals("", birthDates("Order 14 03 1962 shipped"));
        assertEquals("", birthDates("Items 4 12 2024 in stock"));
    }

    @Test
    void anImpossibleSpacedDateUnderItsLabelIsTakenAsItsSlashedFormIs() {
        String slashed = rules.detect(List.of(new PageInput(1, "DATE OF BIRTH 44/03/1962"))).entities().stream()
                .filter(e -> e.entityType().equals("DATE_OF_BIRTH")).map(e -> e.confidence() + "/" + e.reasonCode())
                .findFirst().orElse("none");
        OwnLabelRule.idDateForms(true);
        String spaced = rules.detect(List.of(new PageInput(1, "DATE OF BIRTH 44 03 1962"))).entities().stream()
                .filter(e -> e.entityType().equals("DATE_OF_BIRTH")).map(e -> e.confidence() + "/" + e.reasonCode())
                .findFirst().orElse("none");
        assertEquals(slashed, spaced);
    }
}
