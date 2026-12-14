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

    /** W10 (ts1w-13's NV disclosure): {@code securedoc.detection.stacked-turned-words.enabled}, default off. */
    private static volatile boolean stackedTurnedWords;

    /** Switches it (the detection service's wiring at start; tests set and reset it). */
    public static void stackedTurnedWords(boolean on) {
        stackedTurnedWords = on;
    }

    /**
     * W10 (ts1w-13's NV disclosure, round 20261214-162642): on a scanned page the finished PDF's hidden text has each word
     * of a sideways note written upright, one word per text line, so the note is no text line of two words. The value's
     * one-word line and the one-word lines right before and after it in the text, one column (their boxes share width)
     * each within {@value #STACK_GAP} column widths of the next, and each of 3 characters or more taller than wide, are
     * taken as the note's line, in text order. The
     * check that its long words are turned (below) then decides as for any line: a column of upright values (wide words)
     * is none. Any other case: the line as it was.
     */
    private static List<PageWord> stack(PageWords page, List<PageWord> line) {
        if (line.size() != 1) return line;
        String text = page.text();
        int[] breaks = breaks(text);
        java.util.Map<Integer, List<PageWord>> lines = new java.util.HashMap<>();
        for (PageWord w : page.words()) lines.computeIfAbsent(lineOf(breaks, w.start()), k -> new ArrayList<>()).add(w);
        int at = lineOf(breaks, line.get(0).start());
        java.util.LinkedList<PageWord> stack = new java.util.LinkedList<>(line);
        for (int n = at - 1; ; n--) {
            PageWord w = alone(lines.get(n));
            if (w == null || !inColumn(stack.getFirst(), w)) break;
            stack.addFirst(w);
        }
        for (int n = at + 1; ; n++) {
            PageWord w = alone(lines.get(n));
            if (w == null || !inColumn(stack.getLast(), w)) break;
            stack.addLast(w);
        }
        return stack.size() < 2 ? line : new ArrayList<>(stack);
    }

    /** Within this many column widths of each other, two stacked words are one note. */
    static final double STACK_GAP = 3.0;

    private static int[] breaks(String text) {
        return java.util.stream.IntStream.range(0, text.length()).filter(i -> text.charAt(i) == '\n').toArray();
    }

    /** The number of line breaks before {@code offset}: its text line. */
    private static int lineOf(int[] breaks, int offset) {
        int i = java.util.Arrays.binarySearch(breaks, offset);
        return i >= 0 ? i : -i - 1;
    }

    private static PageWord alone(List<PageWord> words) {
        return words != null && words.size() == 1 ? words.get(0) : null;
    }

    /** {@code b} joins the stack beside {@code a}: one column, near, and itself turned when it has 3 characters or more. */
    private static boolean inColumn(PageWord a, PageWord b) {
        if (!a.overlapsHorizontally(b)) return false;
        // An upright word (a label above the note, a column header) is never part of a sideways note.
        if (b.text().length() >= 3 && b.height() <= b.width()) return false;
        double width = Math.max(a.width(), b.width());
        double gap = Math.max(b.top() - a.bottom(), a.top() - b.bottom());
        return width > 0 && gap <= STACK_GAP * width;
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
        if (line.size() < 2 && stackedTurnedWords) line = stack(page, line);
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
