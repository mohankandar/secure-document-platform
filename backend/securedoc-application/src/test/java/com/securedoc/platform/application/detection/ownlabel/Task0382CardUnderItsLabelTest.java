package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0382 (spec PAN-ADR-002): the own-label rule's decision for a value the AI or vision proposed as a card. Under its
 * own card label, a run of card length whose check digit fails is covered with the switch on (before: a person,
 * SHAPE_NOT_VALID). Made-up values.
 */
class Task0382CardUnderItsLabelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    @AfterEach
    void reset() {
        OwnLabelRule.labelledCardFailsLuhn(false);
    }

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
    void aProposedCardUnderItsLabelThatFailsTheCheckIsCovered() {
        for (boolean proposal : new boolean[] {false, true}) {
            Outcome off = card("Credit card number 4111 1111 1111 1121", "4111 1111 1111 1121", proposal);
            assertEquals(ReasonCode.SHAPE_NOT_VALID, off.reason(), "switch off: a person, " + off);
            OwnLabelRule.labelledCardFailsLuhn(true);
            Outcome on = card("Credit card number 4111 1111 1111 1121", "4111 1111 1111 1121", proposal);
            assertTrue(on.covers(), "switch on: " + on);
            assertEquals("Credit card number", on.labelWords());
            OwnLabelRule.labelledCardFailsLuhn(false);
        }
    }

    @Test
    void tooFewDigitsOrALetterStaysWithAPerson() {
        OwnLabelRule.labelledCardFailsLuhn(true);
        assertEquals(ReasonCode.SHAPE_NOT_VALID,
                card("Credit card number 4111 1111 112", "4111 1111 112", false).reason());
        Outcome letter = card("Credit card number 4111 1111 1111 112O", "4111 1111 1111 112O", false);
        assertTrue(!letter.covers(), letter.toString());
    }

    @Test
    void anotherKindUnderItsOwnLabelIsUntouched() {
        PageText page = row("Account number 4111 1111 1111 1121");
        int start = page.text().indexOf("4111");
        ValuePlace place = ValuePlace.ofText(start, page.text().length());
        Outcome off = OwnLabelRule.evaluate(EntityType.BANK_ACCOUNT_NUMBER, PageWords.fromPageText(page), place, TODAY);
        OwnLabelRule.labelledCardFailsLuhn(true);
        assertEquals(off, OwnLabelRule.evaluate(EntityType.BANK_ACCOUNT_NUMBER, PageWords.fromPageText(page), place, TODAY));
    }
}
