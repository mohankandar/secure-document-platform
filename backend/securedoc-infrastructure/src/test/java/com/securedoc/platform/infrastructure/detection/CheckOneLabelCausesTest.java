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
 * Check 1 of the 10b run (design chat 15 Dec 00:17 and 00:47), three switches, default off, each tested both ways through
 * the rules' reader on a page read with word places. Made-up values.
 * <ul>
 *   <li>{@code card-stops-at-date} (cause 1 B): an ACH form's "card number, then MM/YY": the card's run ends before the
 *   date's slash, so the expiry's month is never part of the card value;</li>
 *   <li>{@code label-phrase-head} (cause 1 A): "Account Ref." is one label whose last word, "Ref", names the field: no
 *   bank account for a person (TWO_LABELS_CLAIM) any more;</li>
 *   <li>{@code label-hash-misread} (cause 3): "SSNE" / "SSNNO", OCR's "SSN#" / "SSN No", label the SSN.</li>
 * </ul>
 */
class CheckOneLabelCausesTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    @AfterEach
    void reset() {
        OwnLabelRule.labelledCardFailsLuhn(false);
        OwnLabelRule.labelPhraseHead(false);
        PageWords.labelHashMisread(false);
        rules.cardStopsAtDate(false);
        rules.cardBorderBar(false);
        rules.licenceAnyFormat(false);
        OwnLabelRule.nearLabelBefore(false);
        OwnLabelRule.spentLabel(false);
        OwnLabelRule.spentLabelNear(false);
        OwnLabelRule.finalCoverSpends(false);
        rules.cardStrayDot(false);
    }

    // --- card-stops-at-date -------------------------------------------------------------------------------------------

    @Test
    void underTask0382TheCardTookTheExpirysMonthAndNowStopsAtTheSlash() {
        OwnLabelRule.labelledCardFailsLuhn(true);
        String text = "Credit card number 4111 1111 1111 1111 12/27";
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111 12", found(text, "CREDIT_CARD_NUMBER").replaceAll("@.*", ""),
                "switch off: the month is in the card value");
        rules.cardStopsAtDate(true);
        assertEquals("CREDIT_CARD_NUMBER=4111 1111 1111 1111@0.95", found(text, "CREDIT_CARD_NUMBER"));
    }

    @Test
    void withoutTask0382TheCardWasMissedAndIsNowFound() {
        String text = "Credit card number 4111 1111 1111 1111 12/27";
        assertEquals("", found(text, "CREDIT_CARD_NUMBER"), "switch off: the 18-digit run is no card, nothing is read");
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
        OwnLabelRule.labelledCardFailsLuhn(true);
        OwnLabelRule.nearLabelBefore(true);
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
    void anotherKindsLabelOrNoneDropsItAsToday() {
        rules.licenceAnyFormat(true);
        // The page names a licence elsewhere, so licence candidates are read; this value's own label is another field's.
        String text = "Driver License\n\n\n\n\nContract No.: 123AB45678";
        assertEquals("", found(text, "DRIVERS_LICENSE_NUMBER"));
        rules.licenceAnyFormat(false);
        assertEquals("", found(text, "DRIVERS_LICENSE_NUMBER"));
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

    // --- spent-label-near (design chat 15 Dec 01:47; cause 4, ts1w-30) ------------------------------------------------

    @Test
    void aRoutingNumberInTheOtherColumnDoesNotSpendTheAccountLabel() {
        OwnLabelRule.spentLabel(true);
        // An ACH form's two columns: the routing number under its caption on the left; "Acct. No." on the same row in the
        // right column, over the account number.
        String text = "ABA/Routing\n021000021" + " ".repeat(16) + "Acct. No.\n" + " ".repeat(18) + "31004215566";
        String off = found(text, "BANK_ACCOUNT_NUMBER");
        OwnLabelRule.spentLabelNear(true);
        String on = found(text, "BANK_ACCOUNT_NUMBER");
        assertTrue(on.contains("BANK_ACCOUNT_NUMBER=31004215566@0.95"), "on: the account under its caption is covered: " + on);
        assertFalse(off.contains("31004215566@0.95"), "switch off: the far routing number spends the label: " + off);
    }

    @Test
    void aValueRightBesideTheLabelStillSpendsIt() {
        OwnLabelRule.spentLabel(true);
        String text = "Acct. No. 31004215566\n77788899900";
        String off = found(text, "BANK_ACCOUNT_NUMBER");
        OwnLabelRule.spentLabelNear(true);
        assertEquals(off, found(text, "BANK_ACCOUNT_NUMBER"));
    }

    // --- label-phrase-head --------------------------------------------------------------------------------------------

    @Test
    void anAccountRefIsAReferenceNotABankAccount() {
        String text = "Account Ref.\n31004215566"; // a statement table's column header over the number (10b)
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", found(text, "BANK_ACCOUNT_NUMBER"),
                "switch off: own 'Account' and other 'Ref': a person (TWO_LABELS_CLAIM)");
        OwnLabelRule.labelPhraseHead(true);
        assertEquals("", found(text, "BANK_ACCOUNT_NUMBER"));
    }

    @Test
    void whenTheOwnLabelIsTheHeadItCovers() {
        String text = "Ref Account\n31004215566";
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", found(text, "BANK_ACCOUNT_NUMBER"), "switch off");
        OwnLabelRule.labelPhraseHead(true);
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.95", found(text, "BANK_ACCOUNT_NUMBER"));
    }

    @Test
    void twoLabelsNotPrintedAsOnePhraseStillGoToAPerson() {
        for (String text : List.of("Account / Ref\n31004215566", "Account Number\nRef\n31004215566")) {
            String off = found(text, "BANK_ACCOUNT_NUMBER");
            OwnLabelRule.labelPhraseHead(true);
            assertEquals(off, found(text, "BANK_ACCOUNT_NUMBER"), text);
            OwnLabelRule.labelPhraseHead(false);
        }
    }

    /** C's look 01:11 (a): a head naming another sensitive kind frees nothing: today's person stays. */
    @Test
    void aHeadOfAnotherSensitiveKindKeepsTheValueWithAPerson() {
        String text = "Routing Account\n021000021";
        String off = found(text, "BANK_ROUTING_NUMBER") + found(text, "BANK_ACCOUNT_NUMBER");
        OwnLabelRule.labelPhraseHead(true);
        assertEquals(off, found(text, "BANK_ROUTING_NUMBER") + found(text, "BANK_ACCOUNT_NUMBER"));
    }

    /** C's look 01:11 (b): a card passing its own check is never freed by a rule-out head. */
    @Test
    void aCardPassingLuhnIsNotFreedByARuleOutHead() {
        String text = "Card Ref\n4111 1111 1111 1111";
        String off = found(text, "CREDIT_CARD_NUMBER");
        OwnLabelRule.labelPhraseHead(true);
        assertEquals(off, found(text, "CREDIT_CARD_NUMBER"));
    }

    // --- label-hash-misread -------------------------------------------------------------------------------------------

    @Test
    void ssnHashReadAsALetterLabelsTheSsn() {
        for (String text : List.of("Co-Owner SSNE 412-55-7531", "SSNI: 412-55-7531", "SSNNO 412-55-7531")) {
            assertEquals("SSN=412-55-7531@0.7", found(text, "SSN"), "switch off: a strong shape with no label: " + text);
            PageWords.labelHashMisread(true);
            assertEquals("SSN=412-55-7531@0.95", found(text, "SSN"), text);
            PageWords.labelHashMisread(false);
        }
    }

    @Test
    void onlyAVowelFreeLabelAbbreviationIsRead() {
        PageWords.labelHashMisread(true);
        assertEquals(List.of("SSN#", "DLI", "DLNO", "PINE", "POPE", "BORNE", "Ssne", "SSNEE", "SSN", "No:"),
                PageWords.fromText("SSNE DLI DLNO PINE POPE BORNE Ssne SSNEE SSNNO:").words().stream()
                        .map(PageWord::text).toList());
    }

    @Test
    void aWordLikePineStaysAWord() {
        String text = "PINE 4471";
        String off = found(text, "PIN");
        PageWords.labelHashMisread(true);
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
        OwnLabelRule.spentLabel(true);
        assertEquals("CVV=123@0.95", foundWithCovers(List.of(CVV_BESIDE)), "switch off: the covers are not looked at");
    }

    @Test
    void aCoverOfTheLabelsOwnKindBesideItSpendsTheLabel() {
        OwnLabelRule.spentLabel(true);
        OwnLabelRule.finalCoverSpends(true);
        assertEquals("", foundWithCovers(List.of(CVV_BESIDE)));
    }

    @Test
    void aCoverOfAnotherKindOnAnotherRowOrFarAwayDoesNotSpendIt() {
        OwnLabelRule.spentLabel(true);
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
        OwnLabelRule.spentLabel(true);
        OwnLabelRule.finalCoverSpends(true);
        assertEquals("CVV=123@0.95", found(FINISHED, "CVV"));
    }

    @Test
    void aCoverBeforeTheLabelSpendsItToo() {
        // "1234 (Card Verification Value)": the value before its label (ts1w-51's ACH page).
        OwnLabelRule.spentLabel(true);
        OwnLabelRule.finalCoverSpends(true);
        String text = "     Card Verification Value\n     123";
        // Five leading spaces put the label at 0.18 of the page; the cover ends 0.02 before it.
        var before = new OwnLabelRule.Cover(1, com.securedoc.platform.domain.finding.EntityType.CVV, 0.13, 0.10, 0.03,
                0.0139);
        String off = found(text, "CVV");
        assertNotEquals("", off, "the label reaches the row below without the cover");
        assertEquals("", OwnLabelRule.withCovers(List.of(before), () -> found(text, "CVV")));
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
