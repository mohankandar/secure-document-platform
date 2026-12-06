package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.ownlabel.Outcome.Decision;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Task 0237 (A's Review cause 7, v6e-20): a driving licence card's "4d LIC NO" names the licence number. "4d" is the
 * card's own field code for it, so "LIC" right after that code is the licence's label. "Lic. No." or "License #" alone
 * stays no licence label (task 0047: a real-estate "License #" must not be covered). Synthetic values only.
 */
class LicNoFieldCode0237Test {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private static Outcome eval(String page, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, PageWords.fromText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void theCardsFieldCodeBeforeLicNoNamesTheLicence() {
        String page = "NY DRIVER LICENSE\n4d LIC NO 123456789\n3 DOB 03/09/1985\n4a ISS 05/01/2021";
        assertEquals(Decision.COVER, eval(page, "123456789").decision());
    }

    @Test
    void theFieldCodeGluedToLicStillNamesTheLicence() {
        String page = "NY DRIVER LICENSE\n4dLIC NO 123456789\n3 DOB 03/09/1985";
        assertEquals(Decision.COVER, eval(page, "123456789").decision());
    }

    @Test
    void licNoWithoutTheFieldCodeIsStillNoLicenceLabel() {
        String page = "Listing agent: Dana Reyes\nLic. No. 123456789\nBrokerage: Harbor Realty";
        assertNotEquals(Decision.COVER, eval(page, "123456789").decision());
    }

    @Test
    void anotherFieldCodeBeforeLicIsNoLicenceLabel() {
        String page = "4a LIC NO 123456789";
        assertNotEquals(Decision.COVER, eval(page, "123456789").decision());
    }

    /** Task 0237 (v6e-09): "Card Verification Value", the CVV's caption in the row above it, names the CVV. */
    @Test
    void cardVerificationValueNamesTheCvv() {
        // Two columns, far apart, as on the form.
        String page = "Credit Card #                    Exp.\n3714 496353 98431                10/27\n"
                + "Card Verification Value          Billing ZIP\n7459                             37263";
        int at = page.indexOf("7459");
        Outcome cvv = OwnLabelRule.evaluate(EntityType.CVV, PageWords.fromText(page), ValuePlace.ofText(at, at + 4),
                TODAY);
        assertEquals(Decision.COVER, cvv.decision(), cvv.toString());
    }

    /** The other way: a "Verification Value" with no card word names no CVV. */
    @Test
    void verificationValueAloneNamesNoCvv() {
        String page = "Verification Value\n7459";
        int at = page.indexOf("7459");
        Outcome cvv = OwnLabelRule.evaluate(EntityType.CVV, PageWords.fromText(page), ValuePlace.ofText(at, at + 4),
                TODAY);
        assertNotEquals(Decision.COVER, cvv.decision());
    }
}
