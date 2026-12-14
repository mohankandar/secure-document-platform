package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.LanguagePack;

/**
 * W10 cause 3 (round 20261214-150239, ts1w-13 and ts1w-25): the text AI proposed a date as a date of birth with no
 * label (its context empty), and the date is printed on the page's card row ("Deposit paid by card … on 02/11/2024") as
 * well as beside the signature. It went to a person ({@code LABEL_NOT_RECOGNISED}) and, as proposed, was covered. A
 * date the AI alone calls a date of birth is no date of birth when no copy of it on the page has a birth label on its
 * row or the row above, and a copy stands on a row that holds a card word (language pack {@code card-context}) and a card number, whole or masked. Behind
 * {@code securedoc.detection.card-row-date.enabled}, default off.
 */
final class CardRowDates {

    private CardRowDates() {
    }

    /**
     * C's look 11:34: a card word alone ("Cardholder: ... 02/11/1980") does not make a card row; the row also holds a
     * card number, whole or in part. C's look 11:48 (follow-up): not any four digits, which a year, a ZIP or a phone also
     * has ("Cardholder: ... Seattle WA 98101 02/11/1980"), but a whole card's run of 13 to 19 digits (spaces and dashes
     * between), four mask characters, or four digits right after a mask or "ending (in)". Replay (every recorded round
     * and the Lambda chain): the 18 card-row dates freed before are freed still; no birth date is freed by either.
     */
    private static final java.util.regex.Pattern CARD_NUMBER = java.util.regex.Pattern.compile(
            "(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)|[xX*#\u2022]{4}|(?:[xX*#\u2022]|\\bending(?:\\s+in)?:?\\s*)\\d{4}(?!\\d)",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    /** True when {@code value}, as printed in {@code pageText}, is a card row's date and nowhere a birth date. */
    static boolean cardRowDate(String pageText, String value) {
        if (pageText == null || value == null || value.isBlank()) return false;
        String[] rows = pageText.split("\n", -1);
        boolean onCardRow = false;
        boolean seen = false;
        for (int i = 0; i < rows.length; i++) {
            if (!rows[i].contains(value)) continue;
            seen = true;
            if (LanguagePack.namesBirth(rows[i]) || (i > 0 && LanguagePack.namesBirth(rows[i - 1]))) return false;
            String rest = rows[i].replace(value, " ");
            if (LanguagePack.cardContextPhrase(rest).isPresent() && CARD_NUMBER.matcher(rest).find()) onCardRow = true;
        }
        return seen && onCardRow;
    }
}
