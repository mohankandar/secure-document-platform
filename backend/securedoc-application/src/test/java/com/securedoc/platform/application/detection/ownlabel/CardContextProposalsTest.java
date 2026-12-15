package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (ts1w-05's card imprint slip): the AI's proposal of a strong card with a card word within two lines gets the step
 * the rules' own reading already has ({@code card-context-words}). Made-up values (a public test card number).
 */
class CardContextProposalsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final String CARD = "5555 5555 5555 4444";

    @AfterEach
    void off() {
        OwnLabelRule.cardContextProposals(false);
    }

    private static Outcome proposal(String page) {
        int at = page.indexOf(CARD);
        return OwnLabelRule.evaluateProposal(EntityType.CREDIT_CARD_NUMBER, PageWords.fromText(page),
                ValuePlace.ofText(at, at + CARD.length()), TODAY);
    }

    private static final String SLIP = "SALES DRAFT CARDHOLDER COPY\n" + CARD + "\nPAT SAMPLE\nAMOUNT $ 1200.00\n";

    @Test
    void offHeldForAPersonAsBefore() {
        Outcome o = proposal(SLIP);
        assertFalse(o.covers(), o.toString());
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, o.reason());
    }

    @Test
    void onACardWordOnTheLineAboveCoversIt() {
        OwnLabelRule.cardContextProposals(true);
        Outcome o = proposal(SLIP);
        assertTrue(o.covers(), o.toString());
        assertEquals("cardholder copy", o.labelWords());
    }

    @Test
    void onACardWordThreeLinesAwayDoesNot() {
        OwnLabelRule.cardContextProposals(true);
        Outcome o = proposal("SALES DRAFT CARDHOLDER COPY\nBLUE HARBOR CLUB\nMERCHANT COPY\nSTORE 12\n" + CARD + "\nPAT SAMPLE\n");
        assertFalse(o.covers(), o.toString());
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, o.reason());
    }
}
