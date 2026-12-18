package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0147 (owner's v4 test, defects D13, D16, D18) on the rules path, with the real text of the v4 pages: Tesseract's
 * readings of the scanned ID copies in four page modes ({@code v4-ocr/*-psmN.txt}) and the autopay form's text layer.
 * Synthetic test documents: fictional people and numbers.
 */
class Task0147FalseAlarmsRulesTest {

    private final LocalRuleBasedDetectionAdapter adapter = new LocalRuleBasedDetectionAdapter();

    /** D13: "EXP 03/17/2031" was a date of birth (0.60, OCR-lowered to 0.34). A future or expiry date never is. */
    @Test
    void anExpiryDateIsNeverADateOfBirth() throws IOException {
        for (String mode : List.of("3", "4", "6", "11")) {
            String text = page("610019058872-id-copy-psm" + mode + ".txt");
            assertTrue(dates(text).stream().noneMatch(v -> v.contains("2031")), "psm " + mode + ": " + dates(text) + " " + confidences(text, "DATE_OF_BIRTH"));
        }
        // The card's two rows read as one line (the shape that gave 0.60 before): only the birth date is one.
        String row = "DL E03869261\nDOB 03/17/1980 EXP 03/17/2031\nNAME HALVORSEN, STEVEN";
        assertEquals(List.of("03/17/1980"), dates(row));
        for (String label : List.of("Expires", "Expiration", "Valid until", "Issued")) {
            assertEquals(List.of(), dates("DOB: see card\n" + label + " 03/17/2021"), label);
        }
    }

    /** Control: a real date of birth beside an expiry date on an ID is still found, with its label covered. */
    @Test
    void theRealDateOfBirthBesideAnExpiryDateIsStillFound() throws IOException {
        String text = page("610019058872-id-copy-psm11.txt");
        assertTrue(dates(text).stream().anyMatch(v -> v.startsWith("03/17/1980")), dates(text).toString());
        assertTrue(confidences("DOB 03/17/1980 EXP 03/17/2031", "DATE_OF_BIRTH").stream().allMatch(c -> c >= 0.90));
    }

    /** D16: an ID copy has no bank words, so no number on it is a bank account or routing number. */
    @Test
    void noBankContextNoBankNumbers() throws IOException {
        for (String doc : List.of("610098955906", "610019058872")) {
            for (String mode : List.of("3", "4", "6", "11")) {
                String text = page(doc + "-id-copy-psm" + mode + ".txt");
                assertEquals(List.of(), values(text, "BANK_ACCOUNT_NUMBER"), doc + " psm " + mode);
                assertEquals(List.of(), values(text, "BANK_ROUTING_NUMBER"), doc + " psm " + mode);
            }
        }
        // The product's own OCR of 610098955906-id-copy p.1 (DEFECTS-2026-11-30, D14 and D15): flagged 0.61 and 0.70.
        String product = "Copy of Identification - attached to Contract No. 610098955906\n"
                + "Member Number 148936221 30 - verified by sales office\nSTATE OF FL - DRIVER LICENSE\n"
                + "DL G256-692-43-225-5\nDOB 01/28/1980\nNAME WHITFIELD, JESSICA\nEXP 01/28/2031";
        assertEquals(List.of(), values(product, "BANK_ACCOUNT_NUMBER"));
        assertEquals(List.of(), values(product, "BANK_ROUTING_NUMBER"));
        // The same words with OCR's line breaks inside the title and the member line (as psm 11 reads this card).
        String split = "Copy of Identification - attached to Contract No.\n610098955906\nMember Number\n148936221\n30\n"
                + "verified by sales office\nSTATE OF FL - DRIVER LICENSE";
        assertEquals(List.of(), values(split, "BANK_ACCOUNT_NUMBER"));
        assertEquals(List.of(), values(split, "BANK_ROUTING_NUMBER"));
        // As the owner's run boxed it: "148936221" (9 characters) and "0098955906" (10) each alone, the label garbled.
        // OCR garbled both labels there ("oe Numbor r", as Tesseract read this card), so no other label vetoed them.
        String boxed = "oe Numbor r 148936221   30 - verified by sales off ice\n"
                + "- Copy of Identification - attached to Cantract Na. 61\n0098955906\nSTATE OF FL - DRIVER LICENSE";
        assertEquals(List.of(), values(boxed, "BANK_ACCOUNT_NUMBER"));
    }

    /** D18: the phone on the autopay form is never a bank number; the account still is (a routing number is no kind). */
    @Test
    void thePhoneOnTheAutopayFormIsNoBankNumberAndTheBankPairStillIs() throws IOException {
        String text = page("610015328228-autopay-enrollment-text.txt");
        List<String> accounts = values(text, "BANK_ACCOUNT_NUMBER");
        assertTrue(accounts.stream().noneMatch(v -> v.contains("555") || v.contains("876")), accounts.toString());
        assertEquals(List.of("93170012131"), accounts);
        assertEquals(List.of(), values(text, "BANK_ROUTING_NUMBER"));
        for (String phone : List.of("Phone (876) 555-0123", "Tel: 876-555-0123", "Mobile 555-0123",
                "Account Owner\nName on Account Maria Castellano\nPhone (876) 555-0123")) {
            assertEquals(List.of(), values("Bank Account Information\n" + phone, "BANK_ACCOUNT_NUMBER"), phone);
        }
    }

    /** Control: an account number with its label on a bank page is still found. */
    @Test
    void aLabelledAccountOnABankPageIsStillFound() {
        assertEquals(List.of("93170012131"), values("Bank Name Riverbend Savings Bank\nAccount Number 93170012131",
                "BANK_ACCOUNT_NUMBER"));
    }

    private List<String> dates(String text) {
        return values(text, "DATE_OF_BIRTH");
    }

    private List<String> values(String text, String kind) {
        return found(text, kind).stream().map(e -> text.substring(e.startOffset(), e.endOffset())).toList();
    }

    private List<Double> confidences(String text, String kind) {
        return found(text, kind).stream().map(DetectedEntity::confidence).toList();
    }

    private List<DetectedEntity> found(String text, String kind) {
        return adapter.detect(List.of(new PageInput(1, text))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).toList();
    }

    static String page(String name) throws IOException {
        try (InputStream in = Task0147FalseAlarmsRulesTest.class.getResourceAsStream("/v4-ocr/" + name)) {
            assertFalse(in == null, name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }
}
