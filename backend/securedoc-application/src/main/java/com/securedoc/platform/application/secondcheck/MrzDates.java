package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.domain.text.LookAlikes;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0379 (stopgap for the 0374 audit's MRZ gap): a machine-readable zone's second row whose date of birth still
 * reads as a date. Passports and visas (TD3, TD2): document number, check digit, nationality, then the date of birth
 * at places 14-19; ID cards (TD1): the date of birth first. Spaces OCR puts in a row are ignored. Nothing is kept.
 *
 * <p>A's look (13 Dec 23:11), both on the leak side, so both only ever find more:
 * <ul>
 *   <li>OCR may give a row in short pieces on separate lines (B's 0390 trace): runs of consecutive zone-like lines
 *       (only letters, digits and '<' once spaces are gone) are joined and read as well as each line alone;</li>
 *   <li>OCR's digit look-alikes in the date of birth and the expiry (the zone's, {@link LookAlikes#loose}) still make a
 *       date a person reads: they are read as those digits.</li>
 * </ul>
 */
final class MrzDates {

    /** A digit as OCR may read it: a digit, or a capital {@link LookAlikes#loose} reads as one. */
    private static final String D = "[0-9ODQILZSGB]";
    /** TD3 / TD2 row 2: number (9), check, nationality (3), birth (6), check, sex, expiry (6). */
    private static final Pattern PASSPORT_ROW =
            Pattern.compile("[A-Z0-9<]{9}[0-9<][A-Z<]{3}(" + D + "{6})[0-9<][MFX<]" + D + "{6}");
    /** TD1 row 2: birth (6), check, sex, expiry (6), check, nationality (3). */
    private static final Pattern CARD_ROW = Pattern.compile("(" + D + "{6})[0-9<][MFX<]" + D + "{6}[0-9<][A-Z<]{3}");
    private static final Pattern ZONE_LIKE = Pattern.compile("[A-Z0-9<]+");
    private static final int RUN_KEPT = 200;

    private MrzDates() {
    }

    static boolean readable(String text) {
        if (text == null || text.indexOf('<') < 0) return false;
        StringBuilder run = new StringBuilder();
        for (String line : text.split("\\R")) {
            String row = line.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
            if (holdsDate(row)) return true;
            if (!row.isEmpty() && ZONE_LIKE.matcher(row).matches()) {
                run.append(row);
                // Two TD3 rows are 88 characters: the last 200 always hold a row however it was cut.
                if (run.length() > RUN_KEPT) run.delete(0, run.length() - RUN_KEPT);
                if (holdsDate(run.toString())) return true;
            } else {
                run.setLength(0);
            }
        }
        return false;
    }

    private static boolean holdsDate(String row) {
        if (row.length() < 30 || row.indexOf('<') < 0) return false;
        return dateIn(PASSPORT_ROW.matcher(row)) || dateIn(CARD_ROW.matcher(row));
    }

    private static boolean dateIn(Matcher m) {
        while (m.find()) {
            if (date(m.group(1))) return true;
        }
        return false;
    }

    /** YYMMDD as a real calendar day (the century does not matter for that, apart from 29 February). */
    static boolean date(String yymmdd) {
        yymmdd = digits(yymmdd);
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

    /** OCR's look-alikes read as the digits they stand for. */
    private static String digits(String read) {
        StringBuilder out = new StringBuilder(read.length());
        for (char c : read.toCharArray()) out.append(LookAlikes.loose(c));
        return out.toString();
    }
}
