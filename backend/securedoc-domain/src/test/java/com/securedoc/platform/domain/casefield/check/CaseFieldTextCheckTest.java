package com.securedoc.platform.domain.casefield.check;

import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.DocumentText;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Field;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.FieldResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Result;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0107: a case's entered field values against the text LexaVault read from its documents. Per case, not per page or
 * document; plain matching, no AI; never a correction.
 */
class CaseFieldTextCheckTest {

    private static final Field CONTRACT = new Field("contract_number", Kind.DIGITS, List.of("779001127009"));
    private static final Field MEMBER = new Field("member_number", Kind.DIGITS, List.of("79001127009"));

    private static DocumentText doc(String... pages) {
        return new DocumentText(UUID.randomUUID(), List.of(pages));
    }

    private static FieldResult only(Result r) {
        assertEquals(1, r.fields().size());
        return r.fields().get(0);
    }

    @Test
    void theValueInOneOfSixDocumentsIsEnough() {
        List<DocumentText> docs = new ArrayList<>();
        for (int i = 0; i < 5; i++) docs.add(doc("Photograph of the property, exhibit " + (i + 1)));
        docs.add(doc("Loan application", "Contract number: 779001127009"));
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT), docs);
        FieldResult f = only(r);
        assertEquals(Outcome.MATCHES, f.outcome());
        assertEquals(1, f.documentsWithValue());
        assertEquals(6, f.documentsRead());
        assertFalse(r.held());
    }

    @Test
    void aDocumentWithoutTheNumberNextToOnesWithItIsFine() {
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT), List.of(
                doc("Contract 779001127009"), doc("Evidence photo, no text"), doc("Re: contract 779001127009")));
        assertEquals(Outcome.MATCHES, only(r).outcome());
        assertEquals(2, only(r).documentsWithValue());
        assertFalse(r.held());
    }

    @Test
    void twoSwappedDigitsAreALookAlikeAndHoldTheCase() {
        DocumentText application = doc("Uniform Residential Loan Application\nLoan number: 2026-118734",
                "page two", "Contract number: 779001127090");
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT), List.of(application, doc("Cover letter")));
        FieldResult f = only(r);
        assertEquals(Outcome.LOOKS_ALIKE, f.outcome());
        assertEquals("779001127090", f.foundText());
        assertEquals(List.of(new CaseFieldTextCheck.Place(application.documentId(), 3)), f.places());
        assertTrue(r.held());
    }

    @Test
    void oneOrTwoDifferentDigitsAreALookAlike() {
        assertEquals(Outcome.LOOKS_ALIKE, only(CaseFieldTextCheck.check(List.of(CONTRACT),
                List.of(doc("Contract number: 779001127008")))).outcome());
        assertEquals(Outcome.LOOKS_ALIKE, only(CaseFieldTextCheck.check(List.of(CONTRACT),
                List.of(doc("Contract number: 779011127008")))).outcome());
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(CONTRACT),
                List.of(doc("Contract number: 779311127008")))).outcome(), "three digits differ: another number");
    }

    @Test
    void notFoundInAnyDocumentHoldsTheCase() {
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT), List.of(doc("A letter"), doc("Loan number: 2026-118734")));
        assertEquals(Outcome.NOT_FOUND, only(r).outcome());
        assertEquals(0, only(r).documentsWithValue());
        assertTrue(r.held());
    }

    @Test
    void aCaseWithNoReadableTextIsNotFound() {
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT), List.of(doc(""), doc()));
        assertEquals(Outcome.NOT_FOUND, only(r).outcome());
        assertTrue(r.held());
    }

    @Test
    void theExactValueWithALookAlikeElsewhereIsHeld() {
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT), List.of(
                doc("Contract number: 779001127009"), doc("Contract number: 779001127090")));
        assertEquals(Outcome.LOOKS_ALIKE, only(r).outcome());
        assertEquals(1, only(r).documentsWithValue());
        assertTrue(r.held());
    }

    @Test
    void separatorsAndSpacesInTheDocumentAreIgnored() {
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(CONTRACT),
                List.of(doc("Contract No. 779-001-127-009 (see above)")))).outcome());
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(CONTRACT),
                List.of(doc("Contract No. 7790 0112 7009")))).outcome());
    }

    @Test
    void separatorsInTheEnteredValueAreIgnored() {
        Field entered = new Field("contract_number", Kind.DIGITS, List.of("779-001-127-009"));
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(entered),
                List.of(doc("Contract 779001127009")))).outcome());
    }

    @Test
    void aNumberOfAnotherLengthIsNotALookAlike() {
        // The member number is the contract number without its first digit: it is another field, not a typing mistake.
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT, MEMBER), List.of(
                doc("Contract number: 779001127009\nMember number: 79001127009")));
        assertEquals(Outcome.MATCHES, r.fields().get(0).outcome());
        assertEquals(Outcome.MATCHES, r.fields().get(1).outcome());
        assertFalse(r.held());
    }

    @Test
    void anotherFieldsValueIsNeverALookAlike() {
        Field account = new Field("account_number", Kind.DIGITS, List.of("779001127090"));
        Result r = CaseFieldTextCheck.check(List.of(CONTRACT, account), List.of(
                doc("Contract 779001127009, account 779001127090")));
        assertEquals(Outcome.MATCHES, r.fields().get(0).outcome());
        assertEquals(Outcome.MATCHES, r.fields().get(1).outcome());
    }

    @Test
    void ocrConfusableCharactersAreALookAlike() {
        FieldResult f = only(CaseFieldTextCheck.check(List.of(CONTRACT), List.of(doc("Contract number: 7790O1127009"))));
        assertEquals(Outcome.LOOKS_ALIKE, f.outcome());
        assertEquals("7790O1127009", f.foundText());
        FieldResult l = only(CaseFieldTextCheck.check(List.of(CONTRACT), List.of(doc("Contract number: 779001l27009"))));
        assertEquals(Outcome.LOOKS_ALIKE, l.outcome(), "l for 1");
    }

    @Test
    void shortNumbersMatchOnlyExactly() {
        Field branch = new Field("branch", Kind.DIGITS, List.of("4721"));
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(branch),
                List.of(doc("Suite 4722, floor 12")))).outcome());
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(branch),
                List.of(doc("Branch 4721")))).outcome());
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(branch),
                List.of(doc("Phone 555-347219")))).outcome(), "inside a longer number is not the value");
    }

    @Test
    void identifiersIgnoreSeparatorsAndCase() {
        Field id = new Field("policy_id", Kind.IDENTIFIER, List.of("AB12345X"));
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(id), List.of(doc("Policy ab-12345-x")))).outcome());
        FieldResult alike = only(CaseFieldTextCheck.check(List.of(id), List.of(doc("Policy AB-12845-X"))));
        assertEquals(Outcome.LOOKS_ALIKE, alike.outcome());
        assertEquals("AB-12845-X", alike.foundText());
    }

    @Test
    void namesIgnoreCaseAccentsOrderAndAMiddleInitial() {
        Field name = new Field("borrower", Kind.WORDS, List.of("Marisol Vandermeer"));
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(name),
                List.of(doc("Borrower: VANDERMEER, Marisol T.")))).outcome());
        Field accented = new Field("first_name", Kind.WORDS, List.of("José"));
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(accented),
                List.of(doc("Signed: Jose  Alvarez")))).outcome());
    }

    @Test
    void aNameIsFoundOnlyWhenEveryWordIsInTheSameDocument() {
        Field name = new Field("borrower", Kind.WORDS, List.of("Marisol Vandermeer"));
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(name),
                List.of(doc("Dear Marisol,"), doc("Mr. Smith")))).outcome());
    }

    @Test
    void aOneLetterDifferenceInANameIsALookAlike() {
        Field last = new Field("last_name", Kind.WORDS, List.of("Vandermeer"));
        FieldResult f = only(CaseFieldTextCheck.check(List.of(last), List.of(doc("Borrower: Marisol Vandermere"))));
        assertEquals(Outcome.LOOKS_ALIKE, f.outcome());
        assertEquals("Vandermere", f.foundText());
        Field first = new Field("first_name", Kind.WORDS, List.of("Marisol"));
        assertEquals(Outcome.LOOKS_ALIKE, only(CaseFieldTextCheck.check(List.of(first),
                List.of(doc("Borrower: Marisel Vandermeer")))).outcome());
    }

    @Test
    void anOrdinaryLowerCaseWordIsNotANameLookAlike() {
        Field last = new Field("last_name", Kind.WORDS, List.of("Grant"));
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(last),
                List.of(doc("the grand total is due")))).outcome());
    }

    @Test
    void datesInAnyCommonWrittenFormMatch() {
        Field dob = new Field("signed_on", Kind.DATE, List.of("2026-03-07"));
        for (String text : List.of("Signed 03/07/2026", "Signed 3/7/2026", "Signed March 7, 2026", "Signed 7 March 2026",
                "Signed Mar 7 2026", "Signed 2026-03-07", "Signed 03-07-2026")) {
            assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(dob), List.of(doc(text)))).outcome(), text);
        }
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(dob),
                List.of(doc("Signed 03/08/2026")))).outcome());
    }

    @Test
    void moneyInAnyCommonFormMatches() {
        Field amount = new Field("loan_amount", Kind.MONEY, List.of("1250.00"));
        for (String text : List.of("Amount $1,250.00", "Amount 1250", "Amount USD 1,250", "Amount $ 1250.00")) {
            assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(amount), List.of(doc(text)))).outcome(), text);
        }
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(amount),
                List.of(doc("Amount $1,205.00")))).outcome());
    }

    @Test
    void aFieldThatIsNotPrintedIsNotCheckedAndNeverHolds() {
        Field entity = new Field("service_entity", Kind.NOT_CHECKED, List.of("001"));
        Result r = CaseFieldTextCheck.check(List.of(entity), List.of(doc("nothing")));
        assertEquals(Outcome.NOT_CHECKED, only(r).outcome());
        assertFalse(r.held());
    }

    @Test
    void anEmptyValueIsNotChecked() {
        Field empty = new Field("middle_name", Kind.WORDS, List.of());
        Result r = CaseFieldTextCheck.check(List.of(empty), List.of(doc("nothing")));
        assertEquals(Outcome.NOT_CHECKED, only(r).outcome());
        assertFalse(r.held());
    }

    @Test
    void everyValueOfAMultiValueFieldIsChecked() {
        Field accounts = new Field("accounts", Kind.DIGITS, List.of("55501234", "55509876"));
        assertEquals(Outcome.MATCHES, only(CaseFieldTextCheck.check(List.of(accounts),
                List.of(doc("Accounts 55501234 and 55509876")))).outcome());
        assertEquals(Outcome.NOT_FOUND, only(CaseFieldTextCheck.check(List.of(accounts),
                List.of(doc("Accounts 55501234 only")))).outcome());
    }

    @Test
    void theResultNamesNoValueExceptTheLookAlikeFoundForTheScreen() {
        FieldResult f = only(CaseFieldTextCheck.check(List.of(CONTRACT), List.of(doc("Contract number: 779001127009"))));
        assertNull(f.foundText(), "a match shows the entered value; nothing else is kept");
        assertFalse(f.toString().contains("779001127009"), "a result printed in a log names no value");
    }
}
