package com.securedoc.platform.domain.casefield.check;

import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Checked;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentPages;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Field;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Page;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Result;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Source;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0156 (owner 30 Nov 2026, D19): the case-field check, new design. For each document mix (fully digital, mixed,
 * fully scanned): Matches, Close passing and held, Different, Not printed; a traded contract; a neighbouring contract
 * one digit apart on a scan-only case; printed formats; the owner's two real examples.
 */
class CaseFieldDocumentCheckTest {

    private static final String CONTRACT = "610050223890";
    private static final String MEMBER = "14893822130";

    private static Field contract(String value) {
        return new Field("contract_number", "Contract Number", Kind.DIGITS, List.of(value), true);
    }

    private static Field member(String value) {
        return new Field("member_number", "Member Number", Kind.DIGITS, List.of(value), false);
    }

    private static final List<Field> BOTH = List.of(contract(CONTRACT), member(MEMBER));

    private static Page typed(String text) {
        return new Page(text, false);
    }

    private static Page scan(String text) {
        return new Page(text, true);
    }

    private static DocumentPages doc(Page... pages) {
        return new DocumentPages(UUID.randomUUID(), List.of(pages));
    }

    private static Checked check(List<Field> fields, DocumentPages... documents) {
        return CaseFieldDocumentCheck.check(fields, List.of(documents));
    }

    private static Outcome outcome(Checked checked, String key) {
        return checked.fields().stream().filter(f -> f.key().equals(key)).findFirst().orElseThrow().outcome();
    }

    private static Result result(Checked checked, String key, DocumentPages document) {
        return checked.documents().stream().filter(r -> r.fieldKey().equals(key) && r.documentId().equals(document.documentId()))
                .findFirst().orElseThrow().result();
    }

    // ---- fully digital -----------------------------------------------------------------------------------------------

    @Test
    void fullyDigitalMatches() {
        DocumentPages note = doc(typed("PROMISSORY NOTE\nContract Number: 610050223890\nMember Number: 14893822130"));
        Checked checked = check(BOTH, note);
        assertFalse(checked.held());
        assertEquals(Outcome.MATCHES, outcome(checked, "contract_number"));
        assertEquals(Source.TYPED, checked.documents().getFirst().source());
    }

    @Test
    void fullyDigitalAnyDifferenceHolds() {
        DocumentPages note = doc(typed("Contract Number: 610050223891\nMember Number: 14893822130"));
        Checked checked = check(BOTH, note);
        assertTrue(checked.held());
        assertEquals(Outcome.DIFFERENT, outcome(checked, "contract_number"));
        assertEquals(Result.DIFFERENT, result(checked, "contract_number", note), "typed text: one digit off is Different");
    }

    @Test
    void fullyDigitalNotPrintedPasses() {
        // v6-28 and v6-25: the identifier is not printed. Before 0156 this held the case (NOT_FOUND).
        Checked checked = check(BOTH, doc(typed("Mortgage deed\nBorrower: A. Sample\nLoan amount 120,000.00")));
        assertFalse(checked.held());
        assertEquals(Outcome.NOT_PRINTED, outcome(checked, "contract_number"));
        assertEquals(Outcome.NOT_PRINTED, outcome(checked, "member_number"));
    }

    // ---- mixed -------------------------------------------------------------------------------------------------------

    @Test
    void mixedTypedDecidesAndAScanOneDigitOffPassesD19() {
        // D19: entered 610050223890 = the typed promissory note; the scanned purchase agreement read 610050223800.
        DocumentPages note = doc(typed("Contract Number: 610050223890"));
        DocumentPages agreement = doc(scan("PURCHASE AGREEMENT\nContract No. 610050223800\nBuyer: A. Sample"));
        Checked checked = check(BOTH, note, agreement);
        assertFalse(checked.held());
        assertEquals(Result.CLOSE, result(checked, "contract_number", agreement));
        assertEquals(Outcome.MATCHES, outcome(checked, "contract_number"), "a Close that passes shows nothing");
    }

    @Test
    void mixedAScanTwoDigitsOffHolds() {
        DocumentPages note = doc(typed("Contract Number: 610050223890"));
        DocumentPages agreement = doc(scan("Contract Number: 610050227700"));
        Checked checked = check(BOTH, note, agreement);
        assertTrue(checked.held());
        assertEquals(Result.DIFFERENT, result(checked, "contract_number", agreement));
    }

    @Test
    void aDocumentOfAnotherContractHoldsTheCaseV602() {
        // v6-02: one document belongs to another contract. Before 0156 one matching document was enough.
        DocumentPages note = doc(typed("Contract Number: 610050223890\nMember Number: 14893822130"));
        DocumentPages other = doc(typed("Contract Number: 610077441200\nMember Number: 14893822130"));
        Checked checked = check(BOTH, note, other);
        assertTrue(checked.held());
        assertEquals(Outcome.DIFFERENT, outcome(checked, "contract_number"));
        assertEquals(Result.MATCHES, result(checked, "contract_number", note));
    }

    @Test
    void aDocumentOfAnotherContractUnderAShortLabelHoldsTheCaseV602Real() {
        // v6-02 as generated (B's run, 1 Dec): the card authorization prints "Account / Contract 734-264443-514",
        // without the word "Number". It was counted Not printed; the label's number word may be left out.
        DocumentPages note = doc(typed("Contract No.        610-050223-890      Owner No.   14893822130"));
        DocumentPages card = doc(typed("Account / Contract             610-077441-200       Amount     $874.00"));
        Checked checked = check(BOTH, note, card);
        assertTrue(checked.held());
        assertEquals(Outcome.DIFFERENT, outcome(checked, "contract_number"));
        assertEquals(Result.DIFFERENT, result(checked, "contract_number", card));
    }

    @Test
    void aShortLabelFollowedByWordsOrADateIsNotItsPlace() {
        Checked checked = check(BOTH, doc(typed("""
                You may cancel this contract without any penalty.
                Contract term 120 months
                Contract 12/01/2025
                Member since 2019""")));
        assertFalse(checked.held());
        assertEquals(Outcome.NOT_PRINTED, outcome(checked, "contract_number"));
        assertEquals(Outcome.NOT_PRINTED, outcome(checked, "member_number"));
    }

    // ---- fully scanned -----------------------------------------------------------------------------------------------

    @Test
    void fullyScannedCloseConfirmedByTheMemberNumberOnTheSameDocumentPasses() {
        DocumentPages scanOnly = doc(scan("Contract Number: 610050223800\nMember Number: 14893822130"));
        Checked checked = check(BOTH, scanOnly);
        assertFalse(checked.held());
        assertEquals(Result.CLOSE, result(checked, "contract_number", scanOnly));
    }

    @Test
    void aNeighbouringContractOneDigitApartOnAScanOnlyCaseHolds() {
        // Contract numbers are issued in sequence: ...3891 is a real, different contract. Nothing else on the document.
        DocumentPages scanOnly = doc(scan("Contract Number: 610050223891\nBuyer: A. Sample"));
        Checked checked = check(BOTH, scanOnly);
        assertTrue(checked.held());
        assertEquals(Outcome.CLOSE_UNCONFIRMED, outcome(checked, "contract_number"));
    }

    @Test
    void theMemberNumberOnAnotherDocumentDoesNotConfirmAClose() {
        DocumentPages close = doc(scan("Contract Number: 610050223891"));
        DocumentPages id = doc(scan("Member Number: 14893822130"));
        assertTrue(check(BOTH, close, id).held(), "the safeguard needs the other identifier on the same document");
    }

    @Test
    void aCaseWithOneCheckedIdentifierHoldsAScanOneDigitOff() {
        // Owner 30 Nov 16:58: with one identifier there is nothing to confirm a Close with.
        Checked checked = check(List.of(contract(CONTRACT)), doc(scan("Contract Number: 610050223800")));
        assertTrue(checked.held());
        assertEquals(Outcome.CLOSE_UNCONFIRMED, outcome(checked, "contract_number"));
    }

    @Test
    void fullyScannedTwoDigitsOffHolds() {
        Checked checked = check(BOTH, doc(scan("Contract Number: 610050227700\nMember Number: 14893822130")));
        assertTrue(checked.held());
        assertEquals(Outcome.DIFFERENT, outcome(checked, "contract_number"));
    }

    @Test
    void fullyScannedNotPrintedPasses() {
        assertFalse(check(BOTH, doc(scan("Driver licence\nClass C"))).held());
    }

    @Test
    void d19MemberNumberSplitInTwoAndOneDigitOffOnAScanPasses() {
        // D19 second example: entered 14893822130; the ID copy's OCR read "148936221 30".
        DocumentPages id = doc(scan("IDENTIFICATION\nMember Number: 148936221 30"));
        DocumentPages note = doc(typed("Contract Number: 610050223890\nMember Number: 14893822130"));
        Checked checked = check(BOTH, id, note);
        assertFalse(checked.held());
        assertEquals(Result.CLOSE, result(checked, "member_number", id));
    }

    @Test
    void aMemberNumberCloseWithNothingToConfirmItHolds() {
        // Task 0257 (owner 13:45, design chat 14:38, (b) dropped): until then a Close of a field other than the Primary
        // passed with no confirmation ("aMemberNumberCloseOnItsOwnPassesTheSafeguardIsForTheContractNumber").
        Checked checked = check(BOTH, doc(scan("Member Number: 148936221 30")));
        assertTrue(checked.held());
        assertEquals(Outcome.CLOSE_UNCONFIRMED, outcome(checked, "member_number"));
    }

    @Test
    void aMemberNumberCloseConfirmedByTheContractNumberOnTheSameScanPasses() {
        Checked checked = check(BOTH, doc(scan("Contract Number: 610050223890\nMember Number: 148936221 30")));
        assertFalse(checked.held());
        assertEquals(Outcome.MATCHES, outcome(checked, "member_number"));
    }

    // ---- what counts as the value ------------------------------------------------------------------------------------

    @Test
    void printedFormatsMatch() {
        for (String printed : List.of("Contract Number: 6100-5022-3890", "Contract Number 6100 5022 3890",
                "Contract No.6100-5022-3890", "CONTRACT # 6100.5022.3890", "Contract Nbr 61OO5O22389O")) {
            Checked checked = check(BOTH, doc(typed(printed)));
            assertEquals(Outcome.MATCHES, outcome(checked, "contract_number"), printed);
        }
    }

    @Test
    void theOwnPlaceIsReadWithTheLabelJoinedToTheValueOrUnderIt() {
        assertTrue(check(BOTH, doc(typed("Contract No.6100-5022-3891"))).held(), "label joined to the value");
        assertTrue(check(BOTH, doc(typed("CONTRACT NUMBER\n\n6100 5022 3891\nBuyer"))).held(), "value under the label");
        assertTrue(check(BOTH, doc(typed("contract id: 610050223891"))).held(), "ID counts as Number");
    }

    @Test
    void otherNumbersOnThePageDoNotCountAgainstAMatch() {
        Checked checked = check(BOTH, doc(typed(
                "Contract Number: 610050223890\nAccount Number: 99887766554\nPhone 555 123 4567\nRef 610050223891")));
        assertFalse(checked.held());
    }

    @Test
    void aTradedContractsOldNumberIsIgnored() {
        Checked checked = check(BOTH, doc(typed(
                "Contract Number: 610050223890\nTraded from Contract Number: 610011112222\nMember Number: 14893822130")));
        assertFalse(checked.held());
        assertEquals(Outcome.MATCHES, outcome(checked, "contract_number"));
    }

    @Test
    void aSentenceThatNamesTheLabelIsNotItsPlace() {
        Checked checked = check(BOTH, doc(typed("Your contract number is printed on the first page of the note.")));
        assertFalse(checked.held());
        assertEquals(Outcome.NOT_PRINTED, outcome(checked, "contract_number"));
    }

    @Test
    void anotherFieldsValueAfterTheLabelIsNotThisFieldsValue() {
        // A form that prints the member number in the contract box: no contract number is printed, nothing differs.
        Checked checked = check(BOTH, doc(typed("Contract Number: 14893822130")));
        assertEquals(Outcome.NOT_PRINTED, outcome(checked, "contract_number"));
    }

    // ---- names, unread documents, logs -------------------------------------------------------------------------------

    @Test
    void aPurchaserNameThatMatchesConfirmsAClose() {
        Field name = new Field("purchaser_name", "Purchaser Name", Kind.WORDS, List.of("Marisol Vandermeer"), false);
        DocumentPages scanOnly = doc(scan("Contract Number: 610050223800\nPurchaser: VANDERMEER, Marisol"));
        Checked checked = check(List.of(contract(CONTRACT), name), scanOnly);
        assertFalse(checked.held());
        assertEquals(Outcome.MATCHES, outcome(checked, "purchaser_name"));
    }

    @Test
    void aNameIsMatchesOrNotPrintedNeverDifferent() {
        Field name = new Field("purchaser_name", "Purchaser Name", Kind.WORDS, List.of("Marisol Vandermeer"), false);
        Checked checked = check(List.of(contract(CONTRACT), name),
                doc(typed("Contract Number: 610050223890\nPurchaser Name: Jonathan Sample")));
        assertFalse(checked.held(), "design chat Q1: names give Matches or Not printed in this task");
        assertEquals(Outcome.NOT_PRINTED, outcome(checked, "purchaser_name"));
    }

    @Test
    void aCaseWhoseTextCouldNotBeReadIsHeld() {
        Checked checked = check(BOTH, new DocumentPages(UUID.randomUUID(), List.of()));
        assertTrue(checked.held());
        assertEquals(Outcome.NOT_READ, outcome(checked, "contract_number"));
    }

    @Test
    void anUnreadDocumentBesideAMatchingOneDoesNotHold() {
        Checked checked = check(BOTH, doc(typed("Contract Number: 610050223890")), new DocumentPages(UUID.randomUUID(), List.of()));
        assertFalse(checked.held());
    }

    @Test
    void aFieldNotPrintedInDocumentsIsNotChecked() {
        Field entity = new Field("service_entity", "Service entity", Kind.NOT_CHECKED, List.of("001"), false);
        Checked checked = check(List.of(contract(CONTRACT), entity), doc(typed("Contract Number: 610050223890")));
        assertEquals(Outcome.NOT_CHECKED, outcome(checked, "service_entity"));
    }

    @Test
    void noLogTextCarriesAValue() {
        DocumentPages scanOnly = doc(scan("Contract Number: 610050223891"));
        Checked checked = check(BOTH, scanOnly);
        List<String> shown = new ArrayList<>();
        shown.add(checked.toString());
        checked.fields().forEach(f -> shown.add(f.toString()));
        checked.documents().forEach(d -> shown.add(d.toString()));
        BOTH.forEach(f -> shown.add(f.toString()));
        shown.add(scanOnly.toString());
        for (String line : shown) {
            assertFalse(line.contains("6100502238"), line);
            assertFalse(line.contains("1489382"), line);
        }
        assertEquals("610050223891", checked.documents().getFirst().found(), "the found value is kept for the screen");
    }

    @Test
    void notPrintedHasNoPageOrSource() {
        Checked checked = check(BOTH, doc(typed("Nothing here")));
        assertNull(checked.documents().getFirst().page());
        assertNull(checked.documents().getFirst().source());
    }

    // ---- the shared loose matcher (0147) -----------------------------------------------------------------------------

    @Test
    void looseValuesCountsTheDistanceAfterLookAlikes() {
        assertEquals(0, LooseValues.distance("61OO5O22389O", "610050223890"));
        assertEquals(1, LooseValues.distance("610050223800", "610050223890"));
        assertEquals(2, LooseValues.distance("610050223809", "610050223890"));
        assertEquals(1, LooseValues.distance("61005022389", "610050223890"), "one digit missing");
    }

    // ---- task 0268: a field required at export with no value ----------------------------------------------------------

    private static final Field NO_MEMBER = new Field("member_number", "Member Number", Kind.DIGITS, List.of(), false);

    private static CaseFieldDocumentCheck.FieldOutcome lookFor(Field field, int expected, DocumentPages... documents) {
        return CaseFieldDocumentCheck.lookFor(field, List.of(contract(CONTRACT), field), expected, List.of(documents));
    }

    @Test
    void task0268_aMissingNumberIsReadInItsOwnPlaceAndAlwaysHolds() {
        DocumentPages note = doc(typed("Cover"), typed("Contract Number: 610050223890\nMember Number: 148 9382 2130"));
        DocumentPages scanned = doc(scan("Member Number\n14893822130"));
        var outcome = lookFor(NO_MEMBER, 11, note, scanned);
        assertEquals(Outcome.MISSING, outcome.outcome());
        assertTrue(new Checked(List.of(outcome)).held(), "a missing value always waits for a person");
        var first = outcome.documents().get(0);
        assertEquals(Result.DIFFERENT, first.result());
        assertEquals(Source.TYPED, first.source());
        assertEquals(2, first.page());
        assertEquals("148 9382 2130", first.found());
        assertEquals(Source.OCR, outcome.documents().get(1).source());
        assertFalse(first.toString().contains("9382"), "no value in toString");
    }

    @Test
    void task0268_notPrintedUnreadableAndWrongLengthAreNotFound() {
        var outcome = lookFor(NO_MEMBER, 11, doc(typed("Nothing here")), doc(typed(" ")), doc(typed("Member Number: 1234")));
        assertEquals(List.of(Result.NOT_PRINTED, Result.NOT_READ, Result.NOT_PRINTED),
                outcome.documents().stream().map(CaseFieldDocumentCheck.DocumentResult::result).toList());
        assertEquals(Outcome.MISSING, outcome.outcome());
        assertEquals(Result.DIFFERENT, lookFor(NO_MEMBER, -1, doc(typed("Member Number: 1234"))).documents()
                .getFirst().result(), "without a length in the rules any length is read; the field's rules decide later");
    }

    @Test
    void task0268_anotherFieldsValueIsNeverTakenAndWordsAreNotLookedFor() {
        assertEquals(Result.NOT_PRINTED, lookFor(NO_MEMBER, -1, doc(typed("Member Number: 610050223890"))).documents()
                .getFirst().result(), "the contract's value after the member label is the contract's");
        Field name = new Field("borrower", "Borrower", Kind.WORDS, List.of(), false);
        assertEquals(Result.NOT_PRINTED, lookFor(name, -1, doc(typed("Borrower: Jane Example"))).documents().getFirst()
                .result(), "a name is entered by a person, never taken in part from a page");
    }

    // ---- Task 0268 part 6: names, switch securedoc.casefields.name-comparison (on = NAME, off = WORDS) ----------------

    private static Outcome nameOutcome(Kind kind, String entered, String text) {
        Field name = new Field("borrower_name", "Borrower name", kind, List.of(entered), false);
        Field number = contract(CONTRACT);
        Checked checked = CaseFieldDocumentCheck.check(List.of(number, name),
                List.of(new DocumentPages(UUID.randomUUID(), List.of(typed("Contract Number: " + CONTRACT + "\n" + text)))));
        return checked.fields().stream().filter(f -> f.key().equals("borrower_name")).findFirst().orElseThrow().outcome();
    }

    @Test
    void part6OnANameInItsPlaceOneOrTwoLettersOffGoesToAPersonOffItWasNotLookedAt() {
        assertEquals(Outcome.CLOSE_UNCONFIRMED, nameOutcome(Kind.NAME, "Maria Alvarez", "Borrower name: Maria Alvares"));
        assertEquals(Outcome.NOT_PRINTED, nameOutcome(Kind.WORDS, "Maria Alvarez", "Borrower name: Maria Alvares"),
                "switch off: as before, a name not found is not printed, never held");
    }

    @Test
    void part6OnAnotherNameInItsPlaceIsDifferent() {
        assertEquals(Outcome.DIFFERENT, nameOutcome(Kind.NAME, "Maria Alvarez", "Borrower name: John Alvarez"));
        assertEquals(Outcome.NOT_PRINTED, nameOutcome(Kind.WORDS, "Maria Alvarez", "Borrower name: John Alvarez"));
    }

    @Test
    void part6BothWaysTheSameNameWithAMiddleNameOrACoOwnerMatches() {
        for (Kind kind : List.of(Kind.NAME, Kind.WORDS)) {
            assertEquals(Outcome.MATCHES, nameOutcome(kind, "Maria Alvarez", "Borrower name: MARIA JOSE ALVAREZ"), kind.name());
            assertEquals(Outcome.MATCHES, nameOutcome(kind, "Maria Alvarez", "Borrower name: Maria Alvarez and John Alvarez"), kind.name());
            assertEquals(Outcome.MATCHES, nameOutcome(kind, "Maria Alvarez", "Signed by Maria Alvarez"), kind.name() + ": no place, anywhere");
        }
        assertEquals(Outcome.MATCHES, nameOutcome(Kind.NAME, "Maria Alvarez", "Borrower name:\nAlvarez, Maria     Loan type: Fixed"),
                "under the label; the next column is not read");
    }

    @Test
    void part6OnTheReadNameIsKeptForTheReviewScreenAndAValueWithADigitIsNoName() {
        DocumentPages doc = new DocumentPages(UUID.randomUUID(), List.of(typed("Borrower name: Maria Alvares")));
        Field name = new Field("borrower_name", "Borrower name", Kind.NAME, List.of("Maria Alvarez"), false);
        var result = CaseFieldDocumentCheck.read(name, List.of(name), doc);
        assertEquals(Result.CLOSE, result.result());
        assertEquals(Source.TYPED, result.source());
        assertEquals("Maria Alvares", result.found());
        assertEquals(List.of(), CaseFieldDocumentCheck.OwnPlace.names(name, "Borrower name: 1234 Main St"));
    }
}
