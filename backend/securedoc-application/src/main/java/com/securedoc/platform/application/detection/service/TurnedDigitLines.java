package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A line printed sideways in a margin (a card number noted up the left edge) is read less surely than the body: a
 * small or faint turned note comes back with a digit group damaged or run together, and then no finder sees the value
 * in it. Such a line is found by its words' shape, each box much taller than wide, stacked in one column. When it holds
 * at least {@link #MIN_DIGITS} digits that no found value takes (by its text or its box), it is answered as a whole, so
 * it never leaves the page unseen. Upright text is never a turned line: its words are wider than tall.
 */
public final class TurnedDigitLines {

    /** A word box at least this much taller than wide (in page points) is turned text. */
    static final double TALL_TO_WIDE = 1.5;

    /** Upright words this short can be taller than wide ("1", "I"); only longer words start a turned line. */
    static final int MIN_SEED_LETTERS = 3;

    /** Twelve digits: more than any short code beside a value (an approval code, a date), fewer than a card number. */
    static final int MIN_DIGITS = 12;

    /** A short piece of the line (a damaged group read as two words) joins it this close above or below its ends. */
    static final double REACH = 0.02;

    private TurnedDigitLines() {
    }

    /** A turned line on the page (page shares) and the digits in it no found value takes. */
    public record Line(double left, double top, double width, double height, int digits) {
    }

    /** The page's turned lines that hold at least {@link #MIN_DIGITS} digits no found value on the page takes. */
    public static List<Line> unaccounted(PageText page, List<FindingLocation> found) {
        List<TextSpan> words = words(page);
        List<double[]> columns = new ArrayList<>();
        List<TextSpan> seeds = words.stream().filter(s -> seed(page, s))
                .sorted(Comparator.comparingDouble(TextSpan::top)).toList();
        for (TextSpan s : seeds) {
            double[] column = columns.stream().filter(c -> s.left() < c[2] && s.left() + s.width() > c[0])
                    .findFirst().orElse(null);
            if (column == null) {
                columns.add(new double[]{s.left(), s.top(), s.left() + s.width(), s.top() + s.height()});
            } else {
                column[0] = Math.min(column[0], s.left());
                column[1] = Math.min(column[1], s.top());
                column[2] = Math.max(column[2], s.left() + s.width());
                column[3] = Math.max(column[3], s.top() + s.height());
            }
        }
        List<Line> lines = new ArrayList<>();
        for (double[] c : columns) {
            double left = c[0], top = c[1], right = c[2], bottom = c[3];
            int digits = 0;
            for (TextSpan s : words) {
                double x = s.left() + s.width() / 2, y = s.top() + s.height() / 2;
                if (x < c[0] || x > c[2] || y < c[1] - REACH || y > c[3] + REACH) continue;
                left = Math.min(left, s.left());
                top = Math.min(top, s.top());
                right = Math.max(right, s.left() + s.width());
                bottom = Math.max(bottom, s.top() + s.height());
                if (!taken(s, found)) digits += (int) text(page, s).chars().filter(Character::isDigit).count();
            }
            if (digits >= MIN_DIGITS) lines.add(new Line(left, top, right - left, bottom - top, digits));
        }
        return lines;
    }

    private static List<TextSpan> words(PageText page) {
        return page.spans().stream()
                .filter(s -> s.startOffset() >= 0 && s.endOffset() <= page.text().length()
                        && s.endOffset() > s.startOffset())
                .toList();
    }

    private static boolean seed(PageText page, TextSpan s) {
        String text = text(page, s);
        long letters = text.chars().filter(Character::isLetterOrDigit).count();
        return letters >= MIN_SEED_LETTERS && s.height() * page.height() >= TALL_TO_WIDE * s.width() * page.width();
    }

    private static String text(PageText page, TextSpan s) {
        return page.text().substring(s.startOffset(), s.endOffset());
    }

    /** A found value takes a word when its text overlaps the word's, or its box holds the word's centre. */
    private static boolean taken(TextSpan s, List<FindingLocation> found) {
        double x = s.left() + s.width() / 2, y = s.top() + s.height() / 2;
        for (FindingLocation f : found) {
            if (f.startOffset() < s.endOffset() && s.startOffset() < f.endOffset()) return true;
            FindingLocation.BoundingBox b = f.boundingBox();
            if (b != null && x >= b.left() && x <= b.left() + b.width() && y >= b.top() && y <= b.top() + b.height()) {
                return true;
            }
        }
        return false;
    }
}
