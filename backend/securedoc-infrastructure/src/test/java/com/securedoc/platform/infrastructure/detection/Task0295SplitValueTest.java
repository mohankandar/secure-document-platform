package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0295 (context layer, hold 4; v7x-13's autopay form): a card number split over two lines after its own label (a
 * routing number, as on that form, is no kind and never found). Off (the default): joining is a guess, a person decides each piece (DET-25, CHARACTERS_UNSURE). On: when the
 * joined value passes the kind's own check (ABA; Luhn with an issuer), the label and the check are two sources: both
 * pieces covered. A join that fails the check stays with a person. Made-up values.
 */
class Task0295SplitValueTest {

    private static List<TextSpan> words(String text) {
        List<TextSpan> spans = new ArrayList<>();
        int lineStart = 0;
        int row = 0;
        for (String line : text.split("\n", -1)) {
            int i = 0;
            while (i < line.length()) {
                if (line.charAt(i) == ' ') { i++; continue; }
                int j = i;
                while (j < line.length() && line.charAt(j) != ' ') j++;
                spans.add(new TextSpan(lineStart + i, lineStart + j, 0.05 + i * 0.01, 0.05 + row * 0.03,
                        (j - i) * 0.01, 0.02, 0.9));
                i = j;
            }
            lineStart += line.length() + 1;
            row++;
        }
        return spans;
    }

    private static List<DetectedEntity> found(boolean on, String text, String kind) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.contextLayer(on);
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).toList();
    }

    private static final String ROUTING = "AUTOPAY ENROLLMENT\nRouting number: 0723\n04187\nAccount type: checking\n";
    /** The made-up test card 4111 1111 1111 1111, split after its label. */
    private static final String CARD = "CARD ON FILE\nCard number: 41111111\n11111111\nCardholder signature\n";

    @Test
    @DisplayName("a routing number is no kind: neither piece is found as any kind, off or on")
    void routingIsNoKind() {
        for (boolean on : List.of(false, true)) {
            int first = ROUTING.indexOf("0723");
            int last = ROUTING.indexOf("04187") + 5;
            LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
            rules.contextLayer(on);
            List<DetectedEntity> all = rules.detect(List.of(new PageInput(1, ROUTING, words(ROUTING)))).entities();
            assertTrue(all.stream().noneMatch(e -> e.startOffset() < last && first < e.endOffset()), all.toString());
        }
    }

    @Test
    @DisplayName("off: the split card number's pieces wait for a person (CHARACTERS_UNSURE)")
    void off() {
        List<DetectedEntity> pieces = found(false, CARD, "CREDIT_CARD_NUMBER");
        assertEquals(2, pieces.size(), pieces.toString());
        pieces.forEach(e -> assertEquals("CHARACTERS_UNSURE", e.reasonCode()));
    }

    @Test
    @DisplayName("on: the joined value passes Luhn with an issuer: both pieces covered")
    void on() {
        List<DetectedEntity> pieces = found(true, CARD, "CREDIT_CARD_NUMBER");
        assertEquals(2, pieces.size(), pieces.toString());
        pieces.forEach(e -> assertNull(e.reasonCode(), e.toString()));
        assertEquals(List.of("11111111", "41111111"), pieces.stream()
                .map(e -> CARD.substring(e.startOffset(), e.endOffset())).sorted().toList());
    }

    @Test
    @DisplayName("on: a join that fails the check stays with a person")
    void onCheckFails() {
        String text = CARD.replace("\n11111111", "\n11111112");
        List<DetectedEntity> pieces = found(true, text, "CREDIT_CARD_NUMBER");
        assertTrue(pieces.stream().allMatch(e -> "CHARACTERS_UNSURE".equals(e.reasonCode())), pieces.toString());
    }
}
