package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SensitiveCandidatePlausibilityPolicyTest {

    private final SensitiveCandidatePlausibilityPolicy policy = new SensitiveCandidatePlausibilityPolicy();

    @Test
    void rejectsPersonNameMisclassifiedAsDateOfBirthEvenAtAnyConfidence() {
        var result = evaluate(EntityType.DATE_OF_BIRTH, "Barbara L Axe",
                "Owner's Signature: Barbara L Axe", ValidationOutcome.NOT_APPLICABLE);

        assertFalse(result.plausible());
        assertEquals("DOB_VALUE_NOT_DATE", result.reasonCode());
    }

    @Test
    void rejectsFinancialAndDocumentDatesAsDateOfBirth() {
        assertFalse(evaluate(EntityType.DATE_OF_BIRTH, "05-22-2026",
                "First Payment Date 05-22-2026", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertFalse(evaluate(EntityType.DATE_OF_BIRTH, "04-19-2026",
                "Contract # 00015-2600124 Date: 04-19-2026", ValidationOutcome.NOT_APPLICABLE).plausible());
    }

    @Test
    void nearbyBirthLabelDoesNotLegitimizeAnUnrelatedFinancialDate() {
        var result = evaluate(EntityType.DATE_OF_BIRTH, "05-22-2026",
                "Date of Birth: 01/05/1980 ........................................................... "
                        + "First Payment Date: 05-22-2026",
                ValidationOutcome.NOT_APPLICABLE);

        assertFalse(result.plausible());
        assertEquals("DOB_CONTEXT_NOT_BIRTH", result.reasonCode());
    }

    @Test
    void acceptsPlausibleBirthDateWithBirthContext() {
        var result = evaluate(EntityType.DATE_OF_BIRTH, "01/05/1980",
                "Customer Date of Birth: 01/05/1980", ValidationOutcome.SUPPORTS);

        assertTrue(result.plausible());
    }

    @Test
    void a9xxValueTheAiReportsAsAnSsnIsAcceptedLikeAnyOther() {
        // Task 0138 (owner 2026-11-30): an ITIN is treated as an SSN; its label is not another tax ID's.
        for (String context : java.util.List.of("ITIN: 912-78-1234",
                "Individual Taxpayer Identification Number: 912-78-1234", "Borrower SSN: 912-78-1234",
                "Notes 912-78-1234")) {
            var result = evaluate(EntityType.SSN, "912-78-1234", context, ValidationOutcome.NOT_APPLICABLE);
            assertTrue(result.plausible() && !result.review(), context);
        }
        // A business tax ID label still sends it to a person.
        assertTrue(evaluate(EntityType.SSN, "912-78-1234", "Taxpayer Identification Number: 912-78-1234",
                ValidationOutcome.NOT_APPLICABLE).review());
    }

    @Test
    void ssnShapedBusinessReferenceGoesToAPersonUnlessNeverIssued() {
        // Owner 2026-11-30 (0130 follow-up, option B): an issued-range value behind a business label goes to a person
        // (as task 0103 had it); a never-issued one, which the validator contradicts without an SSN label, is dropped.
        var issued = evaluate(EntityType.SSN, "287-65-4321",
                "Reference Number: 287-65-4321", ValidationOutcome.NOT_APPLICABLE);
        assertTrue(issued.plausible() && issued.review());
        assertEquals("SSN_BUSINESS_IDENTIFIER_CONTEXT", issued.reasonCode());

        var neverIssued = evaluate(EntityType.SSN, "123-45-6789",
                "Reference Number: 123-45-6789", ValidationOutcome.CONTRADICTS);
        assertFalse(neverIssued.plausible());
    }

    @Test
    void genericSsnDiscussionDoesNotLegitimizeNearbyBusinessReference() {
        var result = evaluate(EntityType.SSN, "123-45-6789",
                "Reference Number: 123-45-6789. This notice describes information such as "
                        + "Social Security number and income.",
                ValidationOutcome.SUPPORTS);

        assertTrue(result.plausible() && result.review());
        assertEquals("SSN_BUSINESS_IDENTIFIER_CONTEXT", result.reasonCode());
    }

    @Test
    void acceptsActualSsnWithExplicitContext() {
        assertTrue(evaluate(EntityType.SSN, "123-45-6789",
                "Social Security Number: 123-45-6789", ValidationOutcome.SUPPORTS).plausible());
    }

    @Test
    void corporateFederalIdIsNotAnSsnWhenDualPurposeTaxFormAlsoMentionsSocialSecurityNumber() {
        var result = evaluate(EntityType.SSN, "71-0390438",
                "Entity TRANSFEROR Name WYNDHAM VACATION RESORTS, INC. "
                        + "Federal ID Number 71-0390438 OR Social Security Number",
                ValidationOutcome.SUPPORTS);

        assertFalse(result.plausible());
        assertEquals("SSN_EIN_SHAPE", result.reasonCode());
    }

    @Test
    void einShapeIsRejectedEvenWhenOcrDropsFederalIdLabelButKeepsSsnWording() {
        var result = evaluate(EntityType.SSN, "71-0390438",
                "WYNDHAM VACATION RESORTS INC 71-0390438 Social Security Number",
                ValidationOutcome.NOT_APPLICABLE);

        assertFalse(result.plausible());
        assertEquals("SSN_EIN_SHAPE", result.reasonCode());
    }

    @Test
    void actualSsnRemainsPlausibleInDualPurposeFederalIdOrSsnField() {
        var result = evaluate(EntityType.SSN, "123-45-6789",
                "Federal ID Number OR Social Security Number 123-45-6789",
                ValidationOutcome.SUPPORTS);

        assertTrue(result.plausible());
    }

    @Test
    void maskedCardLastFourIsNotAStandaloneV1Finding() {
        var result = evaluate(EntityType.CREDIT_CARD_NUMBER, "XXXX6304",
                "Credit Card #: XXXX6304", ValidationOutcome.CONTRADICTS);

        assertFalse(result.plausible());
        assertEquals("CARD_NOT_FULL_PAN", result.reasonCode());
    }

    @Test
    void explicitCardContextKeepsPlausibleFullPanEvenWhenLuhnContradicts() {
        var result = evaluate(EntityType.CREDIT_CARD_NUMBER, "4111 1111 1111 1112",
                "Credit Card Number: 4111 1111 1111 1112", ValidationOutcome.CONTRADICTS);

        assertTrue(result.plausible());
    }

    @Test
    void sendsBusinessIdentifierThatOnlyLooksLikePanToAPerson() {
        var result = evaluate(EntityType.CREDIT_CARD_NUMBER, "4111111111111111",
                "Contract Number: 4111111111111111", ValidationOutcome.SUPPORTS);

        // Task 0103 (was: rejected): a locked item the page names otherwise is kept, for a person.
        assertTrue(result.plausible() && result.review());
    }

    @Test
    void acceptsActualCreditScoreAndRejectsExplanatoryRange() {
        assertTrue(evaluate(EntityType.CREDIT_SCORE, "780",
                "Your credit score 780 Source: Equifax", ValidationOutcome.SUPPORTS).plausible());

        assertFalse(evaluate(EntityType.CREDIT_SCORE, "300",
                "The range of scores: Scores range from a low of 300 to a high of 850.",
                ValidationOutcome.SUPPORTS).plausible());
        assertFalse(evaluate(EntityType.CREDIT_SCORE, "850",
                "The range of scores: Scores range from a low of 300 to a high of 850.",
                ValidationOutcome.SUPPORTS).plausible());
    }

    @Test
    void keepsActualScoreWhenTheSamePageAlsoExplainsTheScoreRange() {
        String pageContext = "Your credit score 780 Source: Equifax Date: 12-20-2025. "
                + "What you should know about credit scores: Your credit score is a number that reflects "
                + "the information in your credit report. The range of scores: Scores range from a low "
                + "of 300 to a high of 850.";

        assertTrue(evaluate(EntityType.CREDIT_SCORE, "780", pageContext,
                ValidationOutcome.SUPPORTS).plausible());
        assertFalse(evaluate(EntityType.CREDIT_SCORE, "300", pageContext,
                ValidationOutcome.SUPPORTS).plausible());
        assertFalse(evaluate(EntityType.CREDIT_SCORE, "850", pageContext,
                ValidationOutcome.SUPPORTS).plausible());
    }

    @Test
    void aBareThreeDigitNumberTheAiCallsAScoreGoesToAPerson() {
        // Task 0103 (was: rejected): without score words the AI's reading is kept, for a person to decide.
        var result = evaluate(EntityType.CREDIT_SCORE, "720", "Invoice quantity: 720 units",
                ValidationOutcome.NOT_APPLICABLE);
        assertTrue(result.plausible() && result.review());
    }

    @Test
    void aDateWithoutAnyLabelGoesToAPerson() {
        var result = evaluate(EntityType.DATE_OF_BIRTH, "03/14/1979", "Lucia 03/14/1979",
                ValidationOutcome.NOT_APPLICABLE);
        assertTrue(result.plausible() && result.review());
    }

    @Test
    void theNewKindsAreCheckedForTheirShapeOnly() {
        assertTrue(evaluate(EntityType.BANK_ROUTING_NUMBER, "021000021", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertFalse(evaluate(EntityType.BANK_ROUTING_NUMBER, "02100002", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertTrue(evaluate(EntityType.CVV, "734", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertFalse(evaluate(EntityType.CVV, "73", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertTrue(evaluate(EntityType.PIN, "8264", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertTrue(evaluate(EntityType.DRIVERS_LICENSE_NUMBER, "D4417202", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertFalse(evaluate(EntityType.ITIN, "812-78-1234", "", ValidationOutcome.NOT_APPLICABLE).plausible());
    }

    @Test
    void aWashingtonLicenceHasOnlyThreeDigitsAndIsStillALicence() {
        // Working-10 leak (round 20261214-143134): the AI found it under its label, and the shape check threw it away.
        assertTrue(evaluate(EntityType.DRIVERS_LICENSE_NUMBER, "SMITHJD123AB", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertTrue(evaluate(EntityType.DRIVERS_LICENSE_NUMBER, "DOE**JD123AB", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertTrue(evaluate(EntityType.DRIVERS_LICENSE_NUMBER, "WDLAB12CD34E", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertFalse(evaluate(EntityType.DRIVERS_LICENSE_NUMBER, "SMITHJ123AB", "", ValidationOutcome.NOT_APPLICABLE).plausible());
        assertFalse(evaluate(EntityType.PASSPORT_NUMBER, "SMITHJD123AB", "", ValidationOutcome.NOT_APPLICABLE).plausible());
    }

    // ------------------------------------------------------------------ task 0130, items 3 and 4 (D7)

    @Test
    void d7FormReferenceIsNotAnSsn() {
        // The validator contradicts a never-issued value with no SSN label: dropped.
        assertFalse(evaluate(EntityType.SSN, "123-45-6789", "Form Reference 123-45-6789",
                ValidationOutcome.CONTRADICTS).plausible());
        // Without that answer the policy does not drop it on the label alone (fail closed, owner 2026-11-30).
        for (ValidationOutcome validation : java.util.List.of(ValidationOutcome.SUPPORTS, ValidationOutcome.NOT_APPLICABLE)) {
            var result = evaluate(EntityType.SSN, "123-45-6789", "Form Reference 123-45-6789", validation);
            assertTrue(result.plausible() && result.review(), validation.name());
        }
        // An issued-range value behind a business label: a person decides (option B).
        var issued = evaluate(EntityType.SSN, "287-65-4321", "Account ref 287-65-4321", ValidationOutcome.NOT_APPLICABLE);
        assertTrue(issued.plausible() && issued.review());
    }

    @Test
    void anSsnLabelStillWinsOverABusinessLabelFurtherAway() {
        var result = evaluate(EntityType.SSN, "287-65-4321", "Account ref A-1 SSN: 287-65-4321",
                ValidationOutcome.SUPPORTS);
        assertTrue(result.plausible() && !result.review(), result.reasonCode());
    }

    @Test
    void d7ServicingReferenceFailingTheCheckDigitIsNotACard() {
        var result = evaluate(EntityType.CREDIT_CARD_NUMBER, "6011223344556678",
                "Servicing Reference 6011223344556678", ValidationOutcome.CONTRADICTS);
        assertFalse(result.plausible());
        assertEquals("CARD_LUHN_NO_CARD_LABEL", result.reasonCode());
        // Without any label either: not a card.
        assertFalse(evaluate(EntityType.CREDIT_CARD_NUMBER, "6011223344556678", "6011223344556678",
                ValidationOutcome.CONTRADICTS).plausible());
    }

    @Test
    void aRoutingNumberFailingItsCheckDigitIsNotOneUnlessItsLabelOwnsIt() {
        assertFalse(evaluate(EntityType.BANK_ROUTING_NUMBER, "021000022", "Ref 021000022",
                ValidationOutcome.CONTRADICTS).plausible());
        // The validator gives no opinion when a routing label owns it (a misread or typo): kept.
        assertTrue(evaluate(EntityType.BANK_ROUTING_NUMBER, "021000022", "Routing number 021000022",
                ValidationOutcome.NOT_APPLICABLE).plausible());
        assertTrue(evaluate(EntityType.BANK_ROUTING_NUMBER, "021000021", "Routing number 021000021",
                ValidationOutcome.SUPPORTS).plausible());
    }

    // ------------------------------------------------------------------ task 0130, item 7 (map 01 #7)

    @Test
    void aBirthDateLabelIsNotTakenForAnotherDateLabel() {
        // "Date" inside "Birth Date" is the birth label's own word.
        var result = evaluate(EntityType.DATE_OF_BIRTH, "01/02/1980", "Birth Date 01/02/1980",
                ValidationOutcome.SUPPORTS);
        assertTrue(result.plausible() && !result.review(), result.reasonCode());
    }

    @Test
    void anotherDateLabelAfterTheBirthDateDoesNotOwnIt() {
        var result = evaluate(EntityType.DATE_OF_BIRTH, "01/02/1980",
                "DOB: 01/02/1980 Issue Date 03/04/2020", ValidationOutcome.SUPPORTS);
        assertTrue(result.plausible() && !result.review(), result.reasonCode());
        // The issue date itself is still not a birth date.
        assertFalse(evaluate(EntityType.DATE_OF_BIRTH, "03/04/2020",
                "DOB: 01/02/1980 Issue Date 03/04/2020", ValidationOutcome.NOT_APPLICABLE).plausible());
    }

    private SensitiveCandidatePlausibilityPolicy.Evaluation evaluate(EntityType type,
                                                                     String value,
                                                                     String context,
                                                                     ValidationOutcome validation) {
        return policy.evaluate(type, value, context, true, validation);
    }

    // --- date-stray-mark (design chat's review of run 203446, #146) -----------------------------------------------------

    @org.junit.jupiter.api.AfterEach
    void strayMarkOff() {
        SensitiveCandidatePlausibilityPolicy.strayMarkAfterMonth(false);
    }

    @Test
    void aBirthDateWithAStrayColonAfterItsMonthIsADateWhenTheSwitchIsOn() {
        // "born" read as "bom.": no birth label is left, so the date goes to a person, never dropped.
        String context = "Applicant Jane Q. Sample, SSN 123-45-6789, bom. July: 27, 1964, residing at 1 Main Street";
        var off = evaluate(EntityType.DATE_OF_BIRTH, "July: 27, 1964", context, ValidationOutcome.NOT_APPLICABLE);
        assertEquals("DOB_VALUE_NOT_DATE", off.reasonCode(), "switch off: dropped (the miss)");
        SensitiveCandidatePlausibilityPolicy.strayMarkAfterMonth(true);
        var on = evaluate(EntityType.DATE_OF_BIRTH, "July: 27, 1964", context, ValidationOutcome.NOT_APPLICABLE);
        assertEquals("DOB_NO_BIRTH_LABEL", on.reasonCode());
        assertTrue(on.review(), "a person decides");
        // Under its birth label the same date is a birth date; "Jul." reads the same way.
        assertTrue(evaluate(EntityType.DATE_OF_BIRTH, "Jul. 27, 1964", "born Jul. 27, 1964",
                ValidationOutcome.NOT_APPLICABLE).plausible());
    }

    @Test
    void onlyOneMarkRightAfterAMonthWordIsReadAway() {
        SensitiveCandidatePlausibilityPolicy.strayMarkAfterMonth(true);
        for (String value : List.of("July:: 27, 1964", "Name: 27, 1964", "July 27:, 1964", "27: July 1964")) {
            assertEquals("DOB_VALUE_NOT_DATE", evaluate(EntityType.DATE_OF_BIRTH, value, "Date of Birth " + value,
                    ValidationOutcome.NOT_APPLICABLE).reasonCode(), value);
        }
    }
}
