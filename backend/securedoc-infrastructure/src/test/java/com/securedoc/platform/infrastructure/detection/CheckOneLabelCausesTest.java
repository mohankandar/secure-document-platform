package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The label causes of the 10b run, through the rules' reader on a page read with word places. Made-up values.
 * <ul>
 *   <li>{@code card-stops-at-date} (a trial switch, tested both ways): an ACH form's "card number, then MM/YY": the
 *   card's run ends before the date's slash, so the expiry's month is never part of the card value;</li>
 *   <li>the phrase head: "Account Ref." is one label whose last word, "Ref", names the field, so no bank account goes
 *   to a person;</li>
 *   <li>the misread "#": "SSNE" / "SSNNO", OCR's "SSN#" / "SSN No", label the SSN.</li>
 * </ul>
 */
class CheckOneLabelCausesTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    @AfterEach
    void reset() {
        rules.cardStopsAtDate(false);
        rules.cardBorderBar(false);
        rules.licenceAnyFormat(false);
        rules.licenceLetterDash(false);
        OwnLabelRule.finalCoverSpends(false);
        OwnLabelRule.aboveCaptionOnly(false);
        rules.cardStrayDot(false);
        rules.strayMark(false);
        rules.cardColumnGap(false);
        rules.cardCutTail(false);
    }

    // --- card-cut-tail: a last group glued on by a dot and cut short is decided by the card's own label --------------

    @Test
    void aCardWhoseLastGroupTheReadingCutShortIsCoveredAsReadUnderItsCardLabel() {
        String text = "New card number Card type\n6011 1111 1111.1 Discover";
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "switch off: nothing (12 digits before the dot)");
        rules.strayMark(true);
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "the stray-mark join takes only a strong card");
        rules.cardCutTail(true);
        // The run fails the check but shows damage (the dot), so its own label covers it as read
        // (OwnLabelRule.cardUnderItsLabel, as for any damaged card run under its label).
        assertEquals("CREDIT_CARD_NUMBER=6011 1111 1111.1@0.95", found(text, "CREDIT_CARD_NUMBER"));
    }

    @Test
    void aGluedRunThatFailsTheCheckUnderItsCardLabelIsDecidedByItNotDropped() {
        rules.strayMark(true);
        rules.cardCutTail(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111.1112@0.95",
                found("Card number 4111 1111 1111.1112", "CREDIT_CARD_NUMBER"), "a misread digit");
        // A strong card is covered as the stray-mark join already does: unchanged.
        assertEquals("CREDIT_CARD_NUMBER=6011 1111 1111.1117@0.95",
                found("Card number 6011 1111 1111.1117", "CREDIT_CARD_NUMBER"));
    }

    @Test
    void aCutTailNeedsTheCardsOwnLabelAndNoOtherAndEndsTheValue() {
        rules.cardCutTail(true);
        assertEquals("", found("Reference 6011 1111 1111.1", "CREDIT_CARD_NUMBER"), "no card label");
        assertEquals("", found("Card number\nAccount no. 6011 1111 1111.1", "CREDIT_CARD_NUMBER"), "another label");
        assertEquals("", found("Card number 6011 1111 1111.1 2", "CREDIT_CARD_NUMBER"), "a digit follows on its row");
        assertEquals("", found("Card number 6011 1111.1", "CREDIT_CARD_NUMBER"), "too few digits");
        assertEquals("", found("Card total 1 234 567.89", "CREDIT_CARD_NUMBER"), "an amount: groups under 3 digits");
        assertEquals("", found("Card number 6011.1111.1111.1", "CREDIT_CARD_NUMBER"), "more than one dot");
    }

    // --- card-column-gap: a card run never joins two columns' digits ------------------------------------------------

    /** A card-update form: "Old card ending 4111" on the left, a rewards number in the right column, on one OCR row. */
    private String oldCardBesideRewards() {
        String text = "Old card Rewards no.\nending 4111 1111 1111 1111 1112";
        double[] lefts = {0.08, 0.12, 0.55, 0.62, 0.08, 0.14, 0.55, 0.60, 0.65, 0.70};
        List<TextSpan> spans = new ArrayList<>();
        int word = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == ' ' || text.charAt(i) == '\n') continue;
            int start = i;
            while (i < text.length() && text.charAt(i) != ' ' && text.charAt(i) != '\n') i++;
            double top = start < text.indexOf('\n') ? 0.10 : 0.13;
            spans.add(new TextSpan(start, i, lefts[word++], top, 0.0075 * (i - start) + 0.004, 0.0139, 0.95));
        }
        StringBuilder all = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text, spans))).entities()) {
            if (e.entityType().equals("CREDIT_CARD_NUMBER")) all.append(text, e.startOffset(), e.endOffset());
        }
        return all.toString();
    }

    @Test
    void anOldCardsLastFourAndTheNextColumnsNumberAreNoCard() {
        assertEquals("4111 1111 1111 1111", oldCardBesideRewards(), "switch off: the two columns join and pass the check");
        rules.cardColumnGap(true);
        assertEquals("", oldCardBesideRewards(), "the rewards number alone fails the check");
    }

    @Test
    void aCardWhoseGroupsStandApartAsUsualIsStillOneRun() {
        rules.cardColumnGap(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95",
                found("Credit card number 4111 1111 1111 1111 12/27", "CREDIT_CARD_NUMBER"));
        assertEquals("CREDIT_CARD_NUMBER=3714 496353 98431@0.95", found("Amex No. 3714 496353 98431", "CREDIT_CARD_NUMBER"));
    }

    // --- card-stops-at-date -------------------------------------------------------------------------------------------

    @Test
    void underTask0382TheCardTookTheExpirysMonthAndNowStopsAtTheSlash() {
        String text = "Credit card number 4111 1111 1111 1111 12/27";
        // Switch off: the run glued to the month is cut back to the card before the next column (built in).
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95", found(text, "CREDIT_CARD_NUMBER"),
                "switch off: the month is not in the card value");
        rules.cardStopsAtDate(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95", found(text, "CREDIT_CARD_NUMBER"));
    }

    @Test
    void withoutTask0382TheCardWasMissedAndIsNowFound() {
        String text = "Credit card number 4111 1111 1111 1111 12/27";
        // Switch off: the 18-digit run is no card, but its leading 16 digits are (the card before the next column).
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95", found(text, "CREDIT_CARD_NUMBER"),
                "switch off: the card before the month is read");
        rules.cardStopsAtDate(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95", found(text, "CREDIT_CARD_NUMBER"));
    }

    @Test
    void aCardWithNoDateGluedOnIsUntouched() {
        for (String text : List.of("Credit card number 4111 1111 1111 1111 exp 12/27",
                "Credit card number 4111 1111 1111 1111", "Card 4111 1111 1111 1111\nExp 12/27")) {
            String off = found(text, "CREDIT_CARD_NUMBER");
            rules.cardStopsAtDate(true);
            assertEquals(off, found(text, "CREDIT_CARD_NUMBER"), text);
            rules.cardStopsAtDate(false);
        }
    }

    /** C's look 01:11: a slash glued to the run never cuts it; the switch never loses a find. */
    @Test
    void aSlashGluedToTheCardNeverCutsIt() {
        for (String text : List.of("Card 4111111111111111/12", "Card 4111 1111 1111 1111/Visa", "Card 4111-1111-1111-1111 /12")) {
            String off = found(text, "CREDIT_CARD_NUMBER");
            rules.cardStopsAtDate(true);
            assertEquals(off, found(text, "CREDIT_CARD_NUMBER"), text);
            rules.cardStopsAtDate(false);
        }
        rules.cardStopsAtDate(true);
        assertEquals("CREDIT_CARD_NUMBER=4111111111111111@0.95", found("Card 4111111111111111/12", "CREDIT_CARD_NUMBER"));
    }

    @Test
    void aWholeCardWithAShortLastGroupBeforeASlashIsNeverCut() {
        // C's re-look 01:21: a 14-digit card printed 4-4-4-2 (a Luhn-valid test number) with a slash glued after it.
        String text = "Card 3056 9309 0259 04/Diners";
        String off = found(text, "CREDIT_CARD_NUMBER");
        rules.cardStopsAtDate(true);
        assertEquals(off, found(text, "CREDIT_CARD_NUMBER"));
        assertEquals("CREDIT_CARD_NUMBER=3056 9309 0259 04@0.95", off);
    }

    // --- card-border-bar (design chat 15 Dec 01:47; B's Lambda case) -------------------------------------------------

    @Test
    void aLoneBarBeforeAContractNumberIsABorderNotACardDigit() {
        // As on B's page: the title over the number, "Account / Contract" far left of the rule line (0387 then lets the
        // line above label the value), and the rule line read as a lone "|" right before the number.
        String text = " ".repeat(11) + "Credit Card Payment Authorization\nAccount / Contract    | 123-456789-012";
        String off = found(text, "CREDIT_CARD_NUMBER");
        rules.cardBorderBar(true);
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "on: 12 digits, no card (off: " + off + ")");
        assertNotEquals("", off, "switch off: '|' read as a 1 makes a 13-digit card run under the title's card label");
    }

    @Test
    void aLoneBarBeforeACardLeavesTheWholeCard() {
        rules.cardBorderBar(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95", found("Card | 4111 1111 1111 1111", "CREDIT_CARD_NUMBER"));
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95", found("Card 4111 1111 1111 1111 |", "CREDIT_CARD_NUMBER"));
        rules.cardBorderBar(false);
        String off = found("Card 4111 1111 1111 1111", "CREDIT_CARD_NUMBER");
        rules.cardBorderBar(true);
        assertEquals(off, found("Card 4111 1111 1111 1111", "CREDIT_CARD_NUMBER"), "no lone glyph: unchanged");
    }

    // --- licence-any-format (design chat 15 Dec 04:27; the work10c leak, ts1w-29) -------------------------------------

    @Test
    void aLicenceReadOneCharacterOffGoesToAPersonNeverCovered() {
        // A New Hampshire licence (2 digits, 3 letters, 5 digits) written by hand, read 3+2+5: no state's format.
        String text = "Operator License No.: 123AB45678";
        assertEquals("", found(text, "DRIVERS_LICENSE_NUMBER"), "switch off: no candidate at all (the leak)");
        rules.licenceAnyFormat(true);
        assertEquals("DRIVERS_LICENSE_NUMBER=123AB45678@0.7", found(text, "DRIVERS_LICENSE_NUMBER"), "on: a person, never a cover");
        // Lambda's other read of the same row, with a stray dash: 3+3+3.
        assertEquals("DRIVERS_LICENSE_NUMBER=123ABC456@0.7", found("Operator License No.: - 123ABC456", "DRIVERS_LICENSE_NUMBER"));
    }

    @Test
    void anotherKindsLabelSendsALicenceLikeValueToAPerson() {
        rules.licenceAnyFormat(true);
        // The page names a licence elsewhere, so licence candidates are read; this value's own label is another field's.
        String text = "Driver License\n\n\n\n\nContract No.: 123AB45678";
        assertEquals("DRIVERS_LICENSE_NUMBER=123AB45678@0.7", found(text, "DRIVERS_LICENSE_NUMBER"), "a person, never a cover");
        rules.licenceAnyFormat(false);
        assertEquals("", found(text, "DRIVERS_LICENSE_NUMBER"), "no state's format: no candidate");
    }

    @Test
    void onlyLicenceLikeValuesAreTaken() {
        rules.licenceAnyFormat(true);
        // Four letters (more than 3), three digits (fewer than 4), and an SSN or a phone's shape are never licence-like.
        for (String value : List.of("12ABCD5678", "A1B2C3", "123-45-6789", "555-123-4567")) {
            assertEquals("", found("Operator License No.: " + value, "DRIVERS_LICENSE_NUMBER"), value);
        }
        // A known state format is unchanged: still a valid licence under its label.
        rules.licenceAnyFormat(false);
        String off = found("Operator License No.: D1234567", "DRIVERS_LICENSE_NUMBER");
        rules.licenceAnyFormat(true);
        assertEquals(off, found("Operator License No.: D1234567", "DRIVERS_LICENSE_NUMBER"));
    }

    // --- licence-letter-dash ---------------------------------------------------------

    @Test
    void aLicenceWrittenWithADashAfterItsLetterIsCoveredUnderItsLicenceLabel() {
        // A handwritten licence, a letter and four digit groups, then the licence class.
        String text = "Drivers License Number: A-123-456-789-012 CD";
        assertEquals("", found(text, "DRIVERS_LICENSE_NUMBER"), "switch off: no candidate at all (the miss)");
        rules.licenceLetterDash(true);
        assertEquals("DRIVERS_LICENSE_NUMBER=A-123-456-789-012@0.95", found(text, "DRIVERS_LICENSE_NUMBER"));
    }

    @Test
    void aDashedFileNumberWithNoLicenceLabelIsNeverTaken() {
        rules.licenceLetterDash(true);
        for (String text : List.of("Escrow File No.: AB-123456", "Invoice AB-1234567", "Ticket: A-123-456-789-012")) {
            assertEquals("", found(text, "DRIVERS_LICENSE_NUMBER"), text);
        }
    }

    @Test
    void aDashedValueInNoLicenceFormatIsNotTakenUnderALicenceLabel() {
        rules.licenceLetterDash(true);
        // Three letters take exactly six digits; seven fit no state.
        assertEquals("", found("Driver License: ABC-1234567", "DRIVERS_LICENSE_NUMBER"));
    }

    // --- above-caption-only ---------------------------------------------------------

    /** A two-column form: the page's title centred over the value; the value's own caption in the left column. */
    private static final String TITLE_OVER_CONTRACT = " ".repeat(14) + "Credit Card Payment Authorization\n"
            + "Account / Contract    4000 01234 5670" + " ".repeat(8) + "Amount $1290.00";

    @Test
    void aTitleCentredOverAContractNumberIsNoCardLabel() {
        assertEquals("CREDIT_CARD_NUMBER=4000 01234 5670@0.95", found(TITLE_OVER_CONTRACT, "CREDIT_CARD_NUMBER"),
                "switch off: the title's 'Credit Card' covered the contract number (the wrong cover)");
        OwnLabelRule.aboveCaptionOnly(true);
        // The title still names a card on the page, and the value's own caption names a contract: a person decides.
        assertEquals("CREDIT_CARD_NUMBER=4000 01234 5670@0.7", found(TITLE_OVER_CONTRACT, "CREDIT_CARD_NUMBER"));
    }

    // --- a label is spent only by a value near it --------------------------------------------------------------------

    @Test
    void aRoutingNumberInTheOtherColumnDoesNotSpendTheAccountLabel() {
        // An ACH form's two columns: the routing number under its caption on the left; "Acct. No." on the same row in the
        // right column, over the account number.
        String text = "ABA/Routing\n021000021" + " ".repeat(16) + "Acct. No.\n" + " ".repeat(18) + "31004215566";
        String found = found(text, "BANK_ACCOUNT_NUMBER");
        assertTrue(found.contains("BANK_ACCOUNT_NUMBER=31004215566@0.95"), "the account under its caption is covered: " + found);
    }

    @Test
    void aValueRightBesideTheLabelStillSpendsIt() {
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.95", found("Acct. No. 31004215566\n77788899900", "BANK_ACCOUNT_NUMBER"),
                "the number beside the label takes it; the number under it gets no label");
    }

    // --- a label phrase is named by its last word ----------------------------------------------------------------------

    @Test
    void anAccountRefIsAReferenceNotABankAccount() {
        String text = "Account Ref.\n31004215566"; // a statement table's column header over the number (10b)
        assertEquals("", found(text, "BANK_ACCOUNT_NUMBER"));
    }

    @Test
    void whenTheOwnLabelIsTheHeadItCovers() {
        String text = "Ref Account\n31004215566";
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.95", found(text, "BANK_ACCOUNT_NUMBER"));
    }

    @Test
    void twoLabelsNotPrintedAsOnePhraseAreNotReadByAHead() {
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", found("Account / Ref\n31004215566", "BANK_ACCOUNT_NUMBER"),
                "alternatives: two labels, a person");
        assertEquals("", found("Account Number\nRef\n31004215566", "BANK_ACCOUNT_NUMBER"), "the reference right above labels it");
    }

    /** A head naming another sensitive kind frees nothing: a person decides. */
    @Test
    void aHeadOfAnotherSensitiveKindKeepsTheValueWithAPerson() {
        String text = "Routing Account\n021000021";
        assertEquals("BANK_ROUTING_NUMBER=021000021@0.7", found(text, "BANK_ROUTING_NUMBER"));
        assertEquals("BANK_ACCOUNT_NUMBER=021000021@0.7", found(text, "BANK_ACCOUNT_NUMBER"));
    }

    /** C's look 01:11 (b): a card passing its own check is never freed by a rule-out head. */
    @Test
    void aCardPassingLuhnIsNotFreedByARuleOutHead() {
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.7", found("Card Ref\n4111 1111 1111 1111", "CREDIT_CARD_NUMBER"));
    }

    // --- a misread "#" or "No" after a label abbreviation --------------------------------------------------------------

    @Test
    void ssnHashReadAsALetterLabelsTheSsn() {
        for (String text : List.of("Co-Owner SSNE 412-55-7531", "SSNI: 412-55-7531", "SSNNO 412-55-7531")) {
            assertEquals("SSN=412-55-7531@0.95", found(text, "SSN"), text);
        }
    }

    @Test
    void onlyAVowelFreeLabelAbbreviationIsRead() {
        assertEquals(List.of("SSN#", "DLI", "DLNO", "PINE", "POPE", "BORNE", "Ssne", "SSNEE", "SSN", "No:"),
                PageWords.fromText("SSNE DLI DLNO PINE POPE BORNE Ssne SSNEE SSNNO:").words().stream()
                        .map(PageWord::text).toList());
    }

    @Test
    void aWordLikePineStaysAWord() {
        String text = "PINE 4471";
        String off = found(text, "PIN");
        assertEquals(off, found(text, "PIN"));
    }

    /** The page with each word at its own place on its line (a page read with word places), as Task0382's test. */
    // --- final-cover-spends (work10c cause 2) -------------------------------------------------------------------------

    /** The finished page: the CVV beside its label is covered (gone from the text); a short number starts the row below. */
    private static final String FINISHED = "Card Verification Value\n123";
    /** Right after "Card Verification Value" on its row (the label ends at 0.2615 of the page). */
    private static final OwnLabelRule.Cover CVV_BESIDE =
            new OwnLabelRule.Cover(1, com.securedoc.platform.domain.finding.EntityType.CVV, 0.27, 0.10, 0.03, 0.0139);

    private String foundWithCovers(List<OwnLabelRule.Cover> covers) {
        return OwnLabelRule.withCovers(covers, () -> found(FINISHED, "CVV"));
    }

    @Test
    void aFreeLookingLabelOnTheFinishedPageReachesTheRowBelowWithTheSwitchOff() {
        assertEquals("CVV=123@0.95", foundWithCovers(List.of(CVV_BESIDE)), "switch off: the covers are not looked at");
    }

    @Test
    void aCoverOfTheLabelsOwnKindBesideItSpendsTheLabel() {
        OwnLabelRule.finalCoverSpends(true);
        assertEquals("", foundWithCovers(List.of(CVV_BESIDE)));
    }

    @Test
    void aCoverOfAnotherKindOnAnotherRowOrFarAwayDoesNotSpendIt() {
        OwnLabelRule.finalCoverSpends(true);
        var card = com.securedoc.platform.domain.finding.EntityType.CREDIT_CARD_NUMBER;
        var cvv = com.securedoc.platform.domain.finding.EntityType.CVV;
        assertEquals("CVV=123@0.95", foundWithCovers(List.of(new OwnLabelRule.Cover(1, card, 0.27, 0.10, 0.03, 0.0139))),
                "another kind");
        assertEquals("CVV=123@0.95", foundWithCovers(List.of(new OwnLabelRule.Cover(1, cvv, 0.27, 0.16, 0.03, 0.0139))),
                "another row");
        assertEquals("CVV=123@0.95", foundWithCovers(List.of(new OwnLabelRule.Cover(1, cvv, 0.60, 0.10, 0.03, 0.0139))),
                "beyond the near distance");
        assertEquals("CVV=123@0.95", foundWithCovers(List.of(new OwnLabelRule.Cover(2, cvv, 0.27, 0.10, 0.03, 0.0139))),
                "another page");
    }

    @Test
    void outsideTheFinalCheckNoCoversAreKnownSoNothingChanges() {
        OwnLabelRule.finalCoverSpends(true);
        assertEquals("CVV=123@0.95", found(FINISHED, "CVV"));
    }

    @Test
    void aCoverBeforeTheLabelSpendsItToo() {
        // "1234 (Card Verification Value)": the value before its label (ts1w-51's ACH page).
        OwnLabelRule.finalCoverSpends(true);
        String text = "     Card Verification Value\n     123";
        // Five leading spaces put the label at 0.18 of the page; the cover ends 0.02 before it.
        var before = new OwnLabelRule.Cover(1, com.securedoc.platform.domain.finding.EntityType.CVV, 0.13, 0.10, 0.03,
                0.0139);
        String off = found(text, "CVV");
        assertNotEquals("", off, "the label reaches the row below without the cover");
        assertEquals("", OwnLabelRule.withCovers(List.of(before), () -> found(text, "CVV")));
    }

    // --- stray-mark: one stray mark inside a card or SSN run ------------------------------------------------------------

    @Test
    void aCardWithAStrayColonAfterAGroupIsFoundUnderItsCardLabel() {
        // An American Express card, OCR's colon after its first group.
        String text = "Amex No. 3714: 496353 98431 Exp. 09/28";
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "switch off: no card run (the miss)");
        rules.cardStrayDot(true);
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "the dot fix leaves a colon out");
        rules.strayMark(true);
        assertEquals("CREDIT_CARD_NUMBER=3714: 496353 98431@0.95", found(text, "CREDIT_CARD_NUMBER"));
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111' 1111@0.95", found("Card number 4111 1111 1111' 1111",
                "CREDIT_CARD_NUMBER"), "an apostrophe after a group");
    }

    @Test
    void theStrayMarkRuleKeepsEveryCaseOfTheDotFix() {
        rules.strayMark(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111. 1111 1111@0.95",
                found("Deposit paid by card 4111 1111. 1111 1111 on 03/14/2026", "CREDIT_CARD_NUMBER"));
        assertEquals("CREDIT_CARD_NUMBER=6011 1111 1111.1117@0.95",
                found("New card number Card type\n6011 1111 1111.1117 Discover", "CREDIT_CARD_NUMBER"));
        assertEquals("", found("Card number 4111 1111 1111.1112", "CREDIT_CARD_NUMBER"), "the card check fails");
        assertFalse(found("Card number 4111 1111 1111 11.11", "CREDIT_CARD_NUMBER").contains("11.11"),
                "no join across an amount's cents");
        assertEquals("", found("Reference 4111 1111. 1111 1111", "CREDIT_CARD_NUMBER"), "no label");
        assertEquals("", found("Card number 4111 1111. 1111 1111: 22", "CREDIT_CARD_NUMBER"), "more digits follow");
    }

    @Test
    void aRunWithTwoMarksOrACommaBetweenDigitsIsNoCard() {
        rules.strayMark(true);
        assertEquals("", found("Amex No. 3714: 4963.53 98431", "CREDIT_CARD_NUMBER"), "two marks");
        assertEquals("", found("Card number 4111 1111 1111,1111", "CREDIT_CARD_NUMBER"), "a comma joins an amount");
        assertEquals("", found("Ref. 3714: 496353 98431", "CREDIT_CARD_NUMBER"), "no card label");
    }

    @Test
    void aColonJoiningARewardsNumberToTheNextFieldsDigitsIsNoCard() {
        // A 16-digit rewards number that fails the card check, then the next column's score: the 19-digit join passes it.
        rules.strayMark(true);
        assertEquals("", found("Store rewards no. Pre-screen score\n4111 1111: 1111 1112 019", "CREDIT_CARD_NUMBER"));
        assertEquals("CREDIT_CARD_NUMBER=4111 1111: 1111 1112 019@0.95",
                found("Card number\n4111 1111: 1111 1112 019", "CREDIT_CARD_NUMBER"), "the same join under a card label");
    }

    @Test
    void anSsnWithOneSeparatorReadAsAColonIsFoundUnderItsSsnLabel() {
        String text = "SSN: 123-45:6789";
        assertEquals("", found(text, "SSN"), "switch off: no SSN shape (the miss)");
        rules.strayMark(true);
        assertEquals("SSN=123-45:6789@0.95", found(text, "SSN"));
        assertEquals("SSN=123:45-6789@0.95", found("Social Security No. 123:45-6789", "SSN"));
    }

    @Test
    void aColonSsnShapeNeedsTheSsnsOwnLabel() {
        rules.strayMark(true);
        assertEquals("", found("Ticket 123-45:6789", "SSN"), "no label");
        assertEquals("", found("Phone 123-45:6789", "SSN"), "another kind's label");
        assertEquals("", found("SSN: 923-45:6789", "SSN"), "a 9xx is an ITIN's");
        assertEquals("", found("SSN: 123-45:67:89", "SSN"), "two marks");
    }

    // --- card-stray-dot (work10c cause 4) ------------------------------------------------------------------------------

    @Test
    void aCardBrokenByAStrayDotIsFoundUnderItsCardLabel() {
        String text = "Deposit paid by card 4111 1111. 1111 1111 on 03/14/2026";
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "switch off: no card run");
        rules.cardStrayDot(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111. 1111 1111@0.95", found(text, "CREDIT_CARD_NUMBER"));
    }

    @Test
    void aCardWhoseLastGroupOcrGluedOnWithADotIsFoundUnderItsCardLabel() {
        // A card-update form: OCR read a dot in place of the space before the card's last group.
        String text = "New card number Card type\n6011 1111 1111.1117 Discover";
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "switch off: no card run");
        rules.cardStrayDot(true);
        assertEquals("CREDIT_CARD_NUMBER=6011 1111 1111.1117@0.95", found(text, "CREDIT_CARD_NUMBER"));
    }

    @Test
    void aGluedDotJoinsOnlyAStrongCardBetweenTwoFourDigitGroups() {
        rules.cardStrayDot(true);
        assertEquals("", found("Card number 4111 1111 1111.1112", "CREDIT_CARD_NUMBER"), "the card check fails");
        assertEquals("", found("Card number 8800 1234 5678.9010", "CREDIT_CARD_NUMBER"), "no issuer's prefix");
        // Not joined; under its card label the run before the dot fails the card check and goes to a person.
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 111@0.7",
                found("Card number 4111 1111 1111 111.1", "CREDIT_CARD_NUMBER"), "a dot after 3 digits");
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 11@0.7",
                found("Card number 4111 1111 1111 11.11", "CREDIT_CARD_NUMBER"), "an amount's cents");
    }

    @Test
    void aJoinedRunIsNeverCoveredOnItsShapeAlone() {
        rules.cardStrayDot(true);
        assertEquals("", found("Reference 4111 1111. 1111 1111", "CREDIT_CARD_NUMBER"), "no label");
        assertEquals("", found("Routing number 4111 1111. 1111 1111", "CREDIT_CARD_NUMBER"), "another kind's label");
    }

    @Test
    void underALabelTheCardOwnsTodayTheJoinedRunIsDecidedAsTheWholeCardIs() {
        // "Account No." is a card's own label for the rule today ("Account No. 4111 1111 1111 1111" is covered).
        String whole = found("Account No. 4111 1111 1111 1111", "CREDIT_CARD_NUMBER").replaceAll(".*@", "");
        rules.cardStrayDot(true);
        assertEquals(whole, found("Account No. 4111 1111. 1111 1111", "CREDIT_CARD_NUMBER").replaceAll(".*@", ""));
    }

    @Test
    void aJoinedRunMustPassLuhnAndEndAtTheRowsValueEnd() {
        rules.cardStrayDot(true);
        assertEquals("", found("Card number 4111 1111. 1111 1112", "CREDIT_CARD_NUMBER"), "Luhn fails");
        assertEquals("", found("Card number 4111 1111. 1111 1111: 22", "CREDIT_CARD_NUMBER"), "more digits follow");
    }

    @Test
    void aColonOrADotAfterAShortGroupNeverJoins() {
        rules.cardStrayDot(true);
        assertEquals("", found("Card number 4111 1111: 1111 1111", "CREDIT_CARD_NUMBER"), "a colon (part 2 closed)");
        assertEquals("", found("Card number 4111 111. 11111 1111", "CREDIT_CARD_NUMBER"), "a dot after 3 digits");
    }

    @Test
    void aCardFoundTodayIsUntouched() {
        for (String text : List.of("Credit card number 4111 1111 1111 1111", "Card 4111-1111-1111-1111. Thank you")) {
            String off = found(text, "CREDIT_CARD_NUMBER");
            rules.cardStrayDot(true);
            assertEquals(off, found(text, "CREDIT_CARD_NUMBER"), text);
            rules.cardStrayDot(false);
        }
    }

    private String found(String text, String kind) {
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
                // A space at a line's start or after another space moves on by 0.02 of the page (a column gap); one space
                // between words keeps the words' usual spacing.
                if (i == 0 || text.charAt(i - 1) == ' ' || text.charAt(i - 1) == '\n') left += 0.02;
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
            if (!kind.equals(e.entityType())) continue;
            if (!all.isEmpty()) all.append(' ');
            all.append(e.entityType()).append('=').append(text, e.startOffset(), e.endOffset())
                    .append('@').append(e.confidence());
        }
        return all.toString();
    }
}
