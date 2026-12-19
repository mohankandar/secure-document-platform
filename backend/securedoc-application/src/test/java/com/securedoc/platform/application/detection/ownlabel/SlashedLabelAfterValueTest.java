package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * A label after the value on its row that a slash joins to the label of another thing ("(Account / Contract)") names
 * two things: it is no proof alone, and a person decides, as for the same caption on the line above. Behind a switch,
 * default off. Synthetic values only.
 */
class SlashedLabelAfterValueTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);
    private static final String NUMBER = "41721938465012";

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.slashedLabelAfterValue(false);
    }

    @AfterEach
    void switchOff() {
        OwnLabelRule.slashedLabelAfterValue(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SLASHED_LABEL_AFTER_VALUE_DEFAULT));
    }

    private static Outcome eval(String page) {
        int at = page.indexOf(NUMBER);
        return OwnLabelRule.inFindStep(() -> OwnLabelRule.evaluate(EntityType.BANK_ACCOUNT_NUMBER,
                PageWords.fromText(page), ValuePlace.ofText(at, at + NUMBER.length()), TODAY));
    }

    private static final String ACCOUNT_OR_CONTRACT = "Card holder: Kendra Szymanski\n"
            + NUMBER + "   (Account / Contract)\nSignature";

    @Test
    void aLabelJoinedBySlashToAnotherThingsLabelAfterTheValueGoesToAPerson() {
        OwnLabelRule.slashedLabelAfterValue(true);
        Outcome o = eval(ACCOUNT_OR_CONTRACT);
        assertEquals(Outcome.Decision.PERSON, o.decision(), o.toString());
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, o.reason(), o.toString());
    }

    @Test
    void theSameWithoutSpacesAroundTheSlashIsNeverCovered() {
        OwnLabelRule.slashedLabelAfterValue(true);
        Outcome o = eval("Card holder: Kendra Szymanski\n" + NUMBER + "   (Account/Contract)\nSignature");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void theSameCaptionOnTheLineAboveAlreadyGoesToAPerson() {
        Outcome o = eval("Card holder: Kendra Szymanski\n(Account / Contract)\n" + NUMBER + "\nSignature");
        assertEquals(Outcome.Decision.PERSON, o.decision(), o.toString());
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, o.reason(), o.toString());
    }

    @Test
    void theOwnLabelAloneAfterTheValueStillCovers() {
        OwnLabelRule.slashedLabelAfterValue(true);
        Outcome o = eval("Card holder: Kendra Szymanski\n" + NUMBER + "   (Account)\nSignature");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void switchedOffTheLabelBeforeTheSlashDecidesAsBefore() {
        Outcome o = eval(ACCOUNT_OR_CONTRACT);
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aSlashGluedToTheSecondLabelStillJoinsTheTwo() {
        OwnLabelRule.slashedLabelAfterValue(true);
        Outcome o = eval("Card holder: Kendra Szymanski\n" + NUMBER + "   (Account /Contract)\nSignature");
        assertEquals(Outcome.Decision.PERSON, o.decision(), o.toString());
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, o.reason(), o.toString());
    }

    @Test
    void aSlashGluedToTheFirstLabelStillJoinsTheTwo() {
        OwnLabelRule.slashedLabelAfterValue(true);
        Outcome o = eval("Card holder: Kendra Szymanski\n" + NUMBER + "   (Account/ Contract)\nSignature");
        assertEquals(Outcome.Decision.PERSON, o.decision(), o.toString());
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, o.reason(), o.toString());
    }

    @Test
    void aDateInAnotherColumnOfTheRowDoesNotUndoTheJoin() {
        OwnLabelRule.slashedLabelAfterValue(true);
        Outcome o = eval("Card holder: Kendra Szymanski\n" + NUMBER + "   (Account / Contract)                         05/06/2026\nSignature");
        assertEquals(Outcome.Decision.PERSON, o.decision(), o.toString());
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, o.reason(), o.toString());
    }

    @Test
    void aNumberRightAfterTheSecondLabelInItsCellStartsTheNextField() {
        OwnLabelRule.slashedLabelAfterValue(true);
        Outcome o = eval("Card holder: Kendra Szymanski\n" + NUMBER + "   Account / Contract 7\nSignature");
        assertEquals(Outcome.Decision.DROP, o.decision(), o.toString());
    }
}
