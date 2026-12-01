package com.securedoc.platform.application.detection.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Task 0147 (owner, defects D14 and D15): where a case's own field values stand in a page's text, matched loosely, as OCR
 * reads them. Letters and digits only (spaces, line breaks, dashes, dots and slashes between pieces are ignored, so
 * "61 0098955906" and "148936221 30" are one value each), and one character off is allowed: an OCR look-alike
 * (O for 0, l for 1 ...) or one other character. A value shorter than 6 characters is matched exactly only. An ID-like
 * finding over such a place is the case's own number, never a finding (task 0130 matched exact spans only).
 */
public final class CaseValuePlaces {

    /** OCR look-alikes, as the case-field check reads them. */
    private static final Map<Character, Character> CONFUSABLE = Map.ofEntries(
            Map.entry('O', '0'), Map.entry('D', '0'), Map.entry('Q', '0'),
            Map.entry('I', '1'), Map.entry('L', '1'), Map.entry('|', '1'),
            Map.entry('S', '5'), Map.entry('B', '8'), Map.entry('Z', '2'), Map.entry('G', '6'));
    private static final int LOOSE_FROM = 6;
    private static final String JOINERS = " \t\r\n-./";

    private CaseValuePlaces() {
    }

    /** The spans [start, end) of the page text where one of the values stands (values as {@link CaseOwnValues#normalized}). */
    public static List<int[]> in(String text, Set<String> values) {
        List<int[]> places = new ArrayList<>();
        if (text == null || text.isEmpty() || values == null || values.isEmpty()) return places;
        // The page's letters and digits, each with its place in the text.
        StringBuilder chars = new StringBuilder(text.length());
        List<Integer> at = new ArrayList<>(text.length());
        List<Boolean> gapBefore = new ArrayList<>(text.length());
        boolean gap = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '|') {
                chars.append(Character.toUpperCase(c));
                at.add(i);
                gapBefore.add(gap);
                gap = false;
            } else {
                // Only spaces, line breaks and the usual separators keep a value together; anything else ends it.
                gap = true;
                if (JOINERS.indexOf(c) < 0) {
                    chars.append('\u0000');
                    at.add(i);
                    gapBefore.add(true);
                }
            }
        }
        String page = chars.toString();
        for (String value : values) {
            String target = value.toUpperCase(Locale.ROOT);
            int n = target.length();
            if (n < 4 || n > page.length()) continue;
            for (int s = 0; s + n <= page.length(); s++) {
                // A value starts at the start of a piece and ends at the end of one: never inside a longer number.
                if (!gapBefore.get(s)) continue;
                if (s + n < page.length() && !gapBefore.get(s + n) && page.charAt(s + n) != '\u0000') continue;
                if (alike(page.substring(s, s + n), target)) {
                    places.add(new int[]{at.get(s), at.get(s + n - 1) + 1});
                }
            }
        }
        return places;
    }

    /** Whether the span [start, end) overlaps one of the places. */
    public static boolean overlaps(List<int[]> places, int start, int end) {
        for (int[] p : places) if (p[0] < end && start < p[1]) return true;
        return false;
    }

    static boolean alike(String read, String value) {
        if (read.indexOf('\u0000') >= 0) return false;
        if (read.equals(value)) return true;
        if (value.length() < LOOSE_FROM) return false;
        int different = 0;
        for (int i = 0; i < value.length(); i++) {
            char a = read.charAt(i), b = value.charAt(i);
            if (a == b || fold(a) == fold(b)) continue;
            if (++different > 1) return false;
        }
        return true;
    }

    private static char fold(char c) {
        return CONFUSABLE.getOrDefault(c, c);
    }
}
