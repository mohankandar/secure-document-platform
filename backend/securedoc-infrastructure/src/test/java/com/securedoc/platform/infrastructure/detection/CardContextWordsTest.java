package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W10 cause 2 (round 20261214-150239, card imprint slips): the embossed card stands on its own line with no label;
 * "CARDHOLDER COPY" above it and "GOOD THRU … AMERICAN EXPRESS" below. With
 * {@code securedoc.detection.card-context-words.enabled} on, a strong card (check digit and issuer) with a card word of
 * the language pack within two lines is covered; off, a person decides (STRONG_SHAPE_NO_LABEL), as before. Public test
 * card numbers only.
 */
class CardContextWordsTest {

    private static final String SLIP = "Sales draft - deposit for contract 1234-5678-901\n"
            + "SALES DRAFT - CARDHOLDER COPY\n"
            + "3782 822463 10005\n"
            + "PAT Q SAMPLE\n"
            + "GOOD THRU 08/29 AMERICAN EXPRESS\n"
            + "MERCHANT NO. 55501234   AMOUNT $ 2500.00\n";

    /** The card findings as "confidence/reason/label words", in page order. */
    private static String cards(boolean on, String text) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.cardContextWords(on);
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("CREDIT_CARD_NUMBER")) continue;
            if (!b.isEmpty()) b.append(" | ");
            b.append(e.confidence() >= 0.8 ? "cover" : "person").append('/').append(e.reasonCode()).append('/')
                    .append(e.labelWords());
        }
        return b.toString();
    }

    @Test
    @DisplayName("the imprint slip: on, covered by the card word above it; off, a person decides")
    void theImprintSlip() {
        assertEquals("cover/null/cardholder copy", cards(true, SLIP));
        assertEquals("person/STRONG_SHAPE_NO_LABEL/null", cards(false, SLIP));
    }

    @Test
    @DisplayName("a card word two lines below is enough; three lines away is not")
    void twoLinesOnly() {
        assertEquals("cover/null/good thru", cards(true, "Draft\n4111 1111 1111 1111\nPAT SAMPLE\nGOOD THRU 08/29\n"));
        assertEquals("person/STRONG_SHAPE_NO_LABEL/null",
                cards(true, "Draft\n4111 1111 1111 1111\nPAT SAMPLE\nLINE\nGOOD THRU 08/29\n"));
    }

    @Test
    @DisplayName("a word only inside another word is no card word ('discovery', 'expose')")
    void wholeWordsOnly() {
        assertEquals("person/STRONG_SHAPE_NO_LABEL/null",
                cards(true, "Discovery file\n4111 1111 1111 1111\nexposed items\n"));
    }

    @Test
    @DisplayName("only a strong card moves: a number whose check digit fails stays as it was, on and off")
    void onlyStrongCards() {
        String failing = "SALES DRAFT - CARDHOLDER COPY\n4111 1111 1111 1112\nGOOD THRU 08/29\n";
        assertEquals(cards(false, failing), cards(true, failing));
    }
}
