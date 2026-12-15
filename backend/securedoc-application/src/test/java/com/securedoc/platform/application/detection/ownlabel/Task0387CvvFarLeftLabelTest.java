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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0387 (design chat 13 Dec 20:40; fs1w-34, never-again NA-0046): a two-column card form. The CVV stands under its
 * own "Security code" in the right column; on its row, far left, is the left column's "Expiration". The rule took that
 * label, another kind's, and dropped the CVV, on the rules' path and the vision path alike, and the final check skips a
 * page a person checks: as proposed the CVV was delivered readable. Now a label of another
 * kind far left of the value yields to the value's own label right above it. Word places from the page's OCR; made-up
 * values.
 */
class Task0387CvvFarLeftLabelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final String CVV = "3472";

    /** fs1w-34's card authorization, the rows around the CVV, from the page's OCR. */
    private static Page cardForm(boolean ownLabel) {
        Page p = new Page()
                .line().word("Account", 0.118, 0.187, 0.050, 0.013).word("number", 0.178, 0.190, 0.042, 0.013)
                .word("on", 0.229, 0.193, 0.014, 0.010).word("card", 0.251, 0.193, 0.028, 0.010)
                .word("American", 0.593, 0.187, 0.068, 0.013).word("Express", 0.671, 0.190, 0.059, 0.013)
                .line().word("3790", 0.118, 0.207, 0.033, 0.013).word("802116", 0.161, 0.209, 0.050, 0.013)
                .word("46984", 0.221, 0.212, 0.042, 0.013);
        if (ownLabel) p.word("Security", 0.592, 0.209, 0.058, 0.013).word("code", 0.658, 0.213, 0.028, 0.010);
        return p.line().word("Expiration", 0.116, 0.229, 0.072, 0.013).word(CVV, 0.591, 0.230, 0.033, 0.013)
                .line().word("07/91", 0.115, 0.250, 0.042, 0.013).word("Invoice", 0.589, 0.252, 0.050, 0.013)
                .word("no.", 0.647, 0.256, 0.019, 0.010);
    }

    private static Outcome evaluate(EntityType kind, PageText page, String value) {
        int start = page.text().indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromPageText(page), ValuePlace.ofText(start, start + value.length()),
                TODAY);
    }

    @org.junit.jupiter.api.AfterEach
    void aboveCaptionOnlyOff() {
        OwnLabelRule.aboveCaptionOnly(false);
    }

    /** 737705171435-06's card authorization, the title and the contract row, word places from the page's OCR. */
    private static PageText titleOverContract() {
        return new Page()
                .line().word("Credit", 0.340, 0.126, 0.059, 0.014).word("Card", 0.399, 0.126, 0.047, 0.016)
                .word("Payment", 0.445, 0.126, 0.085, 0.017).word("Authorization", 0.532, 0.127, 0.129, 0.014)
                .line().word("Account", 0.092, 0.159, 0.056, 0.014).word("/", 0.144, 0.159, 0.012, 0.015)
                .word("Contract", 0.152, 0.159, 0.057, 0.013).word("4000", 0.271, 0.159, 0.032, 0.014)
                .word("01234", 0.299, 0.158, 0.032, 0.014).word("5670", 0.326, 0.159, 0.032, 0.014)
                .word("Amount", 0.549, 0.159, 0.056, 0.014).word("$1290.00", 0.664, 0.159, 0.053, 0.014)
                .build();
    }

    @Test
    void aTitleRunningOnAboveTheValueDoesNotOutrankItsOwnCaption() {
        Outcome off = evaluate(EntityType.CREDIT_CARD_NUMBER, titleOverContract(), "4000 01234 5670");
        assertTrue(off.covers(), "switch off: the title's 'Credit Card' covers the contract number: " + off);
        OwnLabelRule.aboveCaptionOnly(true);
        Outcome on = evaluate(EntityType.CREDIT_CARD_NUMBER, titleOverContract(), "4000 01234 5670");
        assertTrue(!on.covers(), "a title is no caption: " + on);
    }

    @Test
    void aCaptionAboveTheValueStillOutranksTheFarLeftLabel() {
        OwnLabelRule.aboveCaptionOnly(true);
        Outcome on = evaluate(EntityType.CVV, cardForm(true).build(), CVV);
        assertTrue(on.covers(), on.toString());
        assertEquals("Security code", on.labelWords());
    }

    @Test
    void theOtherColumnsLabelFarLeftYieldsToTheCvvsOwnLabelAbove() {
        Outcome on = evaluate(EntityType.CVV, cardForm(true).build(), CVV);
        assertTrue(on.covers(), "switch on: " + on);
        assertEquals("Security code", on.labelWords());
    }

    @Test
    void withNoOwnLabelAboveTheFarLeftLabelStillClaimsTheValue() {
        // Nothing changes where the value has no own label above: the label of something else on its row still wins.
        Outcome on = evaluate(EntityType.CVV, cardForm(false).build(), CVV);
        assertTrue(on.dropped(), on.toString());
        assertEquals(DropReason.OTHER_LABEL, on.dropReason());
    }

    @Test
    void theLeftColumnsDateIsStillNoCvv() {
        assertTrue(evaluate(EntityType.CVV, cardForm(true).build(), "07/91").dropped());
    }

    @Test
    void aColumnHeaderFurtherUpDoesNotBeatTheRowsLabelOnItsLeft() {
        // C's second look (21:03): a table with "CVV" heading the column two rows up and the row's own label "Phone"
        // (another kind) far left: only the line right above may beat the row's label, so the outcome is unchanged.
        PageText page = new Page()
                .line().word("Contact", 0.10, 0.20, 0.06, 0.013).word("CVV", 0.60, 0.20, 0.03, 0.013)
                .line().word("Fax", 0.10, 0.22, 0.03, 0.013).word("8812", 0.60, 0.22, 0.033, 0.013)
                .line().word("Phone", 0.10, 0.24, 0.05, 0.013).word(CVV, 0.60, 0.24, 0.033, 0.013)
                .build();
        Outcome o = evaluate(EntityType.CVV, page, CVV);
        assertTrue(o.dropped(), o.toString());
        assertEquals(DropReason.OTHER_LABEL, o.dropReason());
    }

    @Test
    void aCardUnderItsAccountLabelFarLeftIsStillCovered() {
        // The PoC's one regression before narrowing (ts1w-05 card authorization): "Card Acct. No." far left of a card
        // number is the card's own label (DET-14), so it must keep covering with the switch on.
        String card = "5555555555554444";
        PageText page = new Page()
                .line().word("Cardholder", 0.093, 0.1798, 0.0733, 0.0136).word("Card", 0.5492, 0.1798, 0.0353, 0.0136)
                .word("Type", 0.5824, 0.1806, 0.0353, 0.0149).word("Mastercard", 0.6642, 0.1806, 0.0749, 0.0136)
                .line().word("Card", 0.092, 0.2012, 0.0353, 0.0145).word("Acct.", 0.1235, 0.2021, 0.038, 0.0136)
                .word("No.", 0.1599, 0.2033, 0.0257, 0.0116).word(card, 0.2707, 0.1992, 0.1404, 0.0185)
                .word("Exp.", 0.5508, 0.2021, 0.0316, 0.0149)
                .line().word("CVV", 0.092, 0.2227, 0.0326, 0.0145).word("Billing", 0.5508, 0.2236, 0.0428, 0.0136)
                .word("ZIP", 0.5898, 0.2227, 0.0262, 0.0145)
                .build();
        Outcome o = evaluate(EntityType.CREDIT_CARD_NUMBER, page, card);
        assertTrue(o.covers(), String.valueOf(o));
    }

    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page line() {
            if (!text.isEmpty()) text.append('\n');
            return this;
        }

        Page word(String word, double left, double top, double width, double height) {
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, height, 0.95));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
        }
    }
}
