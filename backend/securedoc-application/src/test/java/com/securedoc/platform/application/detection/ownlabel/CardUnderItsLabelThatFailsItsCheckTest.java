package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The own-label rule's decision for a card under its own card label whose run fails the card check, read or proposed
 * by the AI. Damage (a character inside the run that is no digit) is covered as read; a clean all-digit run goes to a
 * person. Made-up values.
 */
class CardUnderItsLabelThatFailsItsCheckTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    private static PageText row(String text) {
        List<TextSpan> spans = new ArrayList<>();
        double left = 0.08;
        int i = 0;
        while (i < text.length()) {
            if (text.charAt(i) == ' ') {
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && text.charAt(i) != ' ') i++;
            double width = 0.0075 * (i - start) + 0.004;
            spans.add(new TextSpan(start, i, left, 0.30, width, 0.0139, 0.95));
            left += width + 0.006;
        }
        return new PageText(1, 612, 792, text, spans, ExtractionSource.OCR, 0.95);
    }

    private static Outcome card(String text, String value, boolean proposal) {
        PageText page = row(text);
        int start = text.indexOf(value);
        PageWords words = PageWords.fromPageText(page);
        ValuePlace place = ValuePlace.ofText(start, start + value.length());
        return proposal ? OwnLabelRule.evaluateProposal(EntityType.CREDIT_CARD_NUMBER, words, place, TODAY)
                : OwnLabelRule.evaluate(EntityType.CREDIT_CARD_NUMBER, words, place, TODAY);
    }

    @Test
    void aCleanRunThatFailsTheCheckGoesToAPerson() {
        for (boolean proposal : new boolean[] {false, true}) {
            Outcome outcome = card("Credit card number 4111 1111 1111 1121", "4111 1111 1111 1121", proposal);
            assertFalse(outcome.covers(), outcome.toString());
            assertEquals(ReasonCode.SHAPE_NOT_VALID, outcome.reason(), outcome.toString());
        }
    }

    @Test
    void aRunWithALetterReadForADigitIsDamageAndCoveredAsRead() {
        Outcome outcome = card("Credit card number 4111 1111 1111 112O", "4111 1111 1111 112O", false);
        assertTrue(outcome.covers(), outcome.toString());
        assertEquals("Credit card number", outcome.labelWords());
    }

    @Test
    void tooFewDigitsStaysWithAPerson() {
        assertEquals(ReasonCode.SHAPE_NOT_VALID, card("Credit card number 4111 1111 112", "4111 1111 112", false).reason());
    }

    @Test
    void damageMeansACharacterThatIsNoDigit() {
        assertTrue(OwnLabelRule.damagedCardRun("4111 1111 1111 112O"));
        assertTrue(OwnLabelRule.damagedCardRun("4lll 1111 1111 1112"));
        assertFalse(OwnLabelRule.damagedCardRun("4111 1111 1111 1121"), "clean, 16 digits");
        assertFalse(OwnLabelRule.damagedCardRun("4111 1111 1111 1111 12"), "clean, 18 digits: not damage");
        assertFalse(OwnLabelRule.damagedCardRun("4111 1111 112O"), "12 characters: no card length");
    }

    @Test
    void anotherKindUnderItsOwnLabelIsUntouched() {
        PageText page = row("Account number 4111 1111 1111 1121");
        int start = page.text().indexOf("4111");
        ValuePlace place = ValuePlace.ofText(start, page.text().length());
        PageWords words = PageWords.fromPageText(page);
        Outcome outcome = OwnLabelRule.evaluate(EntityType.BANK_ACCOUNT_NUMBER, words, place, TODAY);
        assertSame(outcome, OwnLabelRule.cardUnderItsLabel(EntityType.BANK_ACCOUNT_NUMBER, "4111 1111 1111 112O", words,
                outcome));
    }
}
