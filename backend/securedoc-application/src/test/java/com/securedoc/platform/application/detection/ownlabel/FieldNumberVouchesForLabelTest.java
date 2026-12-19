package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * A driving licence prints a field number before each short label ("3 DOB", "4d DLN"). When OCR reads the tiny label
 * one letter off ("3 DOD"), the field number still says which field it is: on a page titled as a driving licence, the
 * label after the field's own number counts as that field's label. Not after another number, not without a number,
 * never on a page with no licence title. Made-up pages and values only.
 */
class FieldNumberVouchesForLabelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private static final String LICENCE = "NORTH DAKOTA DRIVER LICENSE\n4d DLN AB1234567\n3 DOD 03/14/1962\n4b EXP 03/14/2030";

    @BeforeEach
    void startOff() {
        OwnLabelRule.fieldNumberVouches(false);
    }

    @AfterEach
    void backToDefault() {
        OwnLabelRule.fieldNumberVouches(Boolean.parseBoolean(DetectionSettings.FIELD_NUMBER_VOUCHES_DEFAULT));
    }

    private static Outcome eval(String page, EntityType kind, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static void covered(String page, EntityType kind, String value) {
        Outcome o = eval(page, kind, value);
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    private static void notCovered(String page, EntityType kind, String value) {
        Outcome o = eval(page, kind, value);
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aBirthLabelReadOneLetterOffAfterItsFieldNumberLabelsTheDate() {
        OwnLabelRule.fieldNumberVouches(true);
        covered(LICENCE, EntityType.DATE_OF_BIRTH, "03/14/1962");
    }

    @Test
    void aDigitForALetterAfterTheFieldNumberCountsToo() {
        OwnLabelRule.fieldNumberVouches(true);
        covered("NORTH DAKOTA DRIVER LICENSE\n3 D9B 03/14/1962", EntityType.DATE_OF_BIRTH, "03/14/1962");
    }

    @Test
    void aLicenceNumberLabelReadOneLetterOffAfterItsFieldNumberLabelsTheNumber() {
        OwnLabelRule.fieldNumberVouches(true);
        covered("NORTH DAKOTA DRIVER LICENSE\n4d DLM AB1234567\n3 DOB 03/14/1962", EntityType.DRIVERS_LICENSE_NUMBER,
                "AB1234567");
    }

    @Test
    void switchedOffTheMisreadLabelLabelsNothingAsBefore() {
        notCovered(LICENCE, EntityType.DATE_OF_BIRTH, "03/14/1962");
    }

    @Test
    void anotherFieldsNumberDoesNotVouchForTheLabel() {
        // 4a is the issue date's field: "4a DOD" is no birth label.
        OwnLabelRule.fieldNumberVouches(true);
        notCovered("NORTH DAKOTA DRIVER LICENSE\n4a DOD 03/14/1962", EntityType.DATE_OF_BIRTH, "03/14/1962");
    }

    @Test
    void withoutAFieldNumberTheMisreadLabelLabelsNothing() {
        OwnLabelRule.fieldNumberVouches(true);
        notCovered("NORTH DAKOTA DRIVER LICENSE\nDOD 03/14/1962", EntityType.DATE_OF_BIRTH, "03/14/1962");
    }

    @Test
    void aDateOfDeathOnAPageWithNoLicenceTitleStaysUnlabelled() {
        OwnLabelRule.fieldNumberVouches(true);
        notCovered("CERTIFICATE OF DEATH\nItem 3 DOD 03/14/1962\nPlace: County", EntityType.DATE_OF_BIRTH,
                "03/14/1962");
    }

    @Test
    void twoLettersOffIsNoLabelEvenAfterItsFieldNumber() {
        OwnLabelRule.fieldNumberVouches(true);
        notCovered("NORTH DAKOTA DRIVER LICENSE\n3 EXD 03/14/1962", EntityType.DATE_OF_BIRTH, "03/14/1962");
    }

    @Test
    void theExactLabelsAreFoundAsBeforeEitherWay() {
        String card = "NORTH DAKOTA DRIVER LICENSE\n4d DLN AB1234567\n3 DOB 03/14/1962";
        covered(card, EntityType.DATE_OF_BIRTH, "03/14/1962");
        covered(card, EntityType.DRIVERS_LICENSE_NUMBER, "AB1234567");
        OwnLabelRule.fieldNumberVouches(true);
        covered(card, EntityType.DATE_OF_BIRTH, "03/14/1962");
        covered(card, EntityType.DRIVERS_LICENSE_NUMBER, "AB1234567");
    }
}
