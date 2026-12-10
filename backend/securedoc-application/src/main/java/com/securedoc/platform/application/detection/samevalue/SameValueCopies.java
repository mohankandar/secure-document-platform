package com.securedoc.platform.application.detection.samevalue;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Task 0298 (design chat 9 Dec 03:20; B's ts1w starting score: 10 state-disclosure forms stopped because the value is
 * printed twice on the page and only one copy was covered): once a value is found, every other copy of the same
 * characters in the same pages is a finding of the same kind too.
 *
 * <p>A copy is whole words only, never part of a longer word: consecutive words of the page text joined by at most two
 * of space, '-', '.' or '/', on one line and not joined by one of '-', '.' or '/' to a further word, whose letters and digits are exactly the value's, at least
 * {@value #MINIMUM_CHARACTERS} of them. A copy that touches a value already found (any kind) is not added. The copy
 * takes its value's kind, confidence, reason and label words, so the own-label decision (task 0163) is the same for both:
 * covered when its value is covered, a person when its value goes to a person. Detector {@link #DETECTOR}.</p>
 *
 * <p>Pure: no value leaves this class; the result holds offsets only.</p>
 */
public final class SameValueCopies {

    /** The detector name of a copy (proof: equal to a value found on the page or another page of the batch). */
    public static final String DETECTOR = SensitiveDataDetectionPort.SAME_VALUE_DETECTOR;

    /** At least this many letters and digits: shorter values (a year, a PIN) match too much. */
    public static final int MINIMUM_CHARACTERS = 6;

    private static final String VERSION = "1";

    private SameValueCopies() {
    }

    /**
     * The entities with every other copy of their values added (the entities themselves first, unchanged).
     *
     * @param entities the values found, in order
     * @param pages page number to page text, the pages searched
     * @param kindOn whether a value's kind is switched on (a value of another kind gets no copies)
     */
    public static List<DetectedEntity> add(List<DetectedEntity> entities, Map<Integer, String> pages,
                                          Predicate<String> kindOn) {
        return add(entities, pages, kindOn, value -> true);
    }

    /**
     * As above; only a value {@code source} accepts gives copies (task 0313 with 0298: a value held as a business
     * number gives none). Every value still keeps its place, so no copy is made over it.
     */
    public static List<DetectedEntity> add(List<DetectedEntity> entities, Map<Integer, String> pages,
                                          Predicate<String> kindOn, Predicate<DetectedEntity> source) {
        List<DetectedEntity> out = new ArrayList<>(entities);
        for (DetectedEntity value : entities) {
            if (!kindOn.test(value.entityType()) || !source.test(value)) continue;
            String own = pages.get(value.pageNumber());
            if (own == null || value.startOffset() < 0 || value.endOffset() > own.length()
                    || value.endOffset() <= value.startOffset()) {
                continue;
            }
            String wanted = compact(own.substring(value.startOffset(), value.endOffset()));
            if (wanted.length() < MINIMUM_CHARACTERS) continue;
            for (Map.Entry<Integer, String> page : pages.entrySet()) {
                for (int[] place : places(page.getValue(), wanted)) {
                    int pageNumber = page.getKey();
                    if (touchesAny(out, pageNumber, place[0], place[1])) continue;
                    out.add(new DetectedEntity(value.entityType(), pageNumber, place[0], place[1], value.confidence(),
                            DETECTOR, VERSION, value.reasonCode(), value.labelWords()));
                }
            }
        }
        return out;
    }

    /** Letters and digits only, upper case. */
    static String compact(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) out.append(Character.toUpperCase(c));
        }
        return out.toString();
    }

    /** Where the wanted letters and digits stand as whole words in the text: [start, end) pairs. */
    static List<int[]> places(String text, String wanted) {
        List<int[]> words = words(text);
        List<int[]> found = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            StringBuilder joined = new StringBuilder();
            for (int j = i; j < words.size(); j++) {
                if (j > i && !shortSeparator(text, words.get(j - 1)[1], words.get(j)[0])) break;
                joined.append(compact(text.substring(words.get(j)[0], words.get(j)[1])));
                if (joined.length() > wanted.length() || !wanted.startsWith(joined.toString())) break;
                if (joined.length() == wanted.length()) {
                    int start = words.get(i)[0];
                    int end = words.get(j)[1];
                    if (!joinedOn(text, start - 2, start - 1) && !joinedOn(text, end + 1, end)) {
                        found.add(new int[] {start, end});
                    }
                    break;
                }
            }
        }
        return found;
    }

    /** Runs of letters and digits: [start, end) pairs. */
    private static List<int[]> words(String text) {
        List<int[]> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            if (!Character.isLetterOrDigit(text.charAt(i))) {
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && Character.isLetterOrDigit(text.charAt(i))) i++;
            out.add(new int[] {start, i});
        }
        return out;
    }

    /** One to two characters, each a space, '-', '.' or '/'; never a line break. */
    private static boolean shortSeparator(String text, int from, int to) {
        int length = to - from;
        if (length < 1 || length > 2) return false;
        for (int k = from; k < to; k++) {
            char c = text.charAt(k);
            if (c != ' ' && c != '-' && c != '.' && c != '/') return false;
        }
        return true;
    }

    /** Whether a '-', '.' or '/' at {@code mark} joins a letter or digit at {@code neighbour} (a longer value). */
    private static boolean joinedOn(String text, int neighbour, int mark) {
        if (neighbour < 0 || neighbour >= text.length() || mark < 0 || mark >= text.length()) return false;
        char c = text.charAt(mark);
        return (c == '-' || c == '.' || c == '/') && Character.isLetterOrDigit(text.charAt(neighbour));
    }

    private static boolean touchesAny(List<DetectedEntity> entities, int page, int start, int end) {
        for (DetectedEntity e : entities) {
            if (e.pageNumber() == page && e.startOffset() < end && start < e.endOffset()) return true;
        }
        return false;
    }
}
