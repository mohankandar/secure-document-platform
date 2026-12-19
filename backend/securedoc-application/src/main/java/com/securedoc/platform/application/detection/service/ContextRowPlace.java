package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;

import java.util.ArrayList;
import java.util.List;

/**
 * An AI value that OCR misread stands nowhere in the page's text, so it cannot be placed by its characters. The AI's
 * context still names the line next to it ("4d OLN 123HU4567" above "3 DOB 07/08/1951"). When that neighbour line stands
 * on the page word for word, the value is on the row next to it, in the same direction: on the one word there of the
 * value's shape (the same separators and digit count; at either end one stray letter, glued on or read in a digit's place, is allowed). The characters
 * disagree, so the place is only a proposal for a person, never a cover on its own. No such word, or more than one:
 * nothing is placed.
 */
public final class ContextRowPlace {

    private static volatile boolean on = Boolean.parseBoolean(
            com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_ROW_PLACEMENT_DEFAULT);

    private ContextRowPlace() {
    }

    public static void on(boolean value) {
        on = value;
    }

    public static boolean on() {
        return on;
    }

    /** The value's place as {start, end} in the page's text, or null when the context does not lead to one word. */
    static int[] of(PageText page, String value, String context) {
        if (!on || page == null || page.spans() == null || value == null || context == null
                || value.chars().noneMatch(Character::isDigit)) {
            return null;
        }
        String[] lines = context.split("\\R");
        int own = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains(value)) {
                own = i;
                break;
            }
        }
        if (own < 0) return null;
        String shape = shape(value);
        int[] below = own > 0 ? besideLine(page, lines[own - 1], shape, true) : null;
        int[] above = own + 1 < lines.length ? besideLine(page, lines[own + 1], shape, false) : null;
        if (below != null && above != null && (below[0] != above[0] || below[1] != above[1])) return null;
        return below != null ? below : above;
    }

    /** The one word of the shape on the row after (down) or before (up) the neighbour line, where that line stands. */
    private static int[] besideLine(PageText page, String neighbour, String shape, boolean down) {
        List<TextSpan> line = lineOnPage(page, neighbour.trim().split("\\s+"));
        if (line == null) return null;
        double top = line.stream().mapToDouble(TextSpan::top).min().orElse(0);
        double bottom = line.stream().mapToDouble(s -> s.top() + s.height()).max().orElse(0);
        double height = bottom - top;
        double left = line.stream().mapToDouble(TextSpan::left).min().orElse(0);
        double right = line.stream().mapToDouble(s -> s.left() + s.width()).max().orElse(0);
        double centre = (top + bottom) / 2;
        // The nearest row in that direction, more than half a line height and at most 2.5 line heights away.
        TextSpan nearest = null;
        for (TextSpan s : page.spans()) {
            double c = s.top() + s.height() / 2;
            double gap = down ? c - centre : centre - c;
            if (gap <= height / 2 || gap > 2.5 * height) continue;
            if (nearest == null || gap < (down ? nearest.top() + nearest.height() / 2 - centre
                    : centre - nearest.top() - nearest.height() / 2)) {
                nearest = s;
            }
        }
        if (nearest == null) return null;
        double rowCentre = nearest.top() + nearest.height() / 2;
        int[] found = null;
        for (TextSpan s : page.spans()) {
            double c = s.top() + s.height() / 2;
            if (Math.abs(c - rowCentre) > height / 2) continue;
            if (s.left() + s.width() < left || s.left() > right) continue;
            if (!ofShape(page.text().substring(s.startOffset(), s.endOffset()), shape)) continue;
            if (found != null) return null;
            found = new int[]{s.startOffset(), s.endOffset()};
        }
        return found;
    }

    /** The page's spans that read the neighbour's words one after another, once on the page; null otherwise. */
    private static List<TextSpan> lineOnPage(PageText page, String[] words) {
        List<TextSpan> spans = page.spans();
        List<TextSpan> found = null;
        for (int i = 0; i + words.length <= spans.size(); i++) {
            boolean all = true;
            for (int w = 0; w < words.length && all; w++) {
                TextSpan s = spans.get(i + w);
                all = page.text().substring(s.startOffset(), s.endOffset()).equals(words[w]);
            }
            if (!all) continue;
            if (found != null) return null;
            found = new ArrayList<>(spans.subList(i, i + words.length));
        }
        return found;
    }

    private static boolean ofShape(String word, String shape) {
        if (shape(word).equals(shape)) return true;
        if (word.length() < 2) return false;
        boolean strayFirst = Character.isLetter(word.charAt(0)) && shape(word.substring(1)).equals(shape);
        boolean strayLast = Character.isLetter(word.charAt(word.length() - 1))
                && shape(word.substring(0, word.length() - 1)).equals(shape);
        return strayFirst || strayLast || inDigitsPlace(word, shape, 0) || inDigitsPlace(word, shape, word.length() - 1);
    }

    /** OCR reads an end digit as a letter (0 as Q or O, 1 as I): the letter stands where the shape has a digit. */
    private static boolean inDigitsPlace(String word, String shape, int at) {
        if (word.length() != shape.length() || shape.charAt(at) != '#' || !Character.isLetter(word.charAt(at))) {
            return false;
        }
        return shape(word.substring(0, at) + '0' + word.substring(at + 1)).equals(shape);
    }

    /** Digits as '#', everything else as it stands. */
    private static String shape(String text) {
        return text.replaceAll("\\d", "#");
    }
}
