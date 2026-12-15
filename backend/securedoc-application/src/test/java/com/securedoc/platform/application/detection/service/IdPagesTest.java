package com.securedoc.platform.application.detection.service;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Owner 14 Dec 08:51 (design chat 09:10): the signs that make a page an identity document's (A's PoC,
 * {@code queue/docs/id-page-poc/result.md}). Made-up values.
 */
class IdPagesTest {

    private static Set<IdPages.Sign> signs(String... lines) {
        return IdPages.signs(String.join("\n", lines));
    }

    @Test
    void aLicenceTitleOrAPassportTitleIsATitle() {
        assertEquals(EnumSet.of(IdPages.Sign.TITLE), signs("CALIFORNIA", "DRIVER LICENSE", "Jane Sample"));
        assertEquals(EnumSet.of(IdPages.Sign.TITLE), signs("USA DRIVER'S LICENSE - CLASS C"));
        assertEquals(EnumSet.of(IdPages.Sign.TITLE), signs("UNITED STATES PASSPORT"));
        assertEquals(EnumSet.of(IdPages.Sign.TITLE), signs("Estados Unidos Mexicanos", "CREDENCIAL PARA VOTAR"));
        assertEquals(EnumSet.of(IdPages.Sign.TITLE), signs("BUNDESREPUBLIK DEUTSCHLAND PERSONALAUSWEIS"));
        assertEquals(EnumSet.of(IdPages.Sign.TITLE), signs("DRIBR LICENSE"), "a title OCR misread in one word");
    }

    @Test
    void aFieldLabelWithAValueIsNoTitle() {
        assertTrue(signs("Driver's License No. D1234567 State CA").isEmpty());
        assertTrue(signs("Driver License: D1234567").isEmpty());
        assertTrue(signs("Driver License # D1234567").isEmpty());
        assertTrue(signs("Driver License D1234567").isEmpty(), "a value right after it");
        assertTrue(signs("Passport number 123456789").isEmpty());
        assertTrue(signs("Date of Birth Driver's License").isEmpty(), "a table's header: another field's label first");
        assertTrue(signs("123456789 (Driver's license)").isEmpty(), "a number before it");
        assertTrue(signs("Bring a copy of the applicant's driver license to the closing").isEmpty(),
                "running text: more than 3 words before it");
    }

    @Test
    void aZoneRowIsASign() {
        assertTrue(signs("P<UTOSAMPLE<<JANE<<<<<<<<<<<<<<<<<<<<<<<<<<<<").contains(IdPages.Sign.ZONE_ROW));
        assertTrue(signs("IDUTOD231458907<<<<<<<<<<<<<<<").contains(IdPages.Sign.ZONE_ROW));
        assertTrue(signs("Reference ABCDEFGHIJKLMNOPQRSTUVWXYZ0123").isEmpty(), "no filler: no zone");
    }

    @Test
    void twoFieldCodesAreASignAndOneIsNot() {
        assertEquals(EnumSet.of(IdPages.Sign.FIELD_CODES), signs("4d DLN D1234567", "3 DOB 01/02/1980"));
        assertEquals(EnumSet.of(IdPages.Sign.FIELD_CODES), signs("4a ISS 01/02/2020 4b EXP 01/02/2030"));
        assertTrue(signs("Card Acct. No. 4111 1111 1111 1111 Exp. 12/27").isEmpty(), "a card form's one Exp.");
    }

    @Test
    void anOrdinaryPageShowsNoSign() {
        assertTrue(signs("Timeshare purchase agreement", "Purchaser Jane Sample", "Date 01/02/2024").isEmpty());
        assertTrue(IdPages.signs("").isEmpty());
        assertTrue(IdPages.signs(null).isEmpty());
    }
}
