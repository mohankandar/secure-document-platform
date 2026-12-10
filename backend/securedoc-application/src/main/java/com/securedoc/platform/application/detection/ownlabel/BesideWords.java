package com.securedoc.platform.application.detection.ownlabel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Task 0313: the words printed right beside a value, as a label stands there, for the language pack's lists (whole phrases,
 * which the label table of the own-label rule may know only in part: "Service Reference" is "Reference" there).
 * <ul>
 *   <li>{@link #before}: the words before the value on its row, back to the nearest word with a digit (at most
 *   {@link #MOST_WORDS}). A card field code right before the value ("4b") is kept as the last word.</li>
 *   <li>{@link #captionAbove}: the row directly above, its words over the value and those that run on from them (a caption
 *   that starts over the value and is longer than it).</li>
 * </ul>
 * With no word boxes (plain text), the text before the value on its line, and the line before when the value starts its
 * line. Each is null when nothing stands there.
 */
public final class BesideWords {

    /** The most words a label before a value on its row has. */
    static final int MOST_WORDS = 6;
    /** How far up the caption's row may be, in the value's heights. */
    private static final double ROWS_UP = 2.6;
    /** How far left of the value a caption over it may start (page widths). */
    private static final double CAPTION_LEFT = 0.04;

    private BesideWords() {
    }

    /** The words before the value on its row (see the class), or null. */
    public static String before(PageWords page, ValuePlace place) {
        List<PageWord> value = page == null || place == null ? List.of() : page.wordsAt(place);
        if (value.isEmpty()) return null;
        List<String> words = new ArrayList<>();
        if (!page.boxesKnown()) {
            String text = page.text();
            int start = value.get(0).start();
            int lineStart = text.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
            for (String w : text.substring(lineStart, Math.max(lineStart, start)).strip().split("\\s+")) {
                if (!w.isEmpty()) words.add(w);
            }
        } else {
            PageWord first = first(value);
            page.words().stream()
                    .filter(w -> !value.contains(w) && PageRows.sameRow(w, first)
                            && w.right() <= first.left() + first.height() * 0.2)
                    .sorted(Comparator.comparingDouble(PageWord::left))
                    .forEach(w -> words.add(w.text()));
        }
        List<String> label = new ArrayList<>();
        for (int i = words.size() - 1; i >= 0 && label.size() < MOST_WORDS; i--) {
            String w = words.get(i);
            if (i == words.size() - 1 && LanguagePack.isCardDateRoleCode(w)) {
                label.add(w);
                break;
            }
            if (w.chars().anyMatch(Character::isDigit)) break;
            label.add(0, w);
        }
        return label.isEmpty() ? null : String.join(" ", label);
    }

    /** The caption on the row directly above the value (see the class), or null. */
    public static String captionAbove(PageWords page, ValuePlace place) {
        List<PageWord> value = page == null || place == null ? List.of() : page.wordsAt(place);
        if (value.isEmpty()) return null;
        if (!page.boxesKnown()) {
            String text = page.text();
            int start = value.get(0).start();
            int lineStart = text.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
            if (lineStart == 0 || !text.substring(lineStart, start).isBlank()) return null;
            int previousStart = text.lastIndexOf('\n', lineStart - 2) + 1;
            String previous = text.substring(previousStart, lineStart - 1).strip();
            return previous.isEmpty() || previous.split("\\s+").length > MOST_WORDS * 2 ? null : previous;
        }
        PageWord first = first(value);
        double right = value.stream().mapToDouble(PageWord::right).max().orElse(first.right());
        PageWord nearest = null;
        for (PageWord w : page.words()) {
            if (value.contains(w) || w.top() >= first.top() || first.top() - w.top() > first.height() * ROWS_UP) continue;
            if (w.right() < first.left() - CAPTION_LEFT || w.left() > right) continue;
            if (nearest == null || w.top() > nearest.top()) nearest = w;
        }
        if (nearest == null) return null;
        PageWord row = nearest;
        List<PageWord> onRow = page.words().stream().filter(w -> PageRows.sameRow(w, row))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        List<String> caption = new ArrayList<>();
        PageWord last = null;
        for (PageWord w : onRow) {
            boolean over = w.right() >= first.left() - CAPTION_LEFT && w.left() <= right;
            boolean runsOn = last != null && w.left() - last.right() <= Math.max(w.height(), last.height()) * 2;
            if (over || (!caption.isEmpty() && runsOn)) {
                caption.add(w.text());
                last = w;
            } else if (!caption.isEmpty()) {
                break;
            }
        }
        return caption.isEmpty() ? null : String.join(" ", caption);
    }

    private static PageWord first(List<PageWord> value) {
        return value.stream().min(Comparator.comparingDouble(PageWord::left)).orElseThrow();
    }
}
