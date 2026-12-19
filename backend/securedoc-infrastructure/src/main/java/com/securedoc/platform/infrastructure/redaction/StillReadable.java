package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A covered value still readable on its redacted page: another copy of it printed elsewhere (a card's machine-readable
 * line, a margin note), which the covers placed from the findings do not reach. Found in the reading of the redacted
 * page image as the check of the finished copy finds a value: a run of words, starting at a word, that compares equal
 * to it, or, for a value of {@link #INSIDE_A_WORD} characters or more, one word that contains it. Each copy found gets
 * a cover: over the run, or over the value's characters inside the word with one character to spare on each side.
 * Values are compared in memory only and never logged.
 */
final class StillReadable {

    /** As the check: shorter values inside a longer word cannot be told apart from other numbers. */
    static final int INSIDE_A_WORD = 8;

    private StillReadable() {
    }

    /** The compared forms of the values the targets cover (letters and digits, lower case), short ones left out. */
    static Set<String> coveredValues(Collection<RedactionTarget> targets) {
        Set<String> values = new LinkedHashSet<>();
        for (RedactionTarget target : targets) {
            if (target.covered() == null) continue;
            String c = RedactedValues.comparable(target.covered().toCompare());
            if (c.length() >= RedactedValues.MIN_CHARACTERS) values.add(c);
        }
        return values;
    }

    /** The covers for every copy of a covered value still readable on this page; empty when none is. */
    static List<RedactionTarget> covers(int pageNumber, OcrPort.OcrPageOutput reading, Set<String> values) {
        if (reading == null || values.isEmpty()) return List.of();
        String text = reading.text();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        List<String> raw = new ArrayList<>();
        List<String> compared = new ArrayList<>();
        for (OcrPort.OcrTextSpan span : reading.spans()) {
            if (span.endOffset() > text.length() || span.endOffset() <= span.startOffset()) continue;
            String word = text.substring(span.startOffset(), span.endOffset());
            String c = RedactedValues.comparable(word);
            if (c.isEmpty()) continue;
            spans.add(span);
            raw.add(word);
            compared.add(c);
        }
        List<RedactionTarget> covers = new ArrayList<>();
        for (String value : values) {
            for (int i = 0; i < compared.size(); i++) {
                StringBuilder run = new StringBuilder();
                for (int j = i; j < compared.size() && run.length() < value.length(); j++) {
                    run.append(compared.get(j));
                    if (run.length() == value.length() && run.toString().equals(value)) {
                        covers.add(over(pageNumber, spans.subList(i, j + 1)));
                    }
                }
                if (value.length() >= INSIDE_A_WORD && compared.get(i).length() > value.length()) {
                    int at = compared.get(i).indexOf(value);
                    while (at >= 0) {
                        covers.add(inside(pageNumber, spans.get(i), raw.get(i), at, value.length()));
                        at = compared.get(i).indexOf(value, at + 1);
                    }
                }
            }
        }
        return covers;
    }

    /** One cover over these words (their boxes' union). */
    private static RedactionTarget over(int pageNumber, List<OcrPort.OcrTextSpan> words) {
        double left = 1, top = 1, right = 0, bottom = 0;
        for (OcrPort.OcrTextSpan w : words) {
            left = Math.min(left, w.left());
            top = Math.min(top, w.top());
            right = Math.max(right, w.left() + w.width());
            bottom = Math.max(bottom, w.top() + w.height());
        }
        return target(pageNumber, left, top, right - left, bottom - top);
    }

    /**
     * A cover over the value inside a word: the word's characters are taken as evenly wide, and the cover reaches one
     * character past the value on each side, so a slightly uneven spacing leaves none of it out.
     */
    private static RedactionTarget inside(int pageNumber, OcrPort.OcrTextSpan word, String raw, int comparedAt,
                                          int length) {
        // Walked as RedactedValues.comparable walks it (by code point, letters and digits, lower case), so each char of the
        // compared text has the raw index it came from.
        int[] rawIndex = new int[2 * raw.length()];
        int n = 0;
        for (int k = 0; k < raw.length(); k += Character.charCount(raw.codePointAt(k))) {
            int cp = raw.codePointAt(k);
            if (!Character.isLetterOrDigit(cp)) continue;
            for (int unit = 0; unit < Character.charCount(Character.toLowerCase(cp)); unit++) rawIndex[n++] = k;
        }
        int first = Math.max(0, rawIndex[comparedAt] - 1);
        int last = Math.min(raw.length() - 1, rawIndex[comparedAt + length - 1] + 1);
        double each = word.width() / raw.length();
        return target(pageNumber, word.left() + first * each, word.top(), (last - first + 1) * each, word.height());
    }

    private static RedactionTarget target(int pageNumber, double left, double top, double width, double height) {
        double l = clamp(left), t = clamp(top);
        return new RedactionTarget(pageNumber, l, t, Math.max(0.0001, Math.min(width, 1 - l)),
                Math.max(0.0001, Math.min(height, 1 - t)));
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
