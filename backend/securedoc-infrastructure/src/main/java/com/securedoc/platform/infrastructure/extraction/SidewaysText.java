package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TurnedLinesPort.Word;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Task 0358 (trial, design chat 13 Dec 15:00 item 3): a note printed sideways in a margin (a card number written at 90°
 * beside the body) is not read by the upright reading, so Find never saw it. When the trial is on, each page's turned
 * lines (read by Tesseract, as the redaction step's task 0328 reads them) are added after the page's text, each line
 * upright in reading order, each word at its own place, so the rule finders and the AI read them as any other line. A
 * turned value is still covered only with its own label, as any value.
 *
 * <p>A line whose letters and digits the page's text already holds at the line's own place (the upright reading read
 * it there) is not added twice. The same value printed upright elsewhere does not count (C's second look, 13 Dec 15:47):
 * the margin copy is then added, so Find covers it too.
 * Off by default ({@code securedoc.detection.sideways-text.enabled}). In memory only; nothing is kept or logged.
 */
public final class SidewaysText {

    private static volatile boolean on;

    private SidewaysText() {
    }

    /** Task 0358: the trial switch, set once at start. */
    public static void enabled(boolean enabled) {
        on = enabled;
    }

    static boolean on() {
        return on;
    }

    /** {@code page} with each of {@code lines} its text does not already hold added after its text. */
    static PageText with(PageText page, List<List<Word>> lines) {
        if (lines == null || lines.isEmpty()) return page;
        StringBuilder all = null;
        List<TextSpan> spans = null;
        for (List<Word> line : lines) {
            StringBuilder joined = new StringBuilder();
            for (Word word : line) joined.append(word.text()).append(' ');
            String key = letters(joined.toString());
            if (key.isEmpty() || letters(textAt(page, line)).contains(key)) continue;
            if (all == null) {
                all = new StringBuilder(page.text());
                spans = new ArrayList<>(page.spans());
            }
            if (!all.isEmpty() && all.charAt(all.length() - 1) != '\n') all.append('\n');
            boolean first = true;
            for (Word word : line) {
                String text = word.text().strip();
                if (text.isEmpty()) continue;
                if (!first) all.append(' ');
                first = false;
                int start = all.length();
                all.append(text);
                spans.add(new TextSpan(start, all.length(), word.left(), word.top(), word.width(), word.height(), 1.0));
            }
            all.append('\n');
        }
        return all == null ? page : new PageText(page.pageNumber(), page.width(), page.height(), all.toString(), spans,
                page.visualRegions(), page.source(), page.sourceConfidence(), page.reader(),
                page.unreadLetterShare());
    }

    /** The page's text whose spans lie over the line's box (in reading order of the page's text). */
    static String textAt(PageText page, List<Word> line) {
        double l = Double.MAX_VALUE, t = Double.MAX_VALUE, r = -Double.MAX_VALUE, b = -Double.MAX_VALUE;
        for (Word w : line) {
            l = Math.min(l, w.left());
            t = Math.min(t, w.top());
            r = Math.max(r, w.left() + w.width());
            b = Math.max(b, w.top() + w.height());
        }
        StringBuilder out = new StringBuilder();
        String text = page.text();
        for (TextSpan span : page.spans()) {
            if (span.left() >= r || span.left() + span.width() <= l || span.top() >= b || span.top() + span.height() <= t) {
                continue;
            }
            if (span.startOffset() >= 0 && span.endOffset() <= text.length() && span.startOffset() < span.endOffset()) {
                out.append(text, span.startOffset(), span.endOffset());
            }
        }
        return out.toString();
    }

    /** Lower-case letters and digits only. */
    static String letters(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) out.append(c);
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    /** The number of lines {@code with} added: lines of {@code after} past {@code before}'s text. */
    static int added(PageText before, PageText after) {
        if (after == before) return 0;
        String tail = after.text().substring(Math.min(before.text().length(), after.text().length()));
        return (int) tail.lines().filter(l -> !l.isBlank()).count();
    }
}
