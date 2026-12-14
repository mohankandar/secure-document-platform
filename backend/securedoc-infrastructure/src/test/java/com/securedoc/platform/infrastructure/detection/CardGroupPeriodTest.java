package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Owner 14 Dec 08:55 (2), card numbers on state disclosures: OCR read a stray full stop after a card's second group
 * ("4111 1111. 1111 1111"; Lambda round 20261214-095529, 739991977873-02 and 737422493798-08), so no card rule saw a
 * card. With {@code securedoc.detection.own-label.card-group-period} on, the own-label rule takes one full stop
 * between two groups as part of the card; off, as before. Values made up (a test card number).
 */
class CardGroupPeriodTest {

    private static String cards(LocalRuleBasedDetectionAdapter rules, String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("CREDIT_CARD_NUMBER")) continue;
            if (!b.isEmpty()) b.append(" | ");
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    private static String on(String text) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.cardGroupPeriod(true);
        return cards(rules, text);
    }

    private static String off(String text) {
        return cards(new LocalRuleBasedDetectionAdapter(), text);
    }

    @Test
    @DisplayName("on: the state disclosure's deposit line, with the stop after group 2, is the card; off: no card")
    void theDepositLine() {
        String line = "Deposit paid by card 4111 1111. 1111 1111 on 03/14/2024:";
        assertEquals("4111 1111. 1111 1111", on(line));
        assertEquals("", off(line));
    }

    @Test
    @DisplayName("on: the card authorisation's line, and a stop with no space after it")
    void theCardAuthorisationLine() {
        assertEquals("4111 1111. 1111 1111", on("Card Acct. No. 4111 1111. 1111 1111 Exp. 12/27"));
        assertEquals("4111 1111 1111.1111", on("Card number 4111 1111 1111.1111"));
    }

    @Test
    @DisplayName("on: a 4-6-5 card (AmEx shape) with the stop after its middle group")
    void amexShape() {
        assertEquals("3782 822463. 10005", on("Deposit paid by card 3782 822463. 10005 on 03/14/2024"));
    }

    @Test
    @DisplayName("never a card: two stops, words between the groups, or an amount")
    void notACard() {
        assertEquals("", on("Card number 4111. 1111. 1111 1111"), "two stops: not one OCR slip");
        assertEquals("", on("Paid by card 4111 1111. Balance 1111 1111"), "words between: two numbers");
        assertEquals("", on("Card fee 1234.56 7890 1234 5678"), "an amount's decimals are no group");
    }

    @Test
    @DisplayName("a failed check digit is decided as the same card printed with spaces is (issuer prefix), no more")
    void failedCheckDigitAsSpaced() {
        String stop = on("Deposit paid by card 4111 1111. 1111 1112 on 03/14/2024");
        String spaced = off("Deposit paid by card 4111 1111 1111 1112 on 03/14/2024");
        assertEquals(spaced.isEmpty(), stop.isEmpty(), "found the same: [" + spaced + "] [" + stop + "]");
        assertEquals("", on("Deposit paid by card 9111 1111. 1111 1112 on 03/14/2024"), "no shape, no issuer: no card");
    }

    @Test
    @DisplayName("a card printed with spaces only is found the same on and off (the old path is unchanged)")
    void spacedCardUnchanged() {
        assertEquals("4111 1111 1111 1111", on("Deposit paid by card 4111 1111 1111 1111 on 03/14/2024"));
        assertEquals("4111 1111 1111 1111", off("Deposit paid by card 4111 1111 1111 1111 on 03/14/2024"));
    }
}
