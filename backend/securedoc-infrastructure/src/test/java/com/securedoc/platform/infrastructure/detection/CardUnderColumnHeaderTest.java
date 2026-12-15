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
 * A card number in a form's column, under a header row that names the card beside other columns (a security code, an
 * expiry). Read as OCR reads such a form: the header words in one row, the values in the row below, each word under
 * its own column. Made-up numbers.
 */
class CardUnderColumnHeaderTest {

    @Test
    void aSixteenDigitCardUnderItsHeaderBesideASecurityCodeColumn() {
        String text = "Account number on card Security code\n5105 1051 0510 5100 123";
        double[] lefts = {0.08, 0.17, 0.24, 0.27, 0.55, 0.64, 0.08, 0.13, 0.18, 0.23, 0.55};
        double[] tops = {0.30, 0.30, 0.30, 0.30, 0.30, 0.30, 0.34, 0.34, 0.34, 0.34, 0.34};
        assertEquals("CREDIT_CARD_NUMBER=5105 1051 0510 5100 CVV=123", found(text, spans(text, lefts, tops)));
    }

    @Test
    void aFifteenDigitCardInFourSixFiveGroupsBesideAFourDigitCode() {
        String text = "Account number on card Security code\n3782 822463 10005 1234";
        double[] lefts = {0.08, 0.17, 0.24, 0.27, 0.55, 0.64, 0.08, 0.13, 0.21, 0.55};
        double[] tops = {0.30, 0.30, 0.30, 0.30, 0.30, 0.30, 0.34, 0.34, 0.34, 0.34};
        assertEquals("CREDIT_CARD_NUMBER=3782 822463 10005 CVV=1234", found(text, spans(text, lefts, tops)));
    }

    @Test
    void aCardUnderACardNumberHeaderBesideExpiryAndCodeColumns() {
        String text = "Card number Exp CVV\n4111 1111 1111 1111 11/29 739";
        double[] lefts = {0.05, 0.10, 0.40, 0.55, 0.05, 0.09, 0.13, 0.17, 0.40, 0.55};
        double[] tops = {0.10, 0.10, 0.10, 0.10, 0.14, 0.14, 0.14, 0.14, 0.14, 0.14};
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111 CVV=739", found(text, spans(text, lefts, tops)));
    }

    @Test
    void theCodeLeftAfterTheCutIsStillCoveredUnderItsOwnHeader() {
        String text = "Card number CVV\n4111 1111 1111 1111 739";
        double[] lefts = {0.05, 0.10, 0.55, 0.05, 0.09, 0.13, 0.17, 0.55};
        double[] tops = {0.10, 0.10, 0.10, 0.14, 0.14, 0.14, 0.14, 0.14};
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95 CVV=739@0.95",
                foundWithScores(text, spans(text, lefts, tops)));
    }

    @Test
    void aLeadingPartThatPassesTheCheckButFitsNoIssuerIsNoCard() {
        // 16 leading digits pass the card check but start 8800, no issuer's prefix: the run is not cut into a card.
        // Today's outcome for the rest, pinned: with no card read, "card Security code" across the two columns reads as
        // one label and also takes the run's last group as a code. That covers a harmless number (a known over-cover).
        String text = "Account number on card Security code\n8800 1234 5678 9010 123";
        double[] lefts = {0.08, 0.17, 0.24, 0.27, 0.55, 0.64, 0.08, 0.13, 0.18, 0.23, 0.55};
        double[] tops = {0.30, 0.30, 0.30, 0.30, 0.30, 0.30, 0.34, 0.34, 0.34, 0.34, 0.34};
        assertEquals("CVV=9010 CVV=123", found(text, spans(text, lefts, tops)));
    }

    private static List<TextSpan> spans(String text, double[] lefts, double[] tops) {
        List<TextSpan> spans = new ArrayList<>();
        Matcher word = Pattern.compile("\\S+").matcher(text);
        for (int i = 0; word.find(); i++) {
            double width = 0.008 * (word.end() - word.start());
            spans.add(new TextSpan(word.start(), word.end(), lefts[i], tops[i], width, 0.02, 1.0));
        }
        assertEquals(lefts.length, spans.size(), "one place per word");
        return spans;
    }

    /** As {@link #found}, each with its score (0.95 covered, 0.7 a person). */
    private static String foundWithScores(String text, List<TextSpan> spans) {
        StringBuilder out = new StringBuilder();
        List<DetectedEntity> all = new ArrayList<>(new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(1, text, spans))).entities());
        all.sort((a, b) -> Integer.compare(a.startOffset(), b.startOffset()));
        for (DetectedEntity e : all) {
            if (!"CREDIT_CARD_NUMBER".equals(e.entityType()) && !"CVV".equals(e.entityType())) continue;
            if (!out.isEmpty()) out.append(' ');
            out.append(e.entityType()).append('=').append(text, e.startOffset(), e.endOffset()).append('@')
                    .append(e.confidence());
        }
        return out.toString();
    }

    /** The card and code findings in reading order, as kind=value. */
    private static String found(String text, List<TextSpan> spans) {
        List<DetectedEntity> all = new ArrayList<>(new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(1, text, spans))).entities());
        all.sort((a, b) -> Integer.compare(a.startOffset(), b.startOffset()));
        StringBuilder out = new StringBuilder();
        for (DetectedEntity e : all) {
            if (!"CREDIT_CARD_NUMBER".equals(e.entityType()) && !"CVV".equals(e.entityType())) continue;
            if (!out.isEmpty()) out.append(' ');
            out.append(e.entityType()).append('=').append(text, e.startOffset(), e.endOffset());
        }
        return out.toString();
    }
}
