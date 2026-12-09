package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0313 (b) (design chat 9 Dec 12:32/13:00): {@code securedoc.detection.date-role.enabled} in the own-label rule's
 * reader. On: a date with a role label beside it (expiry, issue, validity; 4a/4b on a card's page) is never a date of
 * birth, and a card number's digit run ends before the expiry date on its line. Off (the default): as before. Made-up
 * pages and values.
 */
class Task0313DateRoleRulesTest {

    /** Word boxes from the text: one row a line, a character 0.01 wide. */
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
        rules.dateRole(on);
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).toList();
    }

    private static boolean at(String text, List<DetectedEntity> found, String value) {
        int start = text.indexOf(value);
        return found.stream().anyMatch(e -> e.startOffset() < start + value.length() && start < e.endOffset());
    }

    /** An ID card's front: its expiry under a role caption in three languages, its birth date under its own. */
    private static final String ID_CARD = "DOCUMENTO NACIONAL DE IDENTIDAD\n"
            + "Fecha de nacimiento\n"
            + "14.07.1983\n"
            + "Valido hasta / Gultig bis / Geldig tot\n"
            + "11.02.2025\n";

    /** A licence whose dates carry only the card's field codes. */
    private static final String LICENCE = "CARTEIRA NACIONAL DE HABILITACAO\n"
            + "3 14/07/1983\n"
            + "4a 02/05/2015\n"
            + "4b 02/05/2025\n";

    private static final String CARD_FORM = "Card number 4111 1111 1111 1111 08/25\nCardholder Sample\n";

    @Test
    @DisplayName("on: the expiry under 'Válido hasta' is no date of birth; the birth date under its own label stays covered")
    void idCardExpiryOn() {
        List<DetectedEntity> dobs = found(true, ID_CARD, "DATE_OF_BIRTH");
        assertFalse(at(ID_CARD, dobs, "11.02.2025"), "the expiry: " + dobs);
        assertTrue(dobs.stream().anyMatch(e -> ID_CARD.substring(e.startOffset(), e.endOffset()).equals("14.07.1983")
                && e.reasonCode() == null), "the birth date, covered: " + dobs);
    }

    @Test
    @DisplayName("on: on a licence's page, the dates at 4a and 4b are no date of birth")
    void licenceFieldCodesOn() {
        List<DetectedEntity> dobs = found(true, LICENCE, "DATE_OF_BIRTH");
        assertFalse(at(LICENCE, dobs, "02/05/2015"), "4a: " + dobs);
        assertFalse(at(LICENCE, dobs, "02/05/2025"), "4b: " + dobs);
    }

    @Test
    @DisplayName("on: the 4a/4b codes count only on a card's page")
    void fieldCodesNeedACardTitle() {
        String page = "Payment schedule\n4a 02/05/2015\n";
        assertEquals(found(false, page, "DATE_OF_BIRTH"), found(true, page, "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("on: a card number's run ends before the expiry date on its line; off: as before")
    void cardRunEndsBeforeTheDate() {
        List<DetectedEntity> on = found(true, CARD_FORM, "CREDIT_CARD_NUMBER");
        assertFalse(on.isEmpty(), "the card number is still found");
        int expiry = CARD_FORM.indexOf("08/25");
        assertTrue(on.stream().allMatch(e -> e.endOffset() <= expiry), "nothing of the expiry: " + on);
        assertTrue(on.stream().anyMatch(e -> CARD_FORM.substring(e.startOffset(), e.endOffset())
                .replace(" ", "").equals("4111111111111111")), "the whole card number: " + on);
    }

    @Test
    @DisplayName("off (the default): the reader is unchanged; a default adapter is off")
    void offIsTheDefault() {
        LocalRuleBasedDetectionAdapter defaults = new LocalRuleBasedDetectionAdapter();
        for (String page : List.of(ID_CARD, LICENCE, CARD_FORM)) {
            assertEquals(found(false, page, "DATE_OF_BIRTH"), defaults.detect(List.of(new PageInput(1, page, words(page))))
                    .entities().stream().filter(e -> e.entityType().equals("DATE_OF_BIRTH")).toList());
        }
    }
}
