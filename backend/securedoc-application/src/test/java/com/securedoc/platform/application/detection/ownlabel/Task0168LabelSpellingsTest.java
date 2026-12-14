package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.ownlabel.Outcome.Decision;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0168 part 2 (owner D4): the label spellings of US forms and of the v3-v7 sets, one test per spelling group. Under
 * D3 a weak shape with no label it knows is dropped, so a missing spelling is a leak. Each spelling stands before a
 * made-up value of a valid shape and must cover it; labels of something else must still rule a number out.
 */
class Task0168LabelSpellingsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    /** Every spelling that does not cover {@code value} when it stands before it on its row, with its outcome. */
    private static List<String> notCovered(EntityType kind, String value, String... labels) {
        List<String> wrong = new ArrayList<>();
        for (String label : labels) {
            String page = "Applicant J. Sample\n" + label + " " + value + "\nPage 1 of 1";
            int at = page.indexOf(value);
            Outcome o = OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()),
                    TODAY);
            if (o.decision() != Decision.COVER) wrong.add(label + " -> " + o.decision() + " " + o.reason());
        }
        return wrong;
    }

    @Test
    @DisplayName("SSN: SS#, Soc. Sec. No., Social Security #, TIN (SSN), SSN/TIN, S.S.#, SSAN and the rest")
    void ssnSpellings() {
        assertEquals(List.of(), notCovered(EntityType.SSN, "412-55-7531",
                "SSN", "SSN:", "SSN#", "SS#", "SS #", "SS No.", "S.S.N.", "S.S.#", "S.S. No.", "Soc. Sec. No.", "Soc Sec No",
                "Soc. Sec. #", "Soc.Sec.#", "SocSec", "Social Security", "Social Security #", "Social Security No.",
                "Social Security Number:", "Social Sec. No.", "Social Security Account Number", "TIN (SSN)",
                "SSN/TIN", "TIN/SSN", "SSN (or ITIN)", "SSN/ITIN", "SSAN", "Taxpayer ID (SSN)", "Número de Seguro Social"));
    }

    @Test
    @DisplayName("Date of birth: D.O.B., DOB, Birthdate, Date of Birth (MM/DD/YYYY), Birth Date, D/O/B, born and the rest")
    void dateOfBirthSpellings() {
        assertEquals(List.of(), notCovered(EntityType.DATE_OF_BIRTH, "04/05/1961",
                "DOB", "DOB:", "D.O.B.", "D.O.B", "D/O/B", "D-O-B", "Birthdate", "Birth Date", "Birth Dt", "Date of Birth",
                "Date of Birth (MM/DD/YYYY)", "Date of birth (mm/dd/yyyy):", "Birthday", "Born", "Born on", "BDate",
                "Dt. of Birth", "Fecha de Nacimiento"));
    }

    @Test
    @DisplayName("Driver's licence: DL, DL #, DLN, 4d DLN, Driver Lic. No., Operator's License, CDL and the rest")
    void licenceSpellings() {
        assertEquals(List.of(), notCovered(EntityType.DRIVERS_LICENSE_NUMBER, "D1234567",
                "DL", "DL #", "DL#", "DL No.", "D.L.", "DLN", "4d DLN", "Driver Lic. No.", "Drivers Lic #", "Driver's Lic.",
                "Driver's License", "Driver's License No.", "Drivers License Number", "Driver License #",
                "Driver's Licence", "Operator's License", "Operators License", "Operator License", "CDL", "CDL #",
                "Commercial Driver's License", "Licencia de Conducir"));
    }

    @Test
    @DisplayName("Account: Acct, Acct. #, A/C, Account No., Checking Acct, DDA and the rest")
    void accountSpellings() {
        assertEquals(List.of(), notCovered(EntityType.BANK_ACCOUNT_NUMBER, "004417733",
                "Account", "Account #", "Account No.", "Account Number", "Acct", "Acct.", "Acct #", "Acct. #", "Acct No.",
                "A/C", "A/C No.", "Bank Account", "Bank Account No.", "Checking Account", "Checking Acct", "Savings Acct",
                "Deposit Account Number", "DDA", "DDA #", "Account to Draft", "Número de Cuenta"));
    }

    @Test
    @DisplayName("Routing: ABA, ABA #, RTN, Routing No., Transit/Routing, Routing (ABA), Bank ABA / Routing and the rest")
    void routingSpellings() {
        assertEquals(List.of(), notCovered(EntityType.BANK_ROUTING_NUMBER, "021000021",
                "ABA", "ABA #", "ABA No.", "ABA Number", "ABA Routing", "ABA/Routing", "Routing/ABA", "RTN", "R/T",
                "R/T No.", "Routing", "Routing #", "Routing No.", "Routing Number", "Routing (ABA)", "Routing/Transit",
                "Transit/Routing", "Transit Routing", "Routing & Transit", "Transit No.", "Bank Routing No.",
                "Bank ABA / Routing", "Número de Ruta"));
    }

    @Test
    @DisplayName("Card: Card No., Card #, Credit Card Number, PAN, CC#, Visa/MC and the rest")
    void cardSpellings() {
        assertEquals(List.of(), notCovered(EntityType.CREDIT_CARD_NUMBER, "4111 1111 1111 1111",
                "Card", "Card No.", "Card #", "Card Number", "Credit Card", "Credit Card #", "Credit Card No.",
                "Credit Card Number", "Debit Card No.", "CC", "CC#", "CC No.", "PAN", "Primary Account Number",
                "Visa", "Visa/MC", "MC", "Mastercard", "Amex", "Payment Card", "Número de Tarjeta"));
    }

    @Test
    @DisplayName("EIN and ITIN: FEIN, Employer ID No., Tax ID, Fed ID, ITIN and the rest")
    void einAndItinSpellings() {
        assertEquals(List.of(), notCovered(EntityType.EIN, "12-3456789",
                "EIN", "EIN #", "FEIN", "F.E.I.N.", "E.I.N.", "Employer EIN", "Employer ID", "Employer ID No.",
                "Employer Identification Number", "Federal Tax ID", "Fed Tax ID", "Fed ID", "Fed. ID No.",
                "Federal Employer ID", "Tax ID", "Tax ID No.", "TIN"));
        assertEquals(List.of(), notCovered(EntityType.ITIN, "912-70-1234",
                "ITIN", "ITIN #", "ITIN No.", "Individual Taxpayer Identification Number", "Individual Taxpayer ID"));
    }

    @Test
    @DisplayName("Passport, CVV, PIN and credit score: Passport #, PPT No., CVV2, CVV/CVC, Security Code, PIN #, FICO Score")
    void passportCvvPinAndScoreSpellings() {
        assertEquals(List.of(), notCovered(EntityType.PASSPORT_NUMBER, "547812309",
                "Passport", "Passport #", "Passport No.", "Passport Number", "PPT", "PPT No.", "Passport Card No.",
                "Pasaporte"));
        assertEquals(List.of(), notCovered(EntityType.CVV, "123",
                "CVV", "CVV2", "CVC", "CVC2", "CV2", "CSC", "CVV/CVC", "Card Security Code", "Security Code",
                "Sec. Code", "Card Code"));
        assertEquals(List.of(), notCovered(EntityType.PIN, "4821", "PIN", "PIN #", "PIN Code", "P.I.N."));
        assertEquals(List.of(), notCovered(EntityType.CREDIT_SCORE, "712",
                "Credit Score", "Credit Score:", "Credit Score (Experian)", "FICO", "FICO Score", "FICO®", "Beacon",
                "Beacon Score", "VantageScore", "Vantage Score", "Credit Rating",
                // Owner 14 Dec 08:55 (5): fs1w's credit applications print "Pre-screen score" (4 leaks, round 041043).
                "Pre-screen score", "Pre-screen score:", "Prescreen score", "Pre-screened score"));
    }

    @Test
    @DisplayName("Labels of something else still rule a number out: Ref, Trans, DD, ISS, Loan #, Member, License # or CID alone")
    void labelsOfSomethingElseStillWin() {
        String[][] cases = {
                {"SSN", "Ref", "412-55-7531"}, {"SSN", "Trans ID", "412-55-7531"}, {"SSN", "Loan #", "412-55-7531"},
                {"BANK_ACCOUNT_NUMBER", "Member #", "004417733"}, {"BANK_ACCOUNT_NUMBER", "Loan No.", "004417733"},
                {"BANK_ACCOUNT_NUMBER", "Reference No.", "004417733"}, {"DATE_OF_BIRTH", "ISS", "04/05/1961"},
                {"DRIVERS_LICENSE_NUMBER", "DD", "D1234567"}, {"DRIVERS_LICENSE_NUMBER", "License #", "SP12345"},
                {"DRIVERS_LICENSE_NUMBER", "Business License No.", "D1234567"},
                {"DRIVERS_LICENSE_NUMBER", "NMLS License #", "D1234567"},
                {"DRIVERS_LICENSE_NUMBER", "Contractor License", "D1234567"},
                // "CID" alone is no CVV label (often a customer id; task 0062 asks card words near it).
                {"CVV", "CID", "123"}};
        List<String> covered = new ArrayList<>();
        for (String[] c : cases) {
            String page = "Applicant J. Sample\n" + c[1] + " " + c[2] + "\nPage 1 of 1";
            int at = page.indexOf(c[2]);
            Outcome o = OwnLabelRule.evaluate(EntityType.valueOf(c[0]), PageWords.fromText(page),
                    ValuePlace.ofText(at, at + c[2].length()), TODAY);
            if (o.decision() == Decision.COVER) covered.add(c[0] + " after " + c[1]);
        }
        assertEquals(List.of(), covered);
    }
}
