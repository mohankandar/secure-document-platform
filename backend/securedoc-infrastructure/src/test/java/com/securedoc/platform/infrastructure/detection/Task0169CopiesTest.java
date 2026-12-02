package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.service.FindingLocationMapper;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0169: the three v7x documents the final check stopped (REDACTION_VALUE_IN_OUTPUT_TEXT) each had a printed copy
 * of a value that detection never found, so it was never boxed. The page texts below are the ones the product read on
 * those files (synthetic values): the paystub's typed text, and Tesseract's reading of the two passport scans. Each line
 * says value@confidence/reason; the old rules fail these.
 */
class Task0169CopiesTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private String found(String text, String kind) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals(kind)) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset()).append('@').append(e.confidence());
            if (e.reasonCode() != null) b.append('/').append(e.reasonCode());
        }
        return b.toString();
    }

    private static final String PAYSTUB = """
            EARNINGS STATEMENT
            Coastal Ridge Hospitality LLC
            Employee R. Sample SSN XXX-XX-2022 Pay Date 11/06/2026
            SSN (last four only): 2022
            Verified by phone: 2022 (last four of SSN)
            SYNTHETIC TEST DOCUMENT - fictitious companies, people and numbers""";

    @Test
    @DisplayName("DET-09: a labelled last four printed three times is found three times (v7x-05 paystub)")
    void everyLabelledLastFourOnThePaystub() {
        // Before 0169 the third was dropped: "phone:" before it was read as another field's label, although the label in
        // brackets right after it names the value. Only the four digits are the value ("XXX-XX-" is a mask, not a value).
        assertEquals("2022@0.95 2022@0.95 2022@0.95", found(PAYSTUB, "SSN"));
    }

    @Test
    @DisplayName("DET-09: a bracketed label after the value outranks another field's label only when it names the kind")
    void aBracketAfterOnlyWinsForItsOwnKind() {
        assertEquals("2022@0.95", found("Verified by phone: 2022 (last four of SSN)", "SSN"));
        assertEquals("", found("Verified by phone: 2022 (extension)", "SSN"), "a bracket naming nothing changes nothing");
        assertEquals("", found("Pay Date: 2022 (year)", "SSN"));
    }

    @Test
    @DisplayName("DET-09: when the value could be what the label before names too, both labels stand: a person decides")
    void aValueThatFitsBothLabelsGoesToAPerson() {
        // Nine digits after "phone:" could be a phone number: "(SSN)" after it does not decide alone.
        assertEquals("412557531@0.7/TWO_LABELS_CLAIM", found("Verified by phone: 412557531 (SSN)", "SSN"));
        // A year after a date label could be the date.
        assertEquals("2022@0.7/TWO_LABELS_CLAIM", found("Pay Date: 2022 (last four of SSN)", "SSN"));
    }

    /** Tesseract's reading of v7x-06 (valid MRZ): the filler "<<<<<<" of line 2 came out as "ese". */
    private static final String PASSPORT_SCAN = """
            PASSPORT
            United States of America
            Surname: SAMPLE Given names: DANA
            Passport No. A72556121
            Date of birth 07/02/1969
            P<USASAMPLE<<DANA< <<< cK SK KEK
            A725561213USA6907020F3101012<<<<<<ese<<<<<02
            SYNTHETIC TEST DOCUMENT - fictitious companies, people and numbers""";

    @Test
    @DisplayName("DET-10: an OCR-damaged MRZ filler no longer hides the line's date of birth and passport number (v7x-06)")
    void anMrzLineWithDamagedFiller() {
        assertEquals("07/02/1969@0.95 690702@0.95", found(PASSPORT_SCAN, "DATE_OF_BIRTH"));
        assertEquals("A72556121@0.95 A72556121@0.95", found(PASSPORT_SCAN, "PASSPORT_NUMBER"));
    }

    @Test
    @DisplayName("DET-10: OCR put spaces into the MRZ line: the values are still found, each over its own characters")
    void anMrzLineWithSpaces() {
        String scan = PASSPORT_SCAN.replace("A725561213USA6907020F3101012<<<<<<ese<<<<<02",
                "A725561213USA6 907 020F3101012<<<<<<ese<<<<<02");
        assertEquals("07/02/1969@0.95 6 907 02@0.95", found(scan, "DATE_OF_BIRTH"));
        assertEquals("A72556121@0.95 A72556121@0.95", found(scan, "PASSPORT_NUMBER"));
    }

    @Test
    @DisplayName("DET-10: an MRZ line not read as 44 characters goes to a person (its share of the line is not sure)")
    void anMrzLineOfTheWrongLengthGoesToAPerson() {
        String scan = PASSPORT_SCAN.replace("A725561213USA6907020F3101012<<<<<<ese<<<<<02",
                "A725561213USA6907020F3101012<<<<<cc<cc<c<c<<02");
        assertEquals("07/02/1969@0.95 690702@0.7/CHARACTERS_UNSURE", found(scan, "DATE_OF_BIRTH"));
        assertEquals("A72556121@0.7/CHARACTERS_UNSURE A72556121@0.95", found(scan, "PASSPORT_NUMBER"));
    }

    @Test
    @DisplayName("DET-10: an MRZ value's box is its share of the line, even when OCR gives the whole line one place")
    void anMrzValuesBoxIsItsShareOfTheLine() {
        String line = "A725561213USA6907020F3101012<<<<<<ese<<<<<02";
        String text = "Passport No. A72556121\n" + line;
        int start = text.indexOf(line);
        // OCR: one word, one place, for the whole line: 0.10 to 0.54 of the page width (0.01 a character).
        var page = new PageText(1, 1000, 1000, text,
                List.of(new TextSpan(start,
                        start + line.length(), 0.10, 0.50, 0.44, 0.02, 0.9)));
        var dob = FindingLocationMapper.resolveBoundingBox(
                page, start + 13, start + 19, SensitiveDataDetectionPort.MRZ_DETECTOR).orElseThrow();
        // Characters 14-19 (index 13-18): 0.23 to 0.29, with the usual 0.002 pad.
        assertEquals(0.228, dob.left(), 1e-9);
        assertEquals(0.064, dob.width(), 1e-9);
        assertTrue(dob.left() > 0.10 + 13 * 0.01 - 0.0025, "the nationality's last letter is not covered");
        var number = FindingLocationMapper.resolveBoundingBox(
                page, start, start + 9, SensitiveDataDetectionPort.MRZ_DETECTOR).orElseThrow();
        assertEquals(0.098, number.left(), 1e-9);
        assertEquals(0.094, number.width(), 1e-9);
        // Any other detector: the OCR word's place, the whole line.
        var whole = FindingLocationMapper.resolveBoundingBox(
                page, start, start + 9, "own-label-rule").orElseThrow();
        assertTrue(whole.width() > 0.44, "without the MRZ detector the whole word is the box");
        // Not 44 characters: no share (the reader has sent it to a person; the word's place stands).
        String longer = line + "<<";
        var page46 = new PageText(1, 1000, 1000, longer,
                List.of(new TextSpan(0, longer.length(),
                        0.10, 0.50, 0.46, 0.02, 0.9)));
        assertTrue(FindingLocationMapper.resolveMrzBox(page46, 13, 19).isEmpty());
    }

    @Test
    @DisplayName("DET-10: OCR misread the MRZ number's first letter (v7x-07): its check digit fails, so it goes to a person")
    void anMrzNumberThatFailsItsCheckDigitGoesToAPerson() {
        String scan = PASSPORT_SCAN.replace("A725561213USA6907020", "B069210325USA7104160")
                .replace("A72556121", "E06921032").replace("07/02/1969", "04/16/1971");
        assertEquals("B06921032@0.7/SHAPE_NOT_VALID E06921032@0.95", found(scan, "PASSPORT_NUMBER"));
        // v7x-07's date of birth in the MRZ has a wrong check digit on purpose (expected: to a person).
        assertEquals("04/16/1971@0.95 710416@0.7/SHAPE_NOT_VALID", found(scan, "DATE_OF_BIRTH"));
    }

    @Test
    @DisplayName("DET-10: an MRZ-shaped line still needs its fixed part: a long code with a broken middle is no MRZ")
    void aDamagedFixedPartIsNoMrz() {
        assertEquals("", found("A725561213USA69O7020F3101012<<<<<<ese<<<<<02", "DATE_OF_BIRTH"));
        assertEquals("", found("A725561213US 6907020F3101012<<<<<<ese<<<<<02", "PASSPORT_NUMBER"));
    }

    @Test
    @DisplayName("DET-27: a value inside a longer number is found whole (\"Acct 000123456789\")")
    void anAccountNumberIsFoundWhole() {
        assertEquals("000123456789@0.95",
                found("Bank statement for checking\nAcct 000123456789\nDeposits and withdrawals", "BANK_ACCOUNT_NUMBER"));
    }
}
