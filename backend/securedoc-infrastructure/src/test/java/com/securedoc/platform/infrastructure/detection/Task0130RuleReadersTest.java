package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.Candidate;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0130: D7 in the rule readers, the validator's never-issued SSNs, routing and licence checks, and the own-label
 * binding the AI path asks for. Fake values only; assertions compare kinds, counts and scores, never print a value.
 */
class Task0130RuleReadersTest {

    private final LocalRuleBasedDetectionAdapter adapter = new LocalRuleBasedDetectionAdapter();

    // ------------------------------------------------------------------ item 2: D7 on the rules path

    @Test
    void d7ServicingReferenceFailingTheCheckDigitIsNoCard() {
        // The page names a card issuer elsewhere (card words in the window), as the owner's precision page does.
        String page = "Account Servicing Reference Notice. Payments by Discover card are accepted.\n"
                + "Servicing Reference 6011223344556678\n";
        assertEquals(List.of(), of(page, "CREDIT_CARD_NUMBER"), "was 0.60, for a person");
    }

    @Test
    void aDamagedCardWithItsOwnCardLabelStillGoesToAPerson() {
        List<DetectedEntity> found = of("Card number: 6011223344556678\n", "CREDIT_CARD_NUMBER");
        assertEquals(1, found.size());
        assertTrue(found.get(0).confidence() < 0.80);
    }

    @Test
    void aValidCardNumberUnderABusinessLabelIsKeptForAPerson() {
        // A statement may call the card number "Account number"; dropping it would leak it. Task 0162 (DET-14): a card
        // with its check digit and an issuer prefix labelled "Account number" is a card and covered (was 0.75).
        List<DetectedEntity> found = of("Account number 4111 1111 1111 1111\n", "CREDIT_CARD_NUMBER");
        assertEquals(1, found.size());
        assertEquals(0.95, found.get(0).confidence(), 1e-9);
    }

    @Test
    void d7FormReferenceIsNoSsn() {
        assertEquals(List.of(), of("Form Reference 123-45-6789\n", "SSN"), "never issued: was 0.70, for a person");
        assertEquals(List.of(), of("Reference no. 078-05-1120\n", "SSN"), "never issued");
    }

    @Test
    void anIssuedRangeValueUnderABusinessLabelStillGoesToAPerson() {
        // Owner 2026-11-30 (0130 follow-up, option B): only never-issued values under a business label are dropped.
        assertEquals(List.of(0.70), confidences("Reference no. 287-65-4321\n"));
        assertEquals(List.of(0.70), confidences("Account ref 287-65-4321\n"));
    }

    private List<Double> confidences(String text) {
        return of(text, "SSN").stream().map(DetectedEntity::confidence).toList();
    }

    @Test
    void anSsnWithItsLabelOrWithoutAnyLabelIsStillCovered() {
        assertEquals(0.95, of("SSN: 287-65-4321\n", "SSN").get(0).confidence(), 1e-9);
        // Task 0162 (D3): no label, strong shape: a person (STRONG_SHAPE_NO_LABEL); was covered at 0.90.
        assertEquals(0.70, of("Notes 287-65-4321\n", "SSN").get(0).confidence(), 1e-9);
    }

    // ------------------------------------------------------------------ items 3 and 4: the validator

    @Test
    void neverIssuedSsnsContradictWithoutAnSsnLabel() {
        for (String v : List.of("123-45-6789", "078-05-1120", "000-12-3456", "666-12-3456",
                "287-00-4321", "287-65-0000")) {
            assertEquals(ValidationOutcome.CONTRADICTS, validate("SSN", v, "Form Reference " + v), v.substring(0, 3));
        }
        assertEquals(ValidationOutcome.NOT_APPLICABLE, validate("SSN", "287-65-4321", "Notes 287-65-4321"));
    }

    @Test
    void areas900To999AreNotNeverIssued() {
        // Owner 2026-11-30 00:02: an ITIN is treated as an SSN, so 9xx follows the normal SSN rules: no SSN label is no
        // reason to drop it.
        assertEquals(ValidationOutcome.NOT_APPLICABLE, validate("SSN", "912-34-5678", "Notes 912-34-5678"));
        assertEquals(ValidationOutcome.NOT_APPLICABLE, validate("SSN", "987-65-4320", "Form Reference 987-65-4320"));
        assertFalse(LocalRuleBasedDetectionAdapter.neverIssuedSsn("912345678"));
    }

    @Test
    void aLabelledNeverIssuedSsnIsStillSupported() {
        // Synthetic SSNs in test documents use never-issued ranges; with the label they are protected (fail closed).
        assertEquals(ValidationOutcome.SUPPORTS, validate("SSN", "987-65-4320", "Social Security Number: 987-65-4320"));
    }

    @Test
    void routingNumbersAreCheckedByTheirCheckDigit() {
        assertEquals(ValidationOutcome.SUPPORTS, validate("BANK_ROUTING_NUMBER", "021000021", "Ref 021000021"));
        assertEquals(ValidationOutcome.CONTRADICTS, validate("BANK_ROUTING_NUMBER", "021000022", "Ref 021000022"));
        assertEquals(ValidationOutcome.NOT_APPLICABLE,
                validate("BANK_ROUTING_NUMBER", "021000022", "Routing number: 021000022"), "its label owns it");
        assertEquals(ValidationOutcome.CONTRADICTS, validate("BANK_ROUTING_NUMBER", "02100002", "Routing 02100002"));
    }

    @Test
    void licencesAreCheckedByTheStateFormats() {
        assertEquals(ValidationOutcome.SUPPORTS, validate("DRIVERS_LICENSE_NUMBER", "0387-13-4909", ""));
        assertEquals(ValidationOutcome.SUPPORTS, validate("DRIVERS_LICENSE_NUMBER", "w426-545-30-761-0", ""));
        assertEquals(ValidationOutcome.NOT_APPLICABLE, validate("DRIVERS_LICENSE_NUMBER", "AB-CD-EF", ""),
                "another format: no opinion, never a reason to drop it");
        assertEquals(ValidationOutcome.NOT_APPLICABLE, validate("DRIVERS_LICENSE_NUMBER", "01-02-1980", ""),
                "a date is not a licence: no support");
    }

    // ------------------------------------------------------------------ item 5: own label on the value's line

    @Test
    void aValueIsBoundToItsOwnLabelOnlyOnItsLine() {
        assertOwn("SSN", "Borrower SSN: ", "287-65-4321", true);
        assertOwn("SSN", "Reference no. ", "287-65-4321", false);
        assertOwn("SSN", "Social Security Number\n", "287-65-4321", false);
        assertOwn("CREDIT_CARD_NUMBER", "Card number: ", "4111 1111 1111 1111", true);
        assertOwn("CREDIT_CARD_NUMBER", "Servicing Reference ", "4111 1111 1111 1111", false);
        assertOwn("DATE_OF_BIRTH", "DOB: ", "01/02/1980", true);
        assertOwn("DATE_OF_BIRTH", "Issue date: ", "01/02/1980", false);
        assertOwn("CREDIT_SCORE", "Credit score: ", "721", true);
        assertOwn("BANK_ROUTING_NUMBER", "Routing number: ", "021000021", true);
        assertOwn("BANK_ROUTING_NUMBER", "Reference ", "021000021", false);
        assertOwn("DRIVERS_LICENSE_NUMBER", "Driver's License: ", "0387-13-4909", true);
        assertOwn("BANK_ACCOUNT_NUMBER", "Account number: ", "4410098765", true);
        assertOwn("PERSON_NAME", "Name: ", "Delphine", false);
    }

    // ------------------------------------------------------------------ helpers

    private void assertOwn(String kind, String before, String value, boolean expected) {
        String text = before + value + "\n";
        assertEquals(expected, adapter.ownLabelOnLine(kind, text, before.length(), before.length() + value.length()),
                () -> kind + " after \"" + before.trim() + "\"");
        assertFalse(adapter.ownLabelOnLine(kind, text, -1, 3), "a place outside the text is no binding");
    }

    private ValidationOutcome validate(String kind, String value, String context) {
        return adapter.validate(new Candidate(kind, value, context)).outcome();
    }

    private List<DetectedEntity> of(String text, String kind) {
        return adapter.detect(List.of(new PageInput(1, text))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).toList();
    }
}
