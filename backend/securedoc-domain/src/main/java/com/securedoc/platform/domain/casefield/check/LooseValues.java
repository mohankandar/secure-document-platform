package com.securedoc.platform.domain.casefield.check;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Task 0147 (owner, defects D14 and D15), moved here by task 0156 so the case-field check and detection read a case's own
 * values the same way: where a value stands in a page's text, matched loosely, as OCR reads it. Letters and digits only
 * (spaces, line breaks, dashes, dots and slashes between pieces are ignored, so "61 0098955906" and "148936221 30" are
 * one value each); OCR look-alikes (O for 0, l for 1 ...) count as the same character. A value starts at the start of a
 * piece and ends at the end of one: never inside a longer number. Values are compared in memory only.
 */
public final class LooseValues {

    /** OCR look-alikes, as the case-field check reads them. */
    private static final Map<Character, Character> CONFUSABLE = Map.ofEntries(
            Map.entry('O', '0'), Map.entry('D', '0'), Map.entry('Q', '0'),
            Map.entry('I', '1'), Map.entry('L', '1'), Map.entry('|', '1'),
            Map.entry('S', '5'), Map.entry('B', '8'), Map.entry('Z', '2'), Map.entry('G', '6'));
    /** Task 0147: one character off is allowed from this length on; a shorter value is matched exactly only. */
    public static final int LOOSE_FROM = 6;
    private static final String JOINERS = " \t\r\n-./";
    /**
     * Task 0257 (owner 6 Dec 11:33, the case-field check's "value first"): every separator printed or read between a
     * value's pieces, for the case-field check only. Besides {@link #JOINERS}: colon, semicolon, comma, underscore, the
     * dashes and the middle dot ("7357 4528: 2161" as OCR read the owner's v6e-02 page). Detection's case-value cover keeps
     * {@link #JOINERS}.
     */
    private static final String ALL_SEPARATORS = JOINERS + ":;,_‐‑‒–—·";
    private static final char BREAK = '\u0000';

    private LooseValues() {
    }

    /**
     * One place: the span [start, end) of the text, the value it stands for (as given), and how many characters differ
     * after look-alikes are folded (0 = the value itself).
     */
    public record Place(int start, int end, String value, int different) {
        @Override
        public String toString() {
            return "Place[" + start + "-" + end + ", " + different + " different]";
        }
    }

    /** Letters and digits only, upper case: "0042-6612" and "00426612" are the same value. */
    public static String normalized(String value) {
        return value == null ? "" : value.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    /**
     * Task 0147's rule: the spans where one of the values stands, exactly or one character off (values of
     * {@value #LOOSE_FROM} characters or more). Values as {@link #normalized}.
     */
    public static List<int[]> in(String text, Set<String> values) {
        List<int[]> spans = new ArrayList<>();
        for (Place p : places(text, values, 1)) {
            if (p.different() == 0 || p.value().length() >= LOOSE_FROM) spans.add(new int[]{p.start(), p.end()});
        }
        return spans;
    }

    /** The places where one of the values stands with at most {@code maxDifferent} characters off. */
    public static List<Place> places(String text, Set<String> values, int maxDifferent) {
        return places(text, values, maxDifferent, JOINERS);
    }

    /**
     * Task 0257: as {@link #places(String, Set, int)}, with every separator joining a value's pieces (the case-field
     * check's "value first": "7357 4528 2161", "7357-4528-2161", "7357 4528: 2161" and "735745282161" are one value).
     */
    public static List<Place> placesAcrossAnySeparator(String text, Set<String> values, int maxDifferent) {
        return places(text, values, maxDifferent, ALL_SEPARATORS);
    }

    private static List<Place> places(String text, Set<String> values, int maxDifferent, String joiners) {
        List<Place> places = new ArrayList<>();
        if (text == null || text.isEmpty() || values == null || values.isEmpty()) return places;
        Chars chars = Chars.of(text, joiners);
        String page = chars.text();
        for (String value : values) {
            String target = value.toUpperCase(Locale.ROOT);
            int n = target.length();
            if (n < 4 || n > page.length()) continue;
            for (int s = 0; s + n <= page.length(); s++) {
                if (!chars.gapBefore(s)) continue;
                if (s + n < page.length() && !chars.gapBefore(s + n) && page.charAt(s + n) != BREAK) continue;
                int different = different(page.substring(s, s + n), target, maxDifferent);
                if (different >= 0) places.add(new Place(chars.at(s), chars.at(s + n - 1) + 1, value, different));
            }
        }
        return places;
    }

    /** Task 0147: the read value is the value, or one character off from {@value #LOOSE_FROM} characters on. */
    public static boolean alike(String read, String value) {
        int different = different(read, value, 1);
        return different == 0 || (different == 1 && value.length() >= LOOSE_FROM);
    }

    /**
     * How many characters of two values of the same length differ after look-alikes are folded; -1 when more than
     * {@code max}, when the lengths differ, or when the read text holds a break.
     */
    static int different(String read, String value, int max) {
        if (read.length() != value.length() || read.indexOf(BREAK) >= 0) return -1;
        int different = 0;
        for (int i = 0; i < value.length(); i++) {
            char a = read.charAt(i), b = value.charAt(i);
            if (a == b || fold(a) == fold(b)) continue;
            if (++different > max) return -1;
        }
        return different;
    }

    /**
     * How far two values are apart (characters added, removed or changed), after look-alikes are folded. For a value read
     * in an identifier's own place, whose length may differ from the entered one.
     */
    public static int distance(String read, String value) {
        String a = folded(read.toUpperCase(Locale.ROOT));
        String b = folded(value.toUpperCase(Locale.ROOT));
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int change = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + change);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    public static String folded(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) out.append(fold(c));
        return out.toString();
    }

    private static char fold(char c) {
        return CONFUSABLE.getOrDefault(c, c);
    }

    /** The text's letters and digits, upper case, each with its place, and whether a gap comes before it. */
    private record Chars(String text, List<Integer> places, List<Boolean> gaps) {
        static Chars of(String text, String joiners) {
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
                    if (joiners.indexOf(c) < 0) {
                        chars.append(BREAK);
                        at.add(i);
                        gapBefore.add(true);
                    }
                }
            }
            return new Chars(chars.toString(), at, gapBefore);
        }

        int at(int i) {
            return places.get(i);
        }

        boolean gapBefore(int i) {
            return gaps.get(i);
        }
    }
}
