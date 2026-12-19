package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The caption over a value labels it when the kind's own label stands one letter off among the caption's other words,
 * as in a caption of several languages, and not only at the caption's end. Behind a switch, default off. Synthetic
 * values only.
 */
class LabelInsideCaptionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.labelInsideCaption(false);
    }

    @AfterEach
    void switchOff() {
        OwnLabelRule.labelInsideCaption(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LABEL_INSIDE_CAPTION_DEFAULT));
    }

    private static Outcome eval(String page, EntityType kind, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static final String SLIP_IN_THE_MIDDLE =
            "Name                 Geburtstag / Date off birth / Date de naissance\n"
            + "Kendra Szymanski     05/06/1990";

    @Test
    void aLabelOneLetterOffInTheMiddleOfACaptionOfSeveralLanguagesLabelsTheValue() {
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = eval(SLIP_IN_THE_MIDDLE, EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void switchedOffOnlyTheCaptionsEndIsLookedAt() {
        Outcome o = eval(SLIP_IN_THE_MIDDLE, EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aCaptionWithNoLabelOneLetterOffInItLabelsNothing() {
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = eval("Name                 Buchung / Date of booking / Date de réservation\n"
                + "Kendra Szymanski     05/06/1990", EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aValueWithoutAValidShapeIsNotCoveredByASlipInTheCaption() {
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = eval("Name                 Geburtstag / Date off birth / Date de naissance\n"
                + "Kendra Szymanski     05/06/0000", EntityType.DATE_OF_BIRTH, "05/06/0000");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void theCaptionsEndStillLabelsTheValueWithTheSwitchOff() {
        Outcome o = eval("Name                        Date of Bith\nKendra Szymanski            05/06/1990",
                EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }
}
