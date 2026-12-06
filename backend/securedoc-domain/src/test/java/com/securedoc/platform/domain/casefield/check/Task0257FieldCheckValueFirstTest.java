package com.securedoc.platform.domain.casefield.check;

import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Checked;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.CloseRule;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentPages;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Field;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Page;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Result;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0257 (owner 6 Dec 11:30-11:33, F1; the case-field check, value first). The owner's v6e-02 upgrade page (a scan) prints
 * the case's contract number in groups of four under "New Contract No."; OCR read every digit right but put a colon after the
 * second group, which broke the value, so the check took the traded-in contract's number and held the case. Synthetic
 * values; the page's layout as A's reading of it (6 Dec, AI off, docTR on the CPU).
 */
class Task0257FieldCheckValueFirstTest {

    private static final String CONTRACT = "610050223890";
    private static final String OWNER = "14893822130";
    private static final String TRADED_IN = "610077441200";

    private static final List<Field> FIELDS = List.of(
            new Field("contract_number", "Contract Number", Kind.DIGITS, List.of(CONTRACT), true),
            new Field("member_number", "Owner Number", Kind.DIGITS, List.of(OWNER), false));

    private static DocumentPages scan(String text) {
        return new DocumentPages(UUID.randomUUID(), List.of(new Page(text, true)));
    }

    private static DocumentResult contractResult(DocumentPages document) {
        Checked checked = CaseFieldDocumentCheck.check(FIELDS, List.of(document));
        return checked.documents().stream().filter(r -> r.fieldKey().equals("contract_number")).findFirst().orElseThrow();
    }

    private static Outcome contractOutcome(DocumentPages... documents) {
        Checked checked = CaseFieldDocumentCheck.check(FIELDS, List.of(documents));
        return checked.fields().stream().filter(f -> f.key().equals("contract_number")).findFirst().orElseThrow().outcome();
    }

    // ------------------------------------------------------------------------------------------- red before, green now

    @Test
    void f1TheUpgradePageAsReadMatches() {
        DocumentPages upgrade = scan("""
                Vacation Ownership Upgrade Agreement
                New Contract No. Owner No.
                6100 5022: 3890 14893822130
                Traded-In Contract No. Effective
                610077441200 05/01/2025
                The Owner(s) surrender all points held under Traded-In Contract No. 610077441200 and receive equity credit
                toward the New Contract.""");
        assertEquals(Result.MATCHES, contractResult(upgrade).result());
        assertEquals(Outcome.MATCHES, contractOutcome(upgrade));
    }

    @Test
    void everySeparatorBetweenGroupsKeepsTheValueTogether() {
        for (String printed : List.of("6100–5022–3890", "6100_5022_3890", "6100: 5022: 3890", "6100, 5022, 3890",
                "6100 — 5022 — 3890", "6100·5022·3890", "6100;5022;3890")) {
            DocumentPages page = scan("Contract No. " + printed + "\nTraded-In Contract No. " + TRADED_IN);
            assertEquals(Result.MATCHES, contractResult(page).result(), printed.replaceAll("\\d", "d"));
        }
    }

    @Test
    void theNumberUnderThePlainLabelIsTheOneShownNotTheTradedInOne() {
        // Neither is the case's number: the case holds, and the person is shown the new contract's number.
        DocumentPages page = scan("Traded-In Contract No. " + TRADED_IN + "\nNew Contract No. 610099990000");
        DocumentResult r = contractResult(page);
        assertEquals(Result.DIFFERENT, r.result());
        assertEquals("610099990000", r.found());
        DocumentPages previous = scan("Previous Contract # " + TRADED_IN + "\nContract Number: 610099990000");
        assertEquals("610099990000", contractResult(previous).found());
    }

    // ---------------------------------------------------------------------------------------------- green both ways

    @Test
    void theSeparatorsThatAlwaysJoinedStillDo() {
        for (String printed : List.of("6100 5022 3890", "6100-5022-3890", "6100.5022.3890", "6100/5022/3890", CONTRACT)) {
            assertEquals(Result.MATCHES, contractResult(scan("Contract No. " + printed)).result());
        }
    }

    @Test
    void enteredWithSeparatorsMatchesPrintedWhole() {
        List<Field> grouped = List.of(new Field("contract_number", "Contract Number", Kind.DIGITS,
                List.of("6100-5022-3890"), true));
        Checked checked = CaseFieldDocumentCheck.check(grouped, List.of(scan("Contract No. " + CONTRACT)));
        assertFalse(checked.held());
    }

    @Test
    void aTradedInNumberAloneStillHolds() {
        // 11:30's safeguard: no plain-label place on the document, so the qualified one counts, as before.
        DocumentPages page = scan("Traded-In Contract No. " + TRADED_IN + "\nEffective 05/01/2025");
        assertEquals(Result.DIFFERENT, contractResult(page).result());
        assertTrue(CaseFieldDocumentCheck.check(FIELDS, List.of(page)).held());
    }

    @Test
    void aSeparatorNeverJoinsAcrossAWordOrIntoALongerNumber() {
        assertEquals(Result.NOT_PRINTED, contractResult(scan("Ref 6100 5022 Fee: 3890")).result(), "a word between");
        assertEquals(Result.NOT_PRINTED, contractResult(scan("Ref 6100:5022:38901")).result(), "inside a longer number");
    }

    @Test
    void anotherNumberUnderThePlainLabelStillHoldsBesideACloseOne() {
        // Fail closed: a different value in the field's own place holds, whichever own place comes first.
        DocumentPages closeFirst = scan("Contract No. 610050223891\nContract No. 610099990000");
        DocumentPages differentFirst = scan("Contract No. 610099990000\nContract No. 610050223891");
        assertEquals(Result.DIFFERENT, contractResult(closeFirst).result());
        assertEquals(Result.DIFFERENT, contractResult(differentFirst).result());
    }

    @Test
    void aQualifierStartsAWord() {
        // "Household" holds "old" and is no qualifier: its contract number is the plain label's.
        DocumentPages page = scan("Household Contract No. 610099990000\nTraded-In Contract No. " + TRADED_IN);
        assertEquals("610099990000", contractResult(page).found());
    }

    // ------------------------------------------------------------------------- Q1: Close anywhere, and the Close rule

    private static DocumentPages typedDoc(String text) {
        return new DocumentPages(UUID.randomUUID(), List.of(new Page(text, false)));
    }

    private static Checked check(CloseRule rule, DocumentPages... documents) {
        return CaseFieldDocumentCheck.check(FIELDS, List.of(documents), rule);
    }

    private static Outcome outcome(Checked checked) {
        return checked.fields().stream().filter(f -> f.key().equals("contract_number")).findFirst().orElseThrow().outcome();
    }

    @Test
    void aNumberOneOffAnywhereIsCloseAndThePrimaryHolds() {
        // Red before: no own place, so Not printed and the case went on.
        DocumentPages page = scan("Ref 6100 5022 3891 dated 05/01/2025");
        assertEquals(Result.CLOSE, contractResult(page).result());
        assertEquals(Outcome.CLOSE_UNCONFIRMED, outcome(check(CloseRule.CONFIRMED_BY_ANOTHER_FIELD, page)));
        assertEquals(Outcome.CLOSE_UNCONFIRMED, outcome(check(CloseRule.ALWAYS_A_PERSON, page)));
    }

    @Test
    void twoOffAnywhereIsCloseFromEightCharacters() {
        assertEquals(Result.CLOSE, contractResult(scan("Ref 610050223881")).result());
        assertEquals(Result.NOT_PRINTED, contractResult(scan("Ref 610050223711")).result(), "three off: not close");
        List<Field> shortField = List.of(new Field("member_number", "Member Number", Kind.DIGITS, List.of("4471902"), true));
        Checked twoOffShort = CaseFieldDocumentCheck.check(shortField, List.of(scan("Ref 4471999")));
        assertEquals(Result.NOT_PRINTED, twoOffShort.documents().getFirst().result(), "two off a seven-digit value: not close");
    }

    @Test
    void anOwnPlaceThatDiffersStillHoldsBesideACloseElsewhere() {
        DocumentPages page = scan("Contract No. 610099990000\nRef 610050223891");
        assertEquals(Result.DIFFERENT, contractResult(page).result());
    }

    @Test
    void d19PassesAConfirmedCloseAndAlwaysAPersonHoldsIt() {
        // D19 (30 Nov): the typed note matches; the scan is one digit off in its own place.
        DocumentPages note = typedDoc("Contract Number: " + CONTRACT);
        DocumentPages agreement = scan("Contract No. 610050223800");
        assertFalse(check(CloseRule.CONFIRMED_BY_ANOTHER_FIELD, note, agreement).held());
        assertFalse(CaseFieldDocumentCheck.check(FIELDS, List.of(note, agreement)).held(), "the default is D19's rule");
        Checked strict = check(CloseRule.ALWAYS_A_PERSON, note, agreement);
        assertTrue(strict.held());
        assertEquals(Outcome.CLOSE_UNCONFIRMED, outcome(strict));
    }

    @Test
    void aCloseConfirmedByTheOwnerNumberPassesOnlyUnderD19() {
        DocumentPages page = scan("Contract No. 610050223800\nOwner No. " + OWNER);
        assertFalse(check(CloseRule.CONFIRMED_BY_ANOTHER_FIELD, page).held());
        assertTrue(check(CloseRule.ALWAYS_A_PERSON, page).held());
    }

    @Test
    void aMatchIsNeverAClose() {
        DocumentPages page = scan("Contract No. 6100 5022 3890\nRef 610050223891");
        assertFalse(check(CloseRule.ALWAYS_A_PERSON, page).held());
    }
}
