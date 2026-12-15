package com.securedoc.platform.application.detection.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 cause 3 (round 20261214-150239): the state disclosure prints the deposit date beside the signature and on the card
 * row; the text AI called it a date of birth with no label. Made-up values.
 */
class CardRowDatesTest {

    private static final String DISCLOSURE = "Purchaser Pat Q. Sample, SSN No. 123-45-6789, born March 9, 1985, acknowledges\n"
            + "receipt of this disclosure.\n"
            + "Pat Q. Sample 02/11/2024\n"
            + "Deposit paid by card 4111 1111 1111 1111 on 02/11/2024.\n";

    @Test
    @DisplayName("the deposit date: on the card row, under no birth label anywhere: a card row's date")
    void theDepositDate() {
        assertTrue(CardRowDates.cardRowDate(DISCLOSURE, "02/11/2024"));
    }

    @Test
    @DisplayName("the birth date of the same page: no card row, so never")
    void theBirthDate() {
        assertFalse(CardRowDates.cardRowDate(DISCLOSURE, "March 9, 1985"));
    }

    @Test
    @DisplayName("a birth label on a copy's row or the row above wins over a card row")
    void aBirthLabelWins() {
        assertFalse(CardRowDates.cardRowDate("Cardholder date of birth 02/11/1980\nCard 4111 1111 1111 1111 02/11/1980\n",
                "02/11/1980"));
        assertFalse(CardRowDates.cardRowDate("Date of birth\n02/11/1980\nPaid by card on 02/11/1980\n", "02/11/1980"));
        assertFalse(CardRowDates.cardRowDate("DOB 02/11/1980 card on file\n", "02/11/1980"));
    }

    @Test
    @DisplayName("no card row: unchanged (a date alone, beside a name, or not on the page)")
    void noCardRow() {
        assertFalse(CardRowDates.cardRowDate("Pat Q. Sample 02/11/2024\n02/11/2024\n", "02/11/2024"));
        assertFalse(CardRowDates.cardRowDate("Deposit paid by card on 02/11/2024.\n", "03/03/1970"));
        assertFalse(CardRowDates.cardRowDate("Discovery date 02/11/2024\n", "02/11/2024"), "whole words only");
    }

    @Test
    @DisplayName("C 11:34: a card word with no card number on the row ('Cardholder: ... <date>') is no card row")
    void aCardWordAloneIsNoCardRow() {
        assertFalse(CardRowDates.cardRowDate("Cardholder: Pat Q. Sample 02/11/1980\n", "02/11/1980"));
        assertFalse(CardRowDates.cardRowDate("Card expires 02/11/1980\n", "02/11/1980"));
        assertTrue(CardRowDates.cardRowDate("Paid by card ending xxxx 4471 on 02/11/1980\n", "02/11/1980"));
        assertTrue(CardRowDates.cardRowDate("Paid by card **** on 02/11/1980\n", "02/11/1980"));
    }

    @Test
    @DisplayName("C 11:48: a year, a ZIP, a ZIP+4 or a phone on a card-word row is no card number")
    void yearZipOrPhoneIsNoCardNumber() {
        assertFalse(CardRowDates.cardRowDate("Cardholder: Pat Q. Sample, Seattle WA 98101 02/11/1980\n", "02/11/1980"));
        assertFalse(CardRowDates.cardRowDate("Cardholder since 2019: 02/11/1980\n", "02/11/1980"));
        assertFalse(CardRowDates.cardRowDate("Cardholder Pat Q. Sample 98101-1234 02/11/1980\n", "02/11/1980"));
        assertFalse(CardRowDates.cardRowDate("Cardholder phone 206 555 0123, 02/11/1980\n", "02/11/1980"));
        assertTrue(CardRowDates.cardRowDate("Paid by card ending in 4471 on 02/11/1980\n", "02/11/1980"));
        assertTrue(CardRowDates.cardRowDate("Paid by card ****4471 on 02/11/1980\n", "02/11/1980"));
        assertTrue(CardRowDates.cardRowDate("Paid by card 3782-822463-10005 on 02/11/1980\n", "02/11/1980"));
    }
}
