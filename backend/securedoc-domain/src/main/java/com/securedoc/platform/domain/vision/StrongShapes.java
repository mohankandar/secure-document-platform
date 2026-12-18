package com.securedoc.platform.domain.vision;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The checks an item of a kind not asked must pass to be weighed as an asked kind: each kind's own check, never a
 * generic shape. A value that passes none stays the customer's choice to leave visible (no over-redaction). The rules
 * readers' checks (OwnLabelRule.shapeOf) are the reference; a test in the application module keeps the two in step.
 * Values are only compared, never kept or logged.
 */
final class StrongShapes {

    private StrongShapes() {
    }

    private static final Pattern NUMBER = Pattern.compile("[0-9][0-9 .\\-]*[0-9]|[0-9]");

    /** Letters and digits as the model gave them, with marks at the edges taken off. */
    private static String clean(String text) {
        return text.strip().replaceAll("^[|_:;,'\"\\s]+|[|_:;,'\"\\s.]+$", "");
    }

    private static String digits(String t) {
        return t.replaceAll("[^0-9]", "");
    }

    private static boolean number(String t) {
        return NUMBER.matcher(t).matches();
    }

    /**
     * Nine digits by the SSA's rules: area not 000 or 666, group not 00, serial not 0000, and not one of the two
     * numbers no person holds. A 9xx area is an ITIN's: group not 00 and serial not 0000.
     */
    static boolean ssnOrItin(String text) {
        String t = clean(text);
        String d = digits(t);
        if (!number(t) || d.length() != 9) return false;
        if (d.startsWith("00", 3) || d.endsWith("0000")) return false;
        if (d.charAt(0) == '9') return true;
        String area = d.substring(0, 3);
        return !area.equals("000") && !area.equals("666") && !d.equals("123456789") && !d.equals("078051120");
    }

    /** 13 to 19 digits passing the Luhn check. */
    static boolean card(String text) {
        String t = clean(text);
        String d = digits(t);
        if (!number(t) || d.length() < 13 || d.length() > 19) return false;
        int sum = 0;
        boolean second = false;
        for (int i = d.length() - 1; i >= 0; i--) {
            int n = d.charAt(i) - '0';
            if (second) {
                n *= 2;
                if (n > 9) n -= 9;
            }
            sum += n;
            second = !second;
        }
        return sum % 10 == 0;
    }

    /** Nine digits with a valid ABA check digit, not all one digit. */
    static boolean routing(String text) {
        String t = clean(text);
        String d = digits(t);
        if (!number(t) || d.length() != 9 || d.chars().distinct().count() == 1) return false;
        int[] n = d.chars().map(c -> c - '0').toArray();
        return (3 * (n[0] + n[3] + n[6]) + 7 * (n[1] + n[4] + n[7]) + (n[2] + n[5] + n[8])) % 10 == 0;
    }

    /** Three digits from 300 to 850. */
    static boolean score(String text) {
        String t = clean(text);
        if (!t.matches("\\d{3}")) return false;
        int n = Integer.parseInt(t);
        return n >= 300 && n <= 850;
    }

    /** Three or four digits. */
    static boolean cvv(String text) {
        return clean(text).matches("\\d{3,4}");
    }

    /** 5 to 17 digits (four alone are a last four, not an account). */
    static boolean account(String text) {
        String t = clean(text);
        int n = digits(t).length();
        return t.matches("[0-9 -]+") && n >= 5 && n <= 17;
    }

    private static final Pattern NUMERIC_DATE = Pattern.compile("(\\d{1,4})[/.\\- ](\\d{1,2})[/.\\- ](\\d{1,4})");
    private static final Pattern NAMED_DATE = Pattern.compile(
            "(?i)(?:([a-z]{3,9})\\.? ?(\\d{1,2}),? ?(\\d{2,4})|(\\d{1,2}) ?([a-z]{3,9})\\.?,? ?(\\d{2,4}))");
    private static final Map<String, Integer> MONTHS = Map.ofEntries(Map.entry("jan", 1), Map.entry("feb", 2),
            Map.entry("mar", 3), Map.entry("apr", 4), Map.entry("may", 5), Map.entry("jun", 6), Map.entry("jul", 7),
            Map.entry("aug", 8), Map.entry("sep", 9), Map.entry("oct", 10), Map.entry("nov", 11), Map.entry("dec", 12));

    /**
     * A real calendar date: month and day exist in that year (month first or day first), or year first. "13/45/2020"
     * and "02/30/1980" are none. A two-digit year counts if the date exists in the 1900s or the 2000s.
     */
    static boolean realDate(String text) {
        String t = clean(text);
        Matcher n = NUMERIC_DATE.matcher(t);
        if (n.matches()) {
            String a = n.group(1), b = n.group(2), c = n.group(3);
            if (a.length() == 4) return exists(Integer.parseInt(a), Integer.parseInt(b), Integer.parseInt(c));
            if (a.length() > 2 || (c.length() != 2 && c.length() != 4)) return false;
            int x = Integer.parseInt(a), y = Integer.parseInt(b);
            return existsIn(c, x, y) || existsIn(c, y, x);
        }
        Matcher w = NAMED_DATE.matcher(t);
        if (!w.matches()) return false;
        boolean monthFirst = w.group(1) != null;
        Integer month = month(monthFirst ? w.group(1) : w.group(5));
        if (month == null) return false;
        int day = Integer.parseInt(monthFirst ? w.group(2) : w.group(4));
        return existsIn(monthFirst ? w.group(3) : w.group(6), month, day);
    }

    /** A four-digit year as written; a two-digit one in the 1900s or the 2000s. */
    private static boolean existsIn(String year, int month, int day) {
        int y = Integer.parseInt(year);
        if (year.length() == 2) return exists(1900 + y, month, day) || exists(2000 + y, month, day);
        return year.length() == 4 && exists(y, month, day);
    }

    private static Integer month(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        if (w.length() < 3) return null;
        Integer m = MONTHS.get(w.substring(0, 3));
        // The month's name, whole or cut short: "Mar", "March", "Sept"; never another word that starts alike.
        if (m == null) return null;
        String full = java.time.Month.of(m).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
                .toLowerCase(Locale.ROOT);
        return full.startsWith(w) || (m == 9 && w.equals("sept")) ? m : null;
    }

    private static boolean exists(int year, int month, int day) {
        if (year < 1000 || year > 9999) return false;
        try {
            LocalDate.of(year, month, day);
            return true;
        } catch (DateTimeException notADate) {
            return false;
        }
    }
}
