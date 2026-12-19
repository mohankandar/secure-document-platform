package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A scan can close the space after a label's colon ("CVV2:482"). With the switch on, the label and the value are read
 * apart, so the value is found under its own label; off, as before. Made-up card and form text.
 */
class GluedLabelValueTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private static final String CARD = "CARD ON FILE\nCardholder Jane Sample\nCard number 4111 1111 1111 1111\nExp 09/29\n%s\n"
            + "Billing address 100 Sample Rd";

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        PageWords.gluedLabelValue(false);
    }

    @AfterEach
    void off() {
        PageWords.gluedLabelValue(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.GLUED_LABEL_VALUE_DEFAULT));
    }

    private String found(String kind, String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals(kind)) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    void offAGluedCardCodeIsNotFound() {
        assertEquals("", found("CVV", CARD.formatted("CVV2:482")));
    }

    @Test
    void onAGluedCardCodeIsFoundUnderItsOwnLabel() {
        PageWords.gluedLabelValue(true);
        assertEquals("482", found("CVV", CARD.formatted("CVV2:482")));
        assertEquals("4821", found("CVV", CARD.formatted("CVC2;4821")));
        assertEquals("482", found("CVV", CARD.formatted("CVV2: 482")));
    }

    @Test
    void onAGluedBirthDateAndPinAreFound() {
        PageWords.gluedLabelValue(true);
        assertEquals("03/14/1962", found("DATE_OF_BIRTH", "Applicant Jane Sample\nDOB:03/14/1962\nPhone 555-0100"));
        assertEquals("4821", found("PIN", "Debit card\nPIN:4821\nPhone 555-0100"));
    }

    @Test
    void onAWordThatIsNoLabelStaysWhole() {
        PageWords.gluedLabelValue(true);
        assertEquals("", found("CVV", CARD.formatted("Ref:482")));
        assertEquals("", found("CVV", CARD.formatted("CVV2:none")));
    }

    @Test
    void onATimeIsNeverACode() {
        PageWords.gluedLabelValue(true);
        assertEquals("", found("CVV", CARD.formatted("Arrived:10:30")));
        assertEquals("", found("CVV", CARD.formatted("CVV2:10:30")));
        assertEquals("", found("PIN", "Debit card\nPIN:10:30\nPhone 555-0100"));
    }
}
