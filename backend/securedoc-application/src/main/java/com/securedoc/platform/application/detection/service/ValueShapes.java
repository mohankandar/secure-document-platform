package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0131: whether a piece of read text has the shape of a value of one kind. Used where a reader gives a place
 * without a value (the vision model) or reads a page again (the final check), so that a value of no such shape, or one
 * already masked, is no finding. Format only: never a decision about the label. Values live in memory for the call.
 *
 * <p>To be folded into the shared validator of task 0130 when it lands (QUEUE.md, 2026-11-29 22:45).</p>
 */
public final class ValueShapes {

    /** What the text shows for the kind. */
    public enum Shape {
        /** A value of the kind in a valid format. */
        VALID,
        /** Digits of about the kind's length, but not a valid value: OCR may have damaged it. */
        DAMAGED,
        /** Masked by the sender (only the last digits shown): nothing sensitive left. */
        MASKED,
        /** Read, and no value of the kind is there (letters only, or a value of another kind such as a date). */
        NONE
    }

    private static final Pattern DATE = Pattern.compile(
            "(?<!\\d)(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{4}|\\d{2})(?!\\d)");
    private static final Pattern ISO_DATE = Pattern.compile("(?<!\\d)(\\d{4})-(\\d{1,2})-(\\d{1,2})(?!\\d)");
    private static final Pattern YEAR = Pattern.compile("(?<!\\d)(19|20)\\d{2}(?!\\d)");
    private static final Pattern SSN = Pattern.compile("(?<!\\d)(\\d{3})[\\s\\-.]?(\\d{2})[\\s\\-.]?(\\d{4})(?!\\d)");
    private static final Pattern MASK = Pattern.compile("(?i)[x*•#]{3,}");
    /**
     * A Washington driver's licence (w10 leak, round 20261214-143134): the old 12-character form, five letters of the
     * last name (short names padded with '*'), two initials, 3 digits and 2 check characters ("SMITHJD123AB"), or the
     * 2018 form, "WDL" and 9 letters or digits. Only 3 digits, so the "4 digits or more" rule missed it.
     */
    public static final Pattern WASHINGTON_LICENCE = Pattern.compile("[A-Z][A-Z*]{4}[A-Z][A-Z*]\\d{3}[A-Z0-9]{2}|WDL[A-Z0-9]{9}");

    private ValueShapes() {
    }

    /** The shape of {@code text} for {@code type}; null when the kind has no shape here (names, pictures, others). */
    public static Shape of(EntityType type, String text, LocalDate today) {
        if (text == null) return Shape.NONE;
        String t = text.strip();
        String digits = t.replaceAll("\\D", "");
        return switch (type) {
            case SSN -> ssn(t, digits);
            case ITIN -> itin(t, digits);
            case DATE_OF_BIRTH -> dateOfBirth(t, digits, today);
            case CREDIT_CARD_NUMBER -> card(t, digits);
            case BANK_ROUTING_NUMBER -> routing(t, digits);
            case BANK_ACCOUNT_NUMBER -> account(t, digits);
            case CREDIT_SCORE -> score(digits);
            case DRIVERS_LICENSE_NUMBER -> washingtonLicence(t.trim()) ? Shape.VALID : identity(t, digits);
            case PASSPORT_NUMBER, NATIONAL_ID_NUMBER -> identity(t, digits);
            default -> null;
        };
    }

    /** True when the text holds a value of the kind in a valid format, or the kind has no shape check here. */
    public static boolean validOrUnchecked(EntityType type, String text, LocalDate today) {
        Shape shape = of(type, text, today);
        return shape == null || shape == Shape.VALID;
    }

    private static Shape ssn(String t, String digits) {
        if (masked(t, digits)) return Shape.MASKED;
        if (isDate(t)) return Shape.NONE;
        // Task 0188 (owner 3 Dec 15:25): a 9xx value is an ITIN, never an SSN, not even a damaged one.
        if (digits.length() == 9 && digits.charAt(0) == '9') return Shape.NONE;
        Matcher m = SSN.matcher(t);
        while (m.find()) {
            if (validSsn(m.group(1), m.group(2), m.group(3))) return Shape.VALID;
        }
        if (digits.length() == 9 && validSsn(digits.substring(0, 3), digits.substring(3, 5), digits.substring(5))) {
            return Shape.VALID;
        }
        return digits.length() >= 7 && digits.length() <= 10 ? Shape.DAMAGED : Shape.NONE;
    }

    private static final Pattern EIN = Pattern.compile("(\\d{2})[\\s\\-]?(\\d{7})");

    /**
     * Task 0317: an EIN's shape (NN-NNNNNNN, or the nine digits together) with an IRS prefix, for the kinds list's
     * {@code ein-prefix} proof. Not part of {@link #of}, which keeps "no shape check" for an EIN (the vision path and the
     * final check read it that way).
     */
    public static Shape ein(String text) {
        if (text == null) return Shape.NONE;
        String t = text.strip();
        String digits = t.replaceAll("\\D", "");
        if (masked(t, digits)) return Shape.MASKED;
        Matcher m = EIN.matcher(t);
        if (m.matches()) return validEinPrefix(Integer.parseInt(m.group(1))) ? Shape.VALID : Shape.DAMAGED;
        return digits.length() >= 8 && digits.length() <= 10 ? Shape.DAMAGED : Shape.NONE;
    }

    /** IRS campus and online prefixes; 00, 07-09, 17-19, 28-29, 49, 69-70, 78-79, 89, 96-97 are never issued. */
    public static boolean validEinPrefix(int prefix) {
        return (prefix >= 1 && prefix <= 6) || (prefix >= 10 && prefix <= 16) || (prefix >= 20 && prefix <= 27)
                || (prefix >= 30 && prefix <= 48) || (prefix >= 50 && prefix <= 68) || (prefix >= 71 && prefix <= 77)
                || (prefix >= 80 && prefix <= 88) || (prefix >= 90 && prefix <= 95) || prefix == 98 || prefix == 99;
    }

    /**
     * SSA rules: area not 000, 666 or 9xx; group not 00; serial not 0000. Task 0188 (owner 3 Dec 15:25, replaces 0138):
     * area 9xx is an ITIN's, never an SSN's.
     */
    static boolean validSsn(String area, String group, String serial) {
        int a = Integer.parseInt(area);
        return a != 0 && a != 666 && a < 900 && !"00".equals(group) && !"0000".equals(serial);
    }

    /** Task 0188: an ITIN is nine digits starting with 9, together or 3-2-4 ({@link OwnLabelRule#itinValue}). */
    private static Shape itin(String t, String digits) {
        if (OwnLabelRule.itinValue(t)) return Shape.VALID;
        return digits.length() == 9 && digits.charAt(0) == '9' ? Shape.DAMAGED : Shape.NONE;
    }

    private static Shape dateOfBirth(String t, String digits, LocalDate today) {
        LocalDate date = birthCentury(date(t), t, today);
        if (date != null) {
            return plausibleBirth(date, today) ? Shape.VALID : Shape.NONE;
        }
        if (digits.isEmpty()) return Shape.NONE;
        // "4243/1970": the day and month misread, the year still there.
        // Task 0147 (D13): OCR's letters for digits read as digits, so "2O31" is a year too.
        Matcher year = YEAR.matcher(t.replace('O', '0').replace('o', '0').replace('l', '1').replace('I', '1'));
        if (year.find()) {
            int y = Integer.parseInt(year.group());
            if (y <= today.getYear() && y >= today.getYear() - 120 && digits.length() >= 6 && digits.length() <= 9) {
                return Shape.DAMAGED;
            }
            // Task 0147 (D13): a year in the future is an expiry date's, never a birth date's, damaged or not.
            if (y > today.getYear()) return Shape.NONE;
        }
        return digits.length() >= 6 && digits.length() <= 8 ? Shape.DAMAGED : Shape.NONE;
    }

    /** W10 (ts1w-05's handwritten DOB): {@code securedoc.detection.two-digit-birth-year.enabled}, default off. */
    private static volatile boolean twoDigitBirthYear;

    /** A date written with a 2-digit year at its end ("03/14/29", "3-14-29."). */
    private static final Pattern TWO_DIGIT_YEAR = Pattern.compile("(?<!\\d)\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2}\\.?");

    public static void twoDigitBirthYear(boolean on) {
        twoDigitBirthYear = on;
    }

    /**
     * W10 (ts1w-05, round 20261214-162642): a date of birth written with a 2-digit year that the reading puts in the
     * future ("29" read as 2029) is of the century before (1929): nobody is born in the future. Only with the switch on,
     * only for a 2-digit year; the 120-year bound still applies after it. Any other date: unchanged.
     */
    public static LocalDate birthCentury(LocalDate date, String text, LocalDate today) {
        if (!twoDigitBirthYear || date == null || text == null || !date.isAfter(today)) return date;
        return TWO_DIGIT_YEAR.matcher(text.strip()).matches() ? date.minusYears(100) : date;
    }

    /** A date someone alive was born on: not in the future, at most 120 years ago. */
    public static boolean plausibleBirth(LocalDate date, LocalDate today) {
        return !date.isAfter(today) && !date.isBefore(today.minusYears(120));
    }

    /** The first calendar date in the text (month/day/year, day/month/year when the month can't be one, or ISO). */
    public static LocalDate date(String t) {
        Matcher iso = ISO_DATE.matcher(t);
        if (iso.find()) {
            LocalDate d = safeDate(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)),
                    Integer.parseInt(iso.group(3)));
            if (d != null) return d;
        }
        Matcher m = DATE.matcher(t);
        while (m.find()) {
            int first = Integer.parseInt(m.group(1));
            int second = Integer.parseInt(m.group(2));
            int year = Integer.parseInt(m.group(3));
            if (m.group(3).length() == 2) year += year > 30 ? 1900 : 2000;
            LocalDate d = safeDate(year, first, second);
            if (d == null) d = safeDate(year, second, first);
            if (d != null) return d;
        }
        return null;
    }

    private static boolean isDate(String t) {
        return date(t) != null;
    }

    private static LocalDate safeDate(int year, int month, int day) {
        try {
            return LocalDate.of(year, month, day);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static Shape card(String t, String digits) {
        if (masked(t, digits)) return Shape.MASKED;
        if (digits.length() >= 13 && digits.length() <= 19) return luhn(digits) ? Shape.VALID : Shape.DAMAGED;
        if (isDate(t)) return Shape.NONE;
        return digits.length() >= 10 ? Shape.DAMAGED : Shape.NONE;
    }

    private static Shape routing(String t, String digits) {
        if (isDate(t) || isZip(t, digits)) return Shape.NONE;
        if (digits.length() == 9) return aba(digits) ? Shape.VALID : Shape.DAMAGED;
        return digits.length() >= 8 && digits.length() <= 10 ? Shape.DAMAGED : Shape.NONE;
    }

    private static Shape account(String t, String digits) {
        if (masked(t, digits)) return Shape.MASKED;
        if (isDate(t) || isZip(t, digits)) return Shape.NONE;
        return digits.length() >= 4 && digits.length() <= 17 ? Shape.VALID : Shape.NONE;
    }

    /** Task 0131 (benchmark round 3): a state code and its ZIP code ("NC 28296", "VA 23243-1234") and nothing more. */
    private static final Pattern STATE_ZIP = Pattern.compile("(?<![A-Za-z])[A-Z]{2}[.,]?\\s*\\d{5}(?:-\\d{4})?(?!\\d)");

    private static boolean isZip(String t, String digits) {
        Matcher zip = STATE_ZIP.matcher(t);
        return zip.find() && zip.group().replaceAll("\\D", "").equals(digits);
    }

    private static Shape score(String digits) {
        if (digits.length() != 3) return digits.isEmpty() ? Shape.NONE : Shape.DAMAGED;
        int n = Integer.parseInt(digits);
        return n >= 300 && n <= 850 ? Shape.VALID : Shape.DAMAGED;
    }

    /** True when the value, without spaces and dashes, has a Washington licence's shape. */
    public static boolean washingtonLicence(String value) {
        return value != null && WASHINGTON_LICENCE.matcher(value.replaceAll("[\\s\\-]", "")).matches();
    }

    private static Shape identity(String t, String digits) {
        if (isDate(t)) return Shape.NONE;
        String compact = t.replaceAll("[^A-Za-z0-9]", "");
        if (digits.length() >= 4 && compact.length() >= 5 && compact.length() <= 20) return Shape.VALID;
        return digits.isEmpty() ? Shape.NONE : Shape.DAMAGED;
    }

    /** Only the last digits shown, the rest X, * or dots (card rules allow the last four). */
    private static boolean masked(String t, String digits) {
        return MASK.matcher(t).find() && digits.length() <= 4;
    }

    static boolean luhn(String digits) {
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (twice) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    /** The ABA checksum of a 9-digit routing number. */
    static boolean aba(String d) {
        int sum = 3 * (n(d, 0) + n(d, 3) + n(d, 6)) + 7 * (n(d, 1) + n(d, 4) + n(d, 7)) + (n(d, 2) + n(d, 5) + n(d, 8));
        return sum % 10 == 0 && !d.equals("000000000");
    }

    private static int n(String d, int i) {
        return d.charAt(i) - '0';
    }
}
