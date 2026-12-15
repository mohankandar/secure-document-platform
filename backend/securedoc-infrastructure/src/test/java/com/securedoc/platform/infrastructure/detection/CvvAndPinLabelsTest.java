package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Card security codes and PINs next to their labels, through the rules' reader, and look-alikes it must leave alone.
 * Made-up values.
 */
class CvvAndPinLabelsTest {

    @Test
    void cardSecurityCodesNextToTheirLabel() {
        assertEquals("CVV=739", found("CVV: 739"));
        assertEquals("CVV=7394", found("Amex CVV2 number 7394"));
        assertEquals("CVV=739", found("CVC2 #739 exp 11/29"));
        assertEquals("CVV=739", found("Card security code: 739"));
        assertEquals("CVV=739", found("Card verification value is 739"));
        assertEquals("CVV=739", found("Visa card ending 1111, security code 739"));
        assertEquals("CVV=739", found("CVV\n739"));
        // A line that holds its own code is no header, so the next line's number is not a code.
        assertEquals("CVV=123", found("Paid by card: 4111 1111 1111 1111  exp 08/29  CVV 123\nCredit score (Experian): 742"));
    }

    @Test
    void aCodeUnderItsColumnHeader() {
        String text = "Card number Exp CVV\n4111 1111 1111 1111 11/29 739";
        double[][] boxes = {{0.05, 0.10, 0.04}, {0.10, 0.10, 0.05}, {0.40, 0.10, 0.03}, {0.55, 0.10, 0.03},
                {0.05, 0.14, 0.035}, {0.09, 0.14, 0.035}, {0.13, 0.14, 0.035}, {0.17, 0.14, 0.035},
                {0.40, 0.14, 0.04}, {0.55, 0.14, 0.03}};
        List<TextSpan> spans = new ArrayList<>();
        Matcher word = Pattern.compile("\\S+").matcher(text);
        for (int i = 0; word.find(); i++) {
            spans.add(new TextSpan(word.start(), word.end(), boxes[i][0], boxes[i][1], boxes[i][2], 0.02, 1.0));
        }
        assertEquals("CVV=739", found(text, spans));
    }

    @Test
    void pinsNextToTheirLabel() {
        assertEquals("PIN=8264", found("PIN: 8264"));
        assertEquals("PIN=826415", found("ATM PIN number is 826415"));
        assertEquals("PIN=8264", found("Personal identification number 8264"));
        assertEquals("PIN=8264", found("P.I.N. 8264"));
        assertEquals("PIN=8264", found("PIN\n8264"));
    }

    @Test
    void lookAlikesAreLeftAlone() {
        for (String text : List.of("CVV", "CVV on file", "Suite 739", "CVV: 73945",
                "Enter the CVV from the back of the card\nOrder 739 of 12 shipped 2026",
                "Total due 739 of 2026", "pin the notice 8264 on the board", "PINE 8264", "SPIN 8264",
                "PIN: 14-21-106-017-0000", "PIN 14211060170000", "PIN set on 11/29/2026", "PIN amount 8264.50",
                "Your PIN will be mailed\nAccount opened 2026", "Invoice no 8264")) {
            assertEquals("", found(text), text);
        }
    }

    @Test
    void anAlarmSecurityCodeIsCoveredAsACardCodeAKnownOverCover() {
        // Today's outcome, pinned so a change to it shows as a test change: "security code" is a card code's label, and
        // nothing on the line says the code is not a card's. Covering it hides a harmless number; it leaks nothing.
        assertEquals("CVV=4821", found("Alarm security code 4821"));
    }

    private static String found(String text) {
        return found(text, List.of());
    }

    private static String found(String text, List<TextSpan> spans) {
        StringBuilder all = new StringBuilder();
        for (DetectedEntity e : new LocalRuleBasedDetectionAdapter().detect(List.of(new PageInput(1, text, spans))).entities()) {
            if (!"CVV".equals(e.entityType()) && !"PIN".equals(e.entityType())) continue;
            if (!all.isEmpty()) all.append(' ');
            all.append(e.entityType()).append('=').append(text, e.startOffset(), e.endOffset());
        }
        return all.toString();
    }
}
