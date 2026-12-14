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
     * card number, whole or in part: four digits or more in a run (spaces and dashes between), or four mask characters.
     */
    private static final java.util.regex.Pattern CARD_NUMBER =
            java.util.regex.Pattern.compile("(?:\\d[ -]?){4,}|[xX*#\u2022]{4}");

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
