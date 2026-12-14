package com.securedoc.platform.application.secondcheck;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0379 (stopgap for the 0374 audit's MRZ gap): a machine-readable zone's second row whose date of birth still
 * reads as a date. Passports and visas (TD3, TD2): document number, check digit, nationality, then the date of birth
 * at places 14-19; ID cards (TD1): the date of birth first. Spaces OCR puts in a row are ignored. Nothing is kept.
 */
final class MrzDates {

    /** TD3 / TD2 row 2: number (9), check, nationality (3), birth (6), check, sex, expiry (6). */
    private static final Pattern PASSPORT_ROW =
            Pattern.compile("[A-Z0-9<]{9}[0-9<][A-Z<]{3}(\\d{6})[0-9<][MFX<]\\d{6}");
    /** TD1 row 2: birth (6), check, sex, expiry (6), check, nationality (3). */
    private static final Pattern CARD_ROW = Pattern.compile("(\\d{6})[0-9<][MFX<]\\d{6}[0-9<][A-Z<]{3}");

    private MrzDates() {
    }

    static boolean readable(String text) {
        if (text == null || text.indexOf('<') < 0) return false;
        for (String line : text.split("\\R")) {
            String row = line.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
            if (row.length() < 30 || row.indexOf('<') < 0) continue;
            if (dateIn(PASSPORT_ROW.matcher(row)) || dateIn(CARD_ROW.matcher(row))) return true;
        }
        return false;
    }

    private static boolean dateIn(Matcher m) {
        while (m.find()) {
            if (date(m.group(1))) return true;
        }
        return false;
    }

    /** YYMMDD as a real calendar day (the century does not matter for that, apart from 29 February). */
    static boolean date(String yymmdd) {
        int yy = Integer.parseInt(yymmdd.substring(0, 2));
        int mm = Integer.parseInt(yymmdd.substring(2, 4));
        int dd = Integer.parseInt(yymmdd.substring(4, 6));
        try {
            LocalDate.of(2000 + yy, mm, dd);
            return true;
        } catch (DateTimeException notADate) {
            try {
                LocalDate.of(1900 + yy, mm, dd);
                return true;
            } catch (DateTimeException stillNot) {
                return false;
            }
        }
    }
}
