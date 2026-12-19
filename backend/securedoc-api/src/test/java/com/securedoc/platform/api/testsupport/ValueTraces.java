package com.securedoc.platform.api.testsupport;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether saved or sent text still holds a trace of a made-up value: the value as written, its digits run together, or
 * its last four digits (or more of its tail) standing as a whole number. Four digits also occur by chance in a random
 * id, a time's nanoseconds, a file's hash or a longer number ("637957531Z" holds "7531"); for the tail only, those
 * shapes are left out and the digits must stand as a whole number. The one search the "no value kept" tests share.
 */
public final class ValueTraces {

    private static final Pattern ID_TIME_OR_HASH = Pattern.compile(
            "\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b"
                    + "|\\b\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?Z"
                    + "|\\b[0-9a-f]{32,}\\b");
    private static final Pattern WHOLE_NUMBER = Pattern.compile("(?<!\\d)\\d{4,}(?!\\d)");

    private ValueTraces() {
    }

    /** The trace of {@code value} found in {@code text}, or null where there is none. */
    public static String traceOf(String value, String text) {
        if (text.contains(value)) return value;
        String digits = value.replaceAll("[^0-9]", "");
        if (digits.length() < 4) return null;
        if (text.contains(digits)) return digits;
        Matcher number = WHOLE_NUMBER.matcher(ID_TIME_OR_HASH.matcher(text).replaceAll("#"));
        while (number.find()) {
            if (digits.endsWith(number.group())) return number.group();
        }
        return null;
    }
}
