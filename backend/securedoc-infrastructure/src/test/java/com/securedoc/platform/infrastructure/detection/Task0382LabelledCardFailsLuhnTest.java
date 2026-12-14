package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0382 (spec PAN-ADR-002 and ADR-005; design chat 13 Dec 21:20): a card number under its own card label whose check
 * digit fails (OCR misread one digit, or an issuer the rules don't know) is covered with the switch on; before, it went
 * to a person or was not read at all. A Luhn-valid "Ref" number, a number with no card label, and one with a letter in
 * it are as before. Through the rules' reader, on a page read with word places. Made-up values.
 */
class Task0382LabelledCardFailsLuhnTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    @AfterEach
    void reset() {
        OwnLabelRule.labelledCardFailsLuhn(false);
    }

    @Test
    void aLabelledCardWithOneMisreadDigitIsCovered() {
        String text = "Credit card number 4111 1111 1111 1121";
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1121@0.7", found(text), "switch off: a person (SHAPE_NOT_VALID)");
        OwnLabelRule.labelledCardFailsLuhn(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1121@0.95", found(text));
    }

    @Test
    void aLabelledCardWithAnUnknownPrefixThatFailsIsReadAndCovered() {
        String text = "Credit card number 8800 1234 5678 9012";
        assertEquals("", found(text), "switch off: not read at all");
        OwnLabelRule.labelledCardFailsLuhn(true);
        assertEquals("CREDIT_CARD_NUMBER=8800 1234 5678 9012@0.95", found(text));
    }

    @Test
    void aLabelledCardWithAnUnknownPrefixThatPassesWasAlreadyCovered() {
        String text = "Credit card number 8800 1234 5678 9010";
        String off = found(text);
        OwnLabelRule.labelledCardFailsLuhn(true);
        assertEquals(off, found(text));
    }

    @Test
    void aRefNumberThatPassesAndNumbersWithNoCardLabelAreUntouched() {
        for (String text : List.of("Ref 4111 1111 1111 1111", "Contract Number: 4111111111111111",
                "Card payments are listed below.\nPosted 8800 1234 5678 9012 on 10/02",
                "Account 1234 5678 9012 3456", "Credit card number 8800 1234 5678")) {
            String off = found(text);
            OwnLabelRule.labelledCardFailsLuhn(true);
            assertEquals(off, found(text), text);
            OwnLabelRule.labelledCardFailsLuhn(false);
        }
    }

    @Test
    void aLetterInItStillGoesToAPerson() {
        OwnLabelRule.labelledCardFailsLuhn(true);
        assertEquals("CREDIT_CARD_NUMBER=4lll 1111 1111 1112@0.7", found("Credit card number 4lll 1111 1111 1112"));
    }

    /** The page with each word at its own place on its line (a page read with word places). */
    private String found(String text) {
        List<TextSpan> spans = new ArrayList<>();
        double top = 0.10;
        double left = 0.08;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\n') {
                top += 0.03;
                left = 0.08;
                i++;
                continue;
            }
            if (c == ' ') {
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && text.charAt(i) != ' ' && text.charAt(i) != '\n') i++;
            double width = 0.0075 * (i - start) + 0.004;
            spans.add(new TextSpan(start, i, left, top, width, 0.0139, 0.95));
            left += width + 0.006;
        }
        StringBuilder all = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text, spans))).entities()) {
            if (!"CREDIT_CARD_NUMBER".equals(e.entityType())) continue;
            if (!all.isEmpty()) all.append(' ');
            all.append(e.entityType()).append('=').append(text, e.startOffset(), e.endOffset())
                    .append('@').append(e.confidence());
        }
        return all.toString();
    }
}
