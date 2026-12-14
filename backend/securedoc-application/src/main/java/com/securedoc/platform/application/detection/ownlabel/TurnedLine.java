package com.securedoc.platform.application.detection.ownlabel;

import java.util.ArrayList;
import java.util.List;

/**
 * Task 0324 (owner's test 9 Dec 2026, owner-2026-12-09/4, TS-611209): a value on a turned line (a margin note at 90°,
 * read as words since task 0300) had its own label right before it on that line ("ID chk - SSN 636-72-1948 ok"), but
 * the label search works in the page's rows: a turned line's words stand one above the other there, so no word is
 * "before it on its row" and the SSN went to a person (STRONG_SHAPE_NO_LABEL).
 *
 * <p>A text line is <b>turned</b> when, from its first word's middle to its last word's, it does not read left to right
 * (more than {@value #STRAIGHT_DEGREES}° off: down or up the page at 90° or 270°, right to left upside down at 180°;
 * at least two words, real boxes), and its words are turned themselves: every word of three characters or more is
 * longer along the line than across it (taller than wide down or up the page, wider than tall at 180°). Such
 * a line is set upright: each word's box is projected on the line's own direction (reading order, first to last word)
 * and across it, and the line becomes a page of its own words alone, one row, in reading order. The label search then
 * reads it as it reads a straight row, both sides of the value. Nothing of the page outside that line is read for it
 * (a caption above, a previous page's foot): those places mean nothing for a turned note. In memory only.</p>
 */
final class TurnedLine {

    /** Within this many degrees of reading left to right, a line is straight. */
    static final double STRAIGHT_DEGREES = 30.0;

    private TurnedLine() {
    }

    /** The turned line's words set upright and the value's words among them. */
    record Upright(PageWords page, List<PageWord> value) {
    }

    /** {@code value}'s text line set upright when it is turned; null when it is not (or the boxes are not known). */
    static Upright of(PageWords page, List<PageWord> value) {
        if (!page.boxesKnown() || value.isEmpty()) return null;
        String text = page.text();
        int at = value.get(0).start();
        int lineStart = text.lastIndexOf('\n', Math.max(0, at - 1)) + 1;
        if (at == 0) lineStart = 0;
        int lineEnd = text.indexOf('\n', at);
        if (lineEnd < 0) lineEnd = text.length();
        List<PageWord> line = new ArrayList<>();
        for (PageWord w : page.words()) {
            if (w.start() >= lineStart && w.end() <= lineEnd) line.add(w);
        }
        line.sort(java.util.Comparator.comparingInt(PageWord::start));
        if (line.size() < 2) return null;
        PageWord first = line.get(0);
        PageWord last = line.get(line.size() - 1);
        double dx = (last.left() + last.width() / 2) - (first.left() + first.width() / 2);
        double dy = last.centre() - first.centre();
        // Reading left to right (within 30°): a straight line, read as rows are.
        double length = Math.hypot(dx, dy);
        if (!(length > 0) || dx / length >= Math.cos(Math.toRadians(STRAIGHT_DEGREES))) return null;
        // Its words are turned too: each of three characters or more is longer along the line than across it (one at
        // least). A page's text line can hold upright words at different heights (a cell's value under its label):
        // they run down the page but are wide, so that is no turned line.
        boolean down = Math.abs(dy) > Math.abs(dx);
        int turnedWords = 0;
        for (PageWord w : line) {
            if (w.text().length() < 3) continue;
            if (down ? w.height() <= w.width() : w.width() <= w.height()) return null;
            turnedWords++;
        }
        if (turnedWords == 0) return null;
        if (!down) {
            // Right to left (upside down): one row, every word's middle within a word's height of the first's; a line
            // whose words wrap onto a row further down and left is no upside-down line.
            for (PageWord w : line) {
                if (Math.abs(w.centre() - first.centre()) > Math.max(w.height(), first.height())) return null;
            }
        }
        double ux = dx / length;
        double uy = dy / length;
        // Across the line: the reading direction turned a quarter clockwise (upright text reads right, its "down" is +y).
        double nx = -uy;
        double ny = ux;
        List<PageWord> upright = new ArrayList<>(line.size());
        List<PageWord> uprightValue = new ArrayList<>(value.size());
        double top = Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        double[][] spans = new double[line.size()][];
        for (int i = 0; i < line.size(); i++) {
            spans[i] = projected(line.get(i), ux, uy, nx, ny);
            top = Math.min(top, spans[i][2]);
            bottom = Math.max(bottom, spans[i][3]);
        }
        for (int i = 0; i < line.size(); i++) {
            PageWord w = line.get(i);
            PageWord set = new PageWord(w.text(), w.start(), w.end(), spans[i][0], top, spans[i][1] - spans[i][0],
                    bottom - top, w.confidence());
            upright.add(set);
            if (value.contains(w)) uprightValue.add(set);
        }
        if (uprightValue.size() != value.size()) return null;
        return new Upright(PageWords.placed(text, upright), uprightValue);
    }

    /** The word's box projected on the line's direction (u) and across it (n): {uMin, uMax, nMin, nMax}. */
    private static double[] projected(PageWord w, double ux, double uy, double nx, double ny) {
        double[] xs = {w.left(), w.right(), w.left(), w.right()};
        double[] ys = {w.top(), w.top(), w.bottom(), w.bottom()};
        double uMin = Double.MAX_VALUE, uMax = -Double.MAX_VALUE, nMin = Double.MAX_VALUE, nMax = -Double.MAX_VALUE;
        for (int k = 0; k < 4; k++) {
            double u = xs[k] * ux + ys[k] * uy;
            double n = xs[k] * nx + ys[k] * ny;
            uMin = Math.min(uMin, u);
            uMax = Math.max(uMax, u);
            nMin = Math.min(nMin, n);
            nMax = Math.max(nMax, n);
        }
        return new double[]{uMin, uMax, nMin, nMax};
    }
}
