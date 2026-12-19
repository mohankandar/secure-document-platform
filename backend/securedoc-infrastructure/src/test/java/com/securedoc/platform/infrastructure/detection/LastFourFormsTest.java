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
 * An SSN's last four in running text as it wraps and is worded: the four on the next line after "ending in", the
 * "in" carried onto the four's line, and "ending with". Off, only "ending in 4321" on one line is found, as before.
 */
class LastFourFormsTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.lastFourForms(false);
    }

    @AfterEach
    void off() {
        OwnLabelRule.lastFourForms(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LAST_FOUR_FORMS_DEFAULT));
    }

    private String ssns(String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("SSN")) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    void theFourOnTheNextLineAfterTheWholePhraseIsTheLastFour() {
        String text = "The Purchaser, identified for this purchase by the SSN ending in\n4321, agrees to buy the points.";
        assertEquals("", ssns(text));
        OwnLabelRule.lastFourForms(true);
        assertEquals("4321", ssns(text));
    }

    @Test
    void theFourAfterTheInCarriedOntoItsLineIsTheLastFour() {
        String text = "The Purchaser, identified for this purchase by the SSN ending\nin 4321, agrees to buy the points.";
        assertEquals("", ssns(text));
        OwnLabelRule.lastFourForms(true);
        assertEquals("4321", ssns(text));
    }

    @Test
    void endingWithIsAsEndingIn() {
        String text = "Purchaser Jane Q. Sample (SSN ending with 4321) agrees to buy the points.";
        assertEquals("", ssns(text));
        OwnLabelRule.lastFourForms(true);
        assertEquals("4321", ssns(text));
    }

    @Test
    void theOneLineFormIsFoundEitherWay() {
        String text = "Purchaser, SSN ending in 4321, agrees to the terms of this contract.";
        assertEquals("4321", ssns(text));
        OwnLabelRule.lastFourForms(true);
        assertEquals("4321", ssns(text));
    }

    @Test
    void aWrappedFourWithoutAnSsnLabelIsNoLastFour() {
        OwnLabelRule.lastFourForms(true);
        assertEquals("", ssns("Payment by the card on file ending in\n1111 was received."));
        assertEquals("", ssns("The statement period ending with\n2026 is closed."));
        assertEquals("", ssns("The term ending\nin 2031 renews each year."));
        assertEquals("", ssns("Purchaser SSN ending in\nthe year 2026 of the plan."), "not right after the phrase");
    }
}
