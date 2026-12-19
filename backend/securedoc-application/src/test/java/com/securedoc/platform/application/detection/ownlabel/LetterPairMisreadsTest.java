package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OCR merges two narrow letters into one or splits one into two: "CVV2" read "CW2" (two V's as a W), "Number" read
 * "Nurnber" (an m as r and n). A label read so is still its label. Made-up pages and values only.
 */
class LetterPairMisreadsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    @BeforeEach
    void startOff() {
        OwnLabelRule.letterPairMisreads(false);
    }

    @AfterEach
    void backToDefault() {
        OwnLabelRule.letterPairMisreads(Boolean.parseBoolean(DetectionSettings.LETTER_PAIR_MISREADS_DEFAULT));
    }

    private static Outcome eval(String page, EntityType kind, String value) {
        int at = page.lastIndexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static final String CARD = "Card Type: Visa\nCredit card Number: 4111 1111 1111 1111\n04/29 (Exp.)\nCW2: 318\n"
            + "97001 (Billing ZIP)";

    @Test
    void twoVsReadAsAWStillLabelTheSecurityCode() {
        OwnLabelRule.letterPairMisreads(true);
        assertEquals(Outcome.Decision.COVER, eval(CARD, EntityType.CVV, "318").decision());
    }

    @Test
    void anMReadAsRAndNStillReadsAsTheLabelWord() {
        PageWord misread = PageWords.fromText("Nurnber").words().get(0);
        assertFalse(KindLabels.matches("number", misread));
        OwnLabelRule.letterPairMisreads(true);
        assertTrue(KindLabels.matches("number", misread));
    }

    @Test
    void switchedOffTheMisreadLabelLabelsNothingAsBefore() {
        assertNotEquals(Outcome.Decision.COVER, eval(CARD, EntityType.CVV, "318").decision());
    }

    @Test
    void aWordThatIsNoLabelEitherWayStaysNoLabel() {
        OwnLabelRule.letterPairMisreads(true);
        assertNotEquals(Outcome.Decision.COVER, eval("Room\nCow: 318\nBarn", EntityType.CVV, "318").decision());
    }
}
