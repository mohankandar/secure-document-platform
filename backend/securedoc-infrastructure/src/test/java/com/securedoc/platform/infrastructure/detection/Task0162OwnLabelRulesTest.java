package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0162: the rule readers on the one own-label rule, with the lines v6b missed or over-covered (layouts as the v6b
 * generator prints them; values synthetic). Each line says kind=value@confidence/reason; the old readers fail these.
 */
class Task0162OwnLabelRulesTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private List<DetectedEntity> all(String text) {
        return rules.detect(List.of(new PageInput(1, text))).entities().stream()
                .filter(e -> !List.of("EMAIL_ADDRESS", "PHONE_NUMBER").contains(e.entityType())).toList();
    }

    private String found(String text, String kind) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : all(text)) {
            if (!e.entityType().equals(kind)) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset()).append('@').append(e.confidence());
            if (e.reasonCode() != null) b.append('/').append(e.reasonCode());
        }
        return b.toString();
    }

    @Test
    @DisplayName("DET-08 (E3): a date of birth written in words after \"born\" (v6b credit authorization)")
    void writtenOutBirthDate() {
        String text = "I, Dana Q. Sample, born December 9, 1989, Social Security number ending in 4321, authorize "
                + "Sample Lending LLC to obtain my consumer report in connection with Loan 7700123456.";
        assertEquals("December 9, 1989@0.95", found(text, "DATE_OF_BIRTH"));
        assertEquals("born on July 17, 1971".substring(8) + "@0.95", found("She was born on July 17, 1971.", "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("DET-09 (E4): labelled last fours: \"ending in\", \"XXX-XX-####\", \"(last four only)\" carry the last-four detector")
    void labelledLastFours() {
        String sentence = "Social Security number ending in 4321, authorize";
        List<DetectedEntity> s = all(sentence);
        assertEquals(1, s.size());
        assertEquals("4321", sentence.substring(s.get(0).startOffset(), s.get(0).endOffset()));
        assertEquals(SensitiveDataDetectionPort.SSN_LAST_FOUR_DETECTOR, s.get(0).detectorName());
        assertEquals(0.95, s.get(0).confidence());

        String stub = "Employee   R. Sample     Employee ID  E123456\nSSN        XXX-XX-4321   Pay Date     11/06/2026";
        assertEquals("4321@0.95", found(stub, "SSN"), "the visible four of a masked SSN with its label");
        assertEquals("", found(stub, "DATE_OF_BIRTH"), "a pay date is no date of birth");

        String addendum = "Owner Social Security Number on file (last four only): XXX-XX-4321. No other identifiers.";
        assertEquals("4321@0.95", found(addendum, "SSN"));

        assertEquals("", found("Card on file ending in 1111", "SSN"), "a card's last four is no SSN");
        assertEquals("", found("Ref ending in 4321", "SSN"));
    }

    @Test
    @DisplayName("DET-10 (E7): MRZ line 2: date of birth and passport number by place and check digits; a bad check digit to a person")
    void mrz() {
        String number = "C03005988";
        String dob = "890317";
        String line = number + check(number) + "USA" + dob + check(dob) + "F" + "300101" + check("300101");
        line = (line + "<".repeat(44)).substring(0, 42) + "<0";
        String text = "P<USASAMPLE<<DANA<Q<<<<<<<<<<<<<<<<<<<<<<<<<\n" + line;
        assertEquals(dob + "@0.95", found(text, "DATE_OF_BIRTH"));
        assertEquals(number + "@0.95", found(text, "PASSPORT_NUMBER"));

        String bad = line.substring(0, 19) + ((line.charAt(19) - '0' + 1) % 10) + line.substring(20);
        assertEquals(dob + "@0.7/SHAPE_NOT_VALID", found("P<USASAMPLE<<DANA<<<\n" + bad, "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("DET-11: signing, issue, expiry and pay dates are never a date of birth")
    void otherDates() {
        assertEquals("", found("Borrower signature ______________  Date Signed 11/20/2026", "DATE_OF_BIRTH"));
        assertEquals("", found("Signed: 03/09/1985", "DATE_OF_BIRTH"));
        assertEquals("", found("4a ISS 05/01/2021  4b EXP 03/09/2029", "DATE_OF_BIRTH"));
        assertEquals("", found("Statement Date 10/31/1990", "DATE_OF_BIRTH"));
        // R41 gone: another date word near a labelled date of birth does not drop it.
        assertEquals("01/02/1980@0.95",
                found("Date of birth: 01/02/1980 (licence issued 2020, expires 2028)", "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("DET-12: transaction references, DD numbers, loan and member numbers are no account, licence, score or CVV")
    void labelsOfSomethingElse() {
        String statement = "10/02 Transaction Ref 0044177331 ACH debit 125.00\nTrans ID 7700123456 Card purchase";
        assertEquals("", found(statement, "BANK_ACCOUNT_NUMBER"));
        String card = "4d DLN S530429100123\n5 DD 0044177331220\n3 DOB 03/09/1985";
        assertEquals("S530429100123@0.95", found(card, "DRIVERS_LICENSE_NUMBER"));
        assertEquals("03/09/1985@0.95", found(card, "DATE_OF_BIRTH"));
        assertEquals("", found("Loan # 7700123456  Member Number 34393009454", "BANK_ACCOUNT_NUMBER"));
        assertEquals("", found("Unit 742  Suite 515", "CREDIT_SCORE"));
        assertEquals("", found("Card 4111 1111 1111 1111\nApt 123", "CVV"), "R100 gone: no CVV from a nearby card");
    }

    @Test
    @DisplayName("DET-06 (D3): no label: a strong shape to a person, a weak one dropped")
    void noLabel() {
        assertEquals("412-55-7531@0.7/STRONG_SHAPE_NO_LABEL", found("Notes 412-55-7531", "SSN"));
        assertEquals("", found("Notes 34393009454", "BANK_ACCOUNT_NUMBER"));
        assertEquals("", found("Notes AB1234567", "PASSPORT_NUMBER"));
        assertEquals("", found("Notes AB1234567", "DRIVERS_LICENSE_NUMBER"));
        assertEquals("", found("Notes 03/09/1985", "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("D10: a labelled SSN in any range is covered; an SSN shape under another label goes to a person with the label")
    void d10() {
        assertEquals("666-12-3456@0.95", found("SSN 666-12-3456", "SSN"));
        List<DetectedEntity> ref = all("Reference No. 412-55-7531");
        assertEquals(1, ref.size());
        assertEquals("OTHER_LABEL_CLAIMS", ref.get(0).reasonCode());
        assertEquals("Reference", ref.get(0).labelWords());
    }

    @Test
    @DisplayName("DET-07 (E10): a column header in a URLA-style table")
    void columnHeader() {
        String text = "Borrower Name          Social Security Number     Date of Birth\n"
                + "Dana Q. Sample         412-55-7531                03/09/1985\n"
                + "Rory P. Sample         523-61-4410                11/17/1990\n";
        assertEquals("412-55-7531@0.95 523-61-4410@0.95", found(text, "SSN"));
        assertEquals("03/09/1985@0.95 11/17/1990@0.95", found(text, "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("DET-14 / DET-15: card labelled account; routing with and without its check digit and label")
    void cardsAndRouting() {
        assertEquals("4111 1111 1111 1111@0.95", found("Account Number 4111 1111 1111 1111", "CREDIT_CARD_NUMBER"));
        String routing = OptInPatternDetectorTest.aba("03200071");
        // A routing number is no kind: never found, with its label or without.
        assertEquals("", found("Routing number " + routing, "BANK_ROUTING_NUMBER"));
        assertEquals("", found("Memo " + routing, "BANK_ROUTING_NUMBER"));
    }

    @Test
    @DisplayName("Every finding for a person carries its reason code; covered ones carry their label words")
    void reasonsAndLabels() {
        for (DetectedEntity e : all("SSN 412-55-7531\nNotes 523-61-4410\nDOB 13/45/1990")) {
            if (e.confidence() < 0.80) assertTrue(e.reasonCode() != null, e.entityType());
            else assertTrue(e.labelWords() != null && e.reasonCode() == null, e.entityType());
        }
    }

    private static String check(String field) {
        return String.valueOf(OwnLabelRuleReader.checkDigit(field));
    }
}
