package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0162: a page's words with their places, the input of {@link OwnLabelRule}. Two builders give one model:
 * {@link #fromPageText} from read words with boxes (OCR, typed pages with spans), {@link #fromText} from plain page
 * text, where each text line is a row and the character column is the x position. In memory only.
 */
public final class PageWords {

    private static final Pattern WORD = Pattern.compile("\\S+");

    private final String text;
    private final List<PageWord> words;
    private final boolean boxesKnown;

    private PageWords(String text, List<PageWord> words, boolean boxesKnown) {
        this.text = text == null ? "" : text;
        this.words = List.copyOf(words);
        this.boxesKnown = boxesKnown;
    }

    /** Plain text: line i is row i (top i, height 1), a word's character column is its left edge. */
    public static PageWords fromText(String text) {
        String t = text == null ? "" : text;
        List<PageWord> words = new ArrayList<>();
        int lineStart = 0;
        int row = 0;
        while (lineStart <= t.length()) {
            int lineEnd = t.indexOf('\n', lineStart);
            if (lineEnd < 0) lineEnd = t.length();
            Matcher m = WORD.matcher(t).region(lineStart, lineEnd);
            while (m.find()) {
                words.add(new PageWord(m.group(), m.start(), m.end(), m.start() - lineStart, row,
                        m.end() - m.start(), 1, 1.0));
            }
            row++;
            lineStart = lineEnd + 1;
        }
        return new PageWords(t, words, false);
    }

    /** Read words with boxes; a span holding several words is split by its characters. No spans: as plain text. */
    public static PageWords fromPageText(PageText page) {
        if (page == null) return fromText("");
        String t = page.text();
        if (page.spans().isEmpty()) return fromText(t);
        List<PageWord> words = new ArrayList<>();
        for (TextSpan span : page.spans()) {
            if (span.startOffset() < 0 || span.endOffset() > t.length() || span.endOffset() <= span.startOffset()) {
                continue;
            }
            int length = span.endOffset() - span.startOffset();
            Matcher m = WORD.matcher(t).region(span.startOffset(), span.endOffset());
            while (m.find()) {
                double from = (double) (m.start() - span.startOffset()) / length;
                double to = (double) (m.end() - span.startOffset()) / length;
                words.add(new PageWord(m.group(), m.start(), m.end(), span.left() + from * span.width(), span.top(),
                        (to - from) * span.width(), span.height(), span.confidence()));
            }
        }
        words.sort(Comparator.comparingInt(PageWord::start));
        return new PageWords(t, words, true);
    }

    public String text() {
        return text;
    }

    public List<PageWord> words() {
        return words;
    }

    /** True when the words carry real boxes (read pages); false for plain text (rows are text lines). */
    public boolean boxesKnown() {
        return boxesKnown;
    }

    /** The words that share characters with {@code place} (text) or whose centre lies in it (box), in text order. */
    public List<PageWord> wordsAt(ValuePlace place) {
        List<PageWord> found = new ArrayList<>();
        for (PageWord w : words) {
            if (place.isBox()) {
                double cx = w.left() + w.width() / 2;
                double cy = w.centre();
                if (cx >= place.left() && cx <= place.left() + place.width()
                        && cy >= place.top() && cy <= place.top() + place.height()) {
                    found.add(w);
                }
            } else if (w.start() < place.end() && place.start() < w.end()) {
                found.add(w);
            }
        }
        return found;
    }

    @Override
    public String toString() {
        return "PageWords[words=" + words.size() + ", boxes=" + boxesKnown + "]";
    }
}
