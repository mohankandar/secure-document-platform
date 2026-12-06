package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Task 0244 (B's round on `0feac40e`, v6e-12's bank application p1, LEFT_READABLE): each value's label stands after it in
 * brackets, "&lt;date&gt; (Date of Birth (mm/dd/yyyy))" and "&lt;number&gt; (DL No.)". The reading service read the labels
 * as "Date off Birth" and "DLI No.", so Find covered neither and the final check (which reads them as printed) found
 * both. Like "pl"/"d1" for "DL" and "cwv" for "CVV", these two readings are label data. Synthetic values only.
 */
class LabelAfterInBrackets0244Test {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);
    /** The page's rows as the reading service gave them (values made up). */
    private static final String READ = "Applicant\nKendra V. Szymanski (Name)\nSS#: 123-45-6789\n"
            + "05/06/1990 (Date off Birth (mm/dd/yyyy))\n(208) 555-0142 (Phone)\n"
            + "Address: 1234 Prairie View Ln, Boise, ID 83702\nYK1234567Z (DLI No.)\nState: ID";
    /** As printed (and as the final check reads it). */
    private static final String PRINTED = READ.replace("Date off Birth", "Date of Birth").replace("DLI No.", "DL No.");

    private static Outcome eval(String page, EntityType kind, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void dateOffBirthInBracketsAfterTheDateNamesTheDateOfBirth() {
        Outcome o = eval(READ, EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void dliNoInBracketsAfterTheNumberNamesTheLicence() {
        Outcome o = eval(READ, EntityType.DRIVERS_LICENSE_NUMBER, "YK1234567Z");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void asPrintedBothWereAlreadyCovered() {
        assertEquals(Outcome.Decision.COVER, eval(PRINTED, EntityType.DATE_OF_BIRTH, "05/06/1990").decision());
        assertEquals(Outcome.Decision.COVER, eval(PRINTED, EntityType.DRIVERS_LICENSE_NUMBER, "YK1234567Z").decision());
    }

    @Test
    void anotherDateBesideDateOffBirthIsNotADateOfBirth() {
        // The other way: "Date off" alone (no "Birth") names no birth date.
        String page = "Loan Application\n05/06/2024 (Date off)\nSigned";
        Outcome o = eval(page, EntityType.DATE_OF_BIRTH, "05/06/2024");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void dliIsNoLabelOfAnotherKind() {
        // The other way: "DLI No." names a licence, never a passport.
        Outcome o = eval(READ, EntityType.PASSPORT_NUMBER, "YK1234567Z");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }
}
