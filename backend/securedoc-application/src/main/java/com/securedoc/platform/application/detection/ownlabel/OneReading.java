package com.securedoc.platform.application.detection.ownlabel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * Task 0209 (design chat 4 Dec 14:57; A's 0207 F3): one reading per place. A page read by OCR may also carry text of
 * its own at the same places (task 0099's {@code HiddenNativeText} adds a line of it after the OCR text when OCR missed
 * a word of that line), so a row can hold its words twice, and a label of several words is no longer read as one. A
 * word that lies on a word read earlier and has the same characters (the whole word, or the characters of the earlier
 * word at its place: a layer of one word per character) is the same reading again and is left out. A word whose
 * characters differ is never left out. Words come in the page's text order: OCR first, added text after.
 */
public final class OneReading {

    /** A word lies on another when they share this much of the lower height and of its own width. */
    private static final double ON = 0.5;

    private OneReading() {
    }

    /** The words without those that read again, with the same characters, what an earlier word at their place read. */
    public static <T> List<T> fold(List<T> words, Function<T, String> text, ToDoubleFunction<T> left,
                                   ToDoubleFunction<T> top, ToDoubleFunction<T> width, ToDoubleFunction<T> height) {
        List<T> kept = new ArrayList<>(words.size());
        for (T w : words) {
            boolean again = false;
            for (T o : kept) {
                double across = Math.min(left.applyAsDouble(w) + width.applyAsDouble(w),
                        left.applyAsDouble(o) + width.applyAsDouble(o))
                        - Math.max(left.applyAsDouble(w), left.applyAsDouble(o));
                double down = Math.min(top.applyAsDouble(w) + height.applyAsDouble(w),
                        top.applyAsDouble(o) + height.applyAsDouble(o))
                        - Math.max(top.applyAsDouble(w), top.applyAsDouble(o));
                if (across < ON * width.applyAsDouble(w)
                        || down < ON * Math.min(height.applyAsDouble(w), height.applyAsDouble(o))) {
                    continue;
                }
                if (sameCharacters(text.apply(w), left.applyAsDouble(w), text.apply(o), left.applyAsDouble(o),
                        width.applyAsDouble(o))) {
                    again = true;
                    break;
                }
            }
            if (!again) kept.add(w);
        }
        return kept.size() == words.size() ? words : kept;
    }

    /**
     * The word reads what the earlier word reads: the same letters and digits, or (a shorter word) the earlier word's
     * letters and digits at its place, one place either side. A word of punctuation only is never the same.
     */
    static boolean sameCharacters(String word, double wordLeft, String earlier, double earlierLeft,
                                  double earlierWidth) {
        String a = plain(word);
        String b = plain(earlier);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        if (a.length() >= b.length() || earlier.isEmpty() || earlierWidth <= 0) return false;
        double place = earlierWidth / earlier.length();
        int at = (int) Math.round((wordLeft - earlierLeft) / place);
        int from = Math.max(0, at - 1);
        int to = Math.min(earlier.length(), at + word.length() + 1);
        return from < to && plain(earlier.substring(from, to)).contains(a);
    }

    private static String plain(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
