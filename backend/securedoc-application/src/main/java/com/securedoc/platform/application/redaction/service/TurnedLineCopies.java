package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.TurnedLinesPort.Word;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0328 (R1/R3; design chat 10 Dec 09:40, proof of concept {@code queue/docs/turned-poc/result-t1.md}): a run of
 * words on a turned line that equals a value already covered on its page gets a cover over the run's box. Compared as
 * the final check compares ({@link RedactedValues#comparable}: letters and digits, lower case, at least
 * {@link RedactedValues#MIN_CHARACTERS}).
 *
 * <p>Only turned lines, only the same value, only where a value is covered already: an upright copy is never covered
 * here, and nothing new is decided. The cover is the run's whole box (a turned copy keeps no digits).
 */
final class TurnedLineCopies {

    /** The longest run looked at, in words. */
    static final int MAX_WORDS = 8;
    /** A run this much under an existing cover of its page is covered already. */
    static final double ALREADY_COVERED = 0.5;

    private TurnedLineCopies() {
    }

    /**
     * The covers to add: for each page, each turned run equal to one of {@code valuesByPage}'s values for that page
     * (raw values), not already under one of {@code targets}.
     */
    static List<RedactionTarget> covers(Map<Integer, List<List<Word>>> turnedLines, Map<Integer, Set<String>> valuesByPage,
                                        List<RedactionTarget> targets) {
        List<RedactionTarget> added = new ArrayList<>();
        for (var page : turnedLines.entrySet()) {
            Set<String> raw = valuesByPage.get(page.getKey());
            if (raw == null || raw.isEmpty()) continue;
            Set<String> values = new java.util.HashSet<>();
            for (String v : raw) {
                String c = RedactedValues.comparable(v);
                if (c.length() >= RedactedValues.MIN_CHARACTERS) values.add(c);
            }
            if (values.isEmpty()) continue;
            List<RedactionTarget> onPage = new ArrayList<>(targets.stream()
                    .filter(t -> t.pageNumber() == page.getKey()).toList());
            for (List<Word> line : page.getValue()) {
                for (int i = 0; i < line.size(); i++) {
                    StringBuilder joined = new StringBuilder();
                    for (int j = i; j < Math.min(line.size(), i + MAX_WORDS); j++) {
                        joined.append(RedactedValues.comparable(line.get(j).text()));
                        String s = joined.toString();
                        if (values.contains(s)) {
                            RedactionTarget run = box(page.getKey(), line.subList(i, j + 1));
                            if (onPage.stream().noneMatch(t -> shareUnder(run, t) >= ALREADY_COVERED)) {
                                added.add(run);
                                onPage.add(run);
                            }
                            break;
                        }
                        if (values.stream().noneMatch(v -> v.startsWith(s))) break;
                    }
                }
            }
        }
        return added;
    }

    private static RedactionTarget box(int page, List<Word> words) {
        double l = Double.MAX_VALUE, t = Double.MAX_VALUE, r = 0, b = 0;
        for (Word w : words) {
            l = Math.min(l, w.left());
            t = Math.min(t, w.top());
            r = Math.max(r, w.left() + w.width());
            b = Math.max(b, w.top() + w.height());
        }
        return new RedactionTarget(page, l, t, r - l, b - t);
    }

    /** The share of {@code a}'s area that lies under {@code b}. */
    static double shareUnder(RedactionTarget a, RedactionTarget b) {
        double w = Math.min(a.left() + a.width(), b.left() + b.width()) - Math.max(a.left(), b.left());
        double h = Math.min(a.top() + a.height(), b.top() + b.height()) - Math.max(a.top(), b.top());
        double area = a.width() * a.height();
        return w <= 0 || h <= 0 || area <= 0 ? 0 : w * h / area;
    }
}
