package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TurnedLinesPort.Word;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0395 (group A): the copies of a covered value on its page, found as the check of the redacted copy finds a value
 * ({@link RedactedValues}: the page's words in reading order, across lines, compared as letters and digits, lower case,
 * at least {@link RedactedValues#MIN_CHARACTERS}). A run of words equal to a value covered on its page, not already
 * under a cover, gets a cover over each line it crosses (a number printed down a margin is one run over several lines,
 * and one box over all of them would cover what lies between). No value is kept or logged.
 */
final class SamePageCopies {

    /** The longest run looked at, in words (as {@link TurnedLineCopies#MAX_WORDS}). */
    static final int MAX_WORDS = TurnedLineCopies.MAX_WORDS;

    private SamePageCopies() {
    }

    /** The page's words as lines of the page text (the spans whose first character lies on it, in reading order). */
    static List<List<Word>> lines(PageText page) {
        String text = page.text();
        List<TextSpan> spans = new ArrayList<>(page.spans());
        spans.sort(Comparator.comparingInt(TextSpan::startOffset));
        List<List<Word>> lines = new ArrayList<>();
        List<Word> line = new ArrayList<>();
        int lineEnd = -1;
        for (TextSpan span : spans) {
            if (span.endOffset() <= span.startOffset() || span.endOffset() > text.length()) continue;
            String word = text.substring(span.startOffset(), span.endOffset()).strip();
            if (word.isEmpty() || span.width() <= 0 || span.height() <= 0) continue;
            if (span.startOffset() >= lineEnd) {
                if (!line.isEmpty()) lines.add(line);
                line = new ArrayList<>();
                int newline = text.indexOf('\n', span.startOffset());
                lineEnd = newline < 0 ? text.length() : newline;
            }
            line.add(new Word(word, span.left(), span.top(), span.width(), span.height()));
        }
        if (!line.isEmpty()) lines.add(line);
        return lines;
    }

    /**
     * The covers to add: for each page, each run of its words (in reading order, across lines) equal to one of
     * {@code valuesByPage}'s values for that page (raw values), one cover per line the run crosses, each not already
     * under one of {@code targets}.
     */
    static List<RedactionTarget> covers(Map<Integer, List<List<Word>>> pages, Map<Integer, Set<String>> valuesByPage,
                                        List<RedactionTarget> targets) {
        List<RedactionTarget> added = new ArrayList<>();
        for (var page : pages.entrySet()) {
            Set<String> raw = valuesByPage.get(page.getKey());
            if (raw == null || raw.isEmpty()) continue;
            Set<String> values = new java.util.HashSet<>();
            for (String v : raw) {
                String c = RedactedValues.comparable(v);
                if (c.length() >= RedactedValues.MIN_CHARACTERS) values.add(c);
            }
            if (values.isEmpty()) continue;
            List<Word> words = new ArrayList<>();
            List<Integer> lineOf = new ArrayList<>();
            int n = 0;
            for (List<Word> line : page.getValue()) {
                for (Word w : line) {
                    words.add(w);
                    lineOf.add(n);
                }
                n++;
            }
            List<RedactionTarget> onPage = new ArrayList<>(targets.stream()
                    .filter(t -> t.pageNumber() == page.getKey()).toList());
            for (int i = 0; i < words.size(); i++) {
                StringBuilder joined = new StringBuilder();
                for (int j = i; j < Math.min(words.size(), i + MAX_WORDS); j++) {
                    joined.append(RedactedValues.comparable(words.get(j).text()));
                    String s = joined.toString();
                    if (values.contains(s)) {
                        for (RedactionTarget piece : pieces(page.getKey(), words.subList(i, j + 1),
                                lineOf.subList(i, j + 1))) {
                            if (onPage.stream().noneMatch(t -> TurnedLineCopies.shareUnder(piece, t)
                                    >= TurnedLineCopies.ALREADY_COVERED)) {
                                added.add(piece);
                                onPage.add(piece);
                            }
                        }
                        break;
                    }
                    if (s.isEmpty() || values.stream().noneMatch(v -> v.startsWith(s))) break;
                }
            }
        }
        return added;
    }

    /** One box per line the run's words lie on. */
    private static List<RedactionTarget> pieces(int page, List<Word> words, List<Integer> lineOf) {
        List<RedactionTarget> out = new ArrayList<>();
        int from = 0;
        for (int k = 1; k <= words.size(); k++) {
            if (k == words.size() || !lineOf.get(k).equals(lineOf.get(from))) {
                out.add(box(page, words.subList(from, k)));
                from = k;
            }
        }
        return out;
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
}
