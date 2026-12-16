package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A card number under its own card label whose run fails the card check, through the rules' reader on a page read with
 * word places. A run with a character that is no digit inside (damage: OCR read a letter for a digit) is covered as
 * read; a clean all-digit run (one wrong digit, an unknown issuer, a rewards number in the card's column) goes to a
 * person. Numbers with no card label are untouched. Made-up values.
 */
class LabelledCardThatFailsItsCheckTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    @Test
    void aCleanRunWithOneWrongDigitGoesToAPerson() {
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1121@0.7", found("Credit card number 4111 1111 1111 1121"));
    }

    @Test
    void aCleanRunWithAnUnknownIssuerIsReadAndGoesToAPerson() {
        assertEquals("CREDIT_CARD_NUMBER=8800 1234 5678 9012@0.7", found("Credit card number 8800 1234 5678 9012"));
    }

    @Test
    void aRunWithALetterReadForADigitIsCoveredAsRead() {
        assertEquals("CREDIT_CARD_NUMBER=4lll 1111 1111 1112@0.95", found("Credit card number 4lll 1111 1111 1112"));
    }

    @Test
    void aCardThatPassesItsCheckIsCovered() {
        assertEquals("CREDIT_CARD_NUMBER=8800 1234 5678 9010@0.95", found("Credit card number 8800 1234 5678 9010"));
    }

    @Test
    void numbersWithNoCardLabelAreNotReadAsAFailingCard() {
        for (String text : List.of("Contract Number: 4111111111111112",
                "Card payments are listed below.\nPosted 8800 1234 5678 9012 on 10/02",
                "Account 1234 5678 9012 3456", "Credit card number 8800 1234 5678")) {
            assertEquals("", found(text), text);
        }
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
