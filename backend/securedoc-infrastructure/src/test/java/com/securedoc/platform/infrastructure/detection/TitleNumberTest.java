package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A licence card names its number by its title ("OPERATOR LICENSE" on top, "NO. S1234567" further down). With the
 * switch on, a value after a bare number word takes the title as its label, even with a field code before it or
 * another field after it on its row; off, as before. Made-up cards.
 */
class TitleNumberTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private static final String CARD = "STATE OF SAMPLE\nOPERATOR LICENSE\n%s\nDOB 03/14/1962\nJANE SAMPLE\n100 SAMPLE RD";

    @AfterEach
    void off() {
        OwnLabelRule.titleNumber(false);
    }

    private String licences(String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("DRIVERS_LICENSE_NUMBER")) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    void offAFieldBeforeOrAfterTheNumberLeavesItUnlabelled() {
        assertEquals("", licences(CARD.formatted("NO. S1234567 CLASS C")));
        assertEquals("", licences(CARD.formatted("4d NO. S1234567")));
        assertEquals("S1234567", licences(CARD.formatted("NO. S1234567")));
    }

    @Test
    void onTheTitleLabelsTheNumberAfterABareNumberWord() {
        OwnLabelRule.titleNumber(true);
        assertEquals("S1234567", licences(CARD.formatted("NO. S1234567 CLASS C")));
        assertEquals("S1234567", licences(CARD.formatted("4d NO. S1234567")));
        assertEquals("S1234567", licences(CARD.formatted("LICENSE NO. S1234567")));
        assertEquals("S1234567", licences(CARD.formatted("NO. S1234567")));
    }

    /** The holder's name between the title and the number: the line above is no label, only the title can be. */
    private static final String NAME_BETWEEN = "STATE OF SAMPLE\nOPERATOR LICENSE\nJANE SAMPLE\n%s\nDOB 03/14/1962";

    @Test
    void onTheTitleReachesPastTheRowsBetween() {
        assertEquals("", licences(NAME_BETWEEN.formatted("NO. S1234567 CLASS C")));
        OwnLabelRule.titleNumber(true);
        assertEquals("S1234567", licences(NAME_BETWEEN.formatted("NO. S1234567 CLASS C")));
    }

    @Test
    void onAnotherWordBeforeTheNumberWordOrNoTitleOfTheKindLabelsNothing() {
        OwnLabelRule.titleNumber(true);
        assertEquals("", licences(NAME_BETWEEN.formatted("INVOICE NO. S1234567 CLASS C")));
        assertEquals("", licences("ACCOUNT STATEMENT\nSAMPLE BANK\nNO. S1234567 CLASS C\nJANE SAMPLE"));
    }

    /** A card as OCR reads a bold "NO. S1234567": one word, the photo's caption in the row under the title. */
    private static final String READ_GLUED = "STATE OF SAMPLE\nOPERATOR LICENSE\n[photo]\n%s\nDOB 03/14/1962\n"
            + "EXP 03/14/2030\n100 SAMPLE RD\nCLASS C\nSAMPLETOWN SA 00000";

    @Test
    void onANumberWordGluedToTheNumberIsReadApart() {
        assertEquals("", licences(READ_GLUED.formatted("NO.S1234567")));
        assertEquals("", licences(READ_GLUED.formatted("4d NO.S1234567")));
        OwnLabelRule.titleNumber(true);
        assertEquals("S1234567", licences(READ_GLUED.formatted("NO.S1234567")));
        assertEquals("S1234567", licences(READ_GLUED.formatted("4d NO.S1234567")));
        assertEquals("S1234567", licences(READ_GLUED.formatted("No:S1234567")));
        assertEquals("", licences(READ_GLUED.formatted("INVOICE NO.S1234567")));
    }

    @Test
    void onATitleBelowThePageTopLabelsNothing() {
        OwnLabelRule.titleNumber(true);
        assertEquals("", licences("SAMPLE MOTORS\nSALES RECEIPT\nCUSTOMER COPY\nOPERATOR LICENSE\nNO. S1234567 CLASS C"));
    }
}
