package com.securedoc.platform.application.detection.samevalue;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Task 0380 (design chat 13 Dec 21:36; ts1w-13, task 0389): a card number printed twice on a page, upright under its label
 * and again sideways in the margin. The reading read the margin copy with its first digit wrong and a colon in it, so
 * no exact copy was found (task 0298); the output check reads it right and stops the case
 * (LV-RED-005) in every round. On the same page, a run of digits with the same count as a <b>proven</b> card and exactly
 * one digit different is that card read wrongly: a finding of the card's kind with its label words, covered as it is.
 *
 * <p>Proven: a CREDIT_CARD_NUMBER with no reason for a person and its own label words, or one from a machine-readable
 * zone. A copy is whole runs of digits (one to {@value #MAXIMUM_WORDS} of them) joined by one or two of space, '-', ':'
 * or a line break (a turned line is read as stacked words, 0348), no letter or digit joined to either end, and it touches
 * no value already found. Detector {@link #DETECTOR}. Pure: no value leaves this class; the result holds offsets only.</p>
 */
public final class NearCardCopies {

    /** The detector name of a near copy (proof: one digit from a proven card on the same page). */
    public static final String DETECTOR = SensitiveDataDetectionPort.NEAR_CARD_COPY_DETECTOR;

    /** A card number has at least this many digits; shorter runs are never cards. */
    public static final int MINIMUM_DIGITS = 13;

    /** At most this many words make one copy (a card is printed in up to four groups, a turned one may split once more). */
    public static final int MAXIMUM_WORDS = 5;

    static final String KIND = "CREDIT_CARD_NUMBER";

    private static final String VERSION = "1";

    private NearCardCopies() {
    }

    /**
     * The entities with every near copy of a proven card added (the entities themselves first, unchanged).
     *
     * @param entities the values found, in order
     * @param pages page number to page text
     */
    public static List<DetectedEntity> add(List<DetectedEntity> entities, Map<Integer, String> pages) {
        List<DetectedEntity> out = new ArrayList<>(entities);
        for (DetectedEntity card : entities) {
            if (!proven(card)) continue;
            String text = pages.get(card.pageNumber());
            if (text == null || card.startOffset() < 0 || card.endOffset() > text.length()
                    || card.endOffset() <= card.startOffset()) {
                continue;
            }
            String digits = digits(text.substring(card.startOffset(), card.endOffset()));
            if (digits.length() < MINIMUM_DIGITS) continue;
            for (int[] place : places(text, digits)) {
                if (touchesAny(out, card.pageNumber(), place[0], place[1])) continue;
                out.add(new DetectedEntity(KIND, card.pageNumber(), place[0], place[1], card.confidence(), DETECTOR,
                        VERSION, null, card.labelWords()));
            }
        }
        return out;
    }

    /** A card covered on its own proof: its own label words and no reason for a person, or a confirmed zone. */
    static boolean proven(DetectedEntity e) {
        if (!KIND.equals(e.entityType())) return false;
        if (SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(e.detectorName())) return true;
        return e.reasonCode() == null && e.labelWords() != null && !e.labelWords().isBlank()
                && !DETECTOR.equals(e.detectorName());
    }

    /** Where a run of digits stands with as many digits as {@code card} and exactly one different: [start, end) pairs. */
    static List<int[]> places(String text, String card) {
        List<int[]> words = words(text);
        List<int[]> found = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            if (!allDigits(text, words.get(i)) || joinedAt(text, words.get(i)[0] - 1, -1)) continue;
            StringBuilder joined = new StringBuilder();
            for (int j = i; j < words.size() && j < i + MAXIMUM_WORDS; j++) {
                if (j > i && !shortSeparator(text, words.get(j - 1)[1], words.get(j)[0])) break;
                if (!allDigits(text, words.get(j))) break;
                joined.append(text, words.get(j)[0], words.get(j)[1]);
                if (joined.length() >= card.length()) {
                    if (joined.length() == card.length() && differences(joined, card) == 1
                            && !joinedAt(text, words.get(j)[1], 1)) {
                        found.add(new int[] {words.get(i)[0], words.get(j)[1]});
                    }
                    break;
                }
            }
        }
        return found;
    }

    static String digits(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            if (Character.isDigit(text.charAt(i))) out.append(text.charAt(i));
        }
        return out.toString();
    }

    private static int differences(CharSequence a, String b) {
        int n = 0;
        for (int i = 0; i < b.length(); i++) {
            if (a.charAt(i) != b.charAt(i)) n++;
        }
        return n;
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

    private static boolean allDigits(String text, int[] word) {
        for (int k = word[0]; k < word[1]; k++) {
            if (!Character.isDigit(text.charAt(k))) return false;
        }
        return true;
    }

    /** One or two characters, each a space, '-', ':' or a line break. */
    private static boolean shortSeparator(String text, int from, int to) {
        int length = to - from;
        if (length < 1 || length > 2) return false;
        for (int k = from; k < to; k++) {
            char c = text.charAt(k);
            if (c != ' ' && c != '-' && c != ':' && c != '\n') return false;
        }
        return true;
    }

    /**
     * Whether the run goes on past {@code edge} in direction {@code step}: a '-', '.' or '/' there joined to a letter or
     * digit (a longer number, a date, a reference). A space, a colon or a line break ends it.
     */
    private static boolean joinedAt(String text, int edge, int step) {
        int mark = edge;
        int neighbour = mark + step;
        if (mark < 0 || mark >= text.length() || neighbour < 0 || neighbour >= text.length()) return false;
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
