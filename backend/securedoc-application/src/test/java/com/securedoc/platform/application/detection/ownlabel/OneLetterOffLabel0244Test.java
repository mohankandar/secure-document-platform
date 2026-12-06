package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Task 0244 part 2 (design chat 6 Dec 02:36: generic, not one spelling): a label that reads as the kind's own label with
 * one letter stray, missing, doubled or changed (letters joined, 8 or more), plus a valid value shape, is the kind's
 * label: before the value on its row, in brackets after it, or in the cell directly above. Both conditions, or as
 * before. Synthetic values only.
 */
class OneLetterOffLabel0244Test {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private static Outcome eval(String page, EntityType kind, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static void covered(String page, EntityType kind, String value) {
        Outcome o = eval(page, kind, value);
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    private static void notCovered(String page, EntityType kind, String value) {
        Outcome o = eval(page, kind, value);
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    // ---------------------------------------------------------------- covered: a one-letter miss plus a valid shape

    @Test
    void aDoubledLetterBeforeTheDate() {
        covered("Applicant\nDate off Birth: 05/06/1990\nPhone: none", EntityType.DATE_OF_BIRTH, "05/06/1990");
    }

    @Test
    void aDoubledLetterInBracketsAfterTheDate() {
        covered("Applicant\n05/06/1990 (Date off Birth (mm/dd/yyyy))\nPhone: none", EntityType.DATE_OF_BIRTH,
                "05/06/1990");
    }

    @Test
    void aMissingLetterInTheCaptionAbove() {
        covered("Name                        Date of Bith\nKendra Szymanski            05/06/1990",
                EntityType.DATE_OF_BIRTH, "05/06/1990");
    }

    @Test
    void aMissingLetterInAPassportLabel() {
        covered("Travel document\nPasport Number: X12345678\nIssued by: State", EntityType.PASSPORT_NUMBER,
                "X12345678");
    }

    @Test
    void aStrayLetterInALicenceLabel() {
        covered("Applicant\nDriver's Licensse: YK1234567Z\nState: ID", EntityType.DRIVERS_LICENSE_NUMBER, "YK1234567Z");
    }

    // ---------------------------------------------------------------- the other way: as before

    @Test
    void dateOfBookingIsNoBirthLabel() {
        notCovered("Reservation\nDate of booking: 05/06/1990\nRoom 12", EntityType.DATE_OF_BIRTH, "05/06/1990");
    }

    @Test
    void dateOfBillIsNoBirthLabel() {
        notCovered("Statement\nDate of bill: 05/06/2024\nAmount due", EntityType.DATE_OF_BIRTH, "05/06/2024");
    }

    @Test
    void twoLettersOffIsNotEnough() {
        // "Birht": two letters swapped are two edits.
        notCovered("Applicant\nDate off Birht: 05/06/1990\nPhone: none", EntityType.DATE_OF_BIRTH, "05/06/1990");
    }

    @Test
    void aDateThatIsNoBirthDateStaysAsBefore() {
        // A one-letter miss but no valid shape: a date in the future is no date of birth.
        notCovered("Applicant\nDate off Birth: 05/06/2031\nPhone: none", EntityType.DATE_OF_BIRTH, "05/06/2031");
    }

    @Test
    void aShortCodeIsNeverGuessed() {
        // "DLN" one letter off ("DLM") is under 8 letters: only an exact entry counts.
        notCovered("Applicant\nDLM: YK1234567Z\nState: ID", EntityType.DRIVERS_LICENSE_NUMBER, "YK1234567Z");
    }

    @Test
    void anotherKindsLabelOnTheValuesRowKeepsTheOutcome() {
        // The number right after "Account No." on its row, a near miss of a licence label in brackets after it.
        notCovered("Applicant\nAccount No. YK1234567Z (Drivers Licensse)\nState: ID", EntityType.DRIVERS_LICENSE_NUMBER,
                "YK1234567Z");
    }
}
