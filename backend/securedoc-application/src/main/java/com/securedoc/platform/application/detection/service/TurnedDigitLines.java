package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.finding.FindingLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A line printed sideways in a margin (a card number noted up the left edge) is read less surely than the body: a
 * small or faint turned note comes back with a digit group damaged or run together, and then no finder sees the value
 * in it. Such a line is found by its words' shape, each box taller than wide, stacked in one column; a gap ends one
 * line and starts the next, so two short notes in one margin are never added up. When the line holds at least
 * {@link #MIN_DIGITS} digits that no found value takes, it is answered as a whole, so it never leaves the page unseen.
 *
 * <p>Only the line's tall words count (any length, to just past its ends), and upright pieces (a damaged group read
 * flat) only just past its ends, so an upright table under a sideways header is not counted. A found value takes only
 * the digits under it, by text or by box, so a found date touching a damaged card group does not hide the group. A
 * page turned as a whole is set upright by the reader before this; one it could not set upright gives every word tall,
 * and then its long numbers are answered, which fails safe.
 */
public final class TurnedDigitLines {

    /** A word box taller than wide (in page points) is turned text. */
    static final double TALL_TO_WIDE = 1.0;

    /** A line starts at a turned word of three or more letters; shorter upright words ("1", "I") can be tall too. */
    static final int MIN_SEED_LETTERS = 3;

    /** Twelve digits: more than any short code beside a value (an approval code, a date), fewer than a card number. */
    static final int MIN_DIGITS = 12;

    /** An upright piece of the line (a damaged group read flat) joins it this close past its ends (page share). */
    static final double REACH = 0.02;

    /** A turned word further than this below a line's end starts a new line (page share). */
    static final double GAP = 2 * REACH;

    public static final String DETECTOR = "turned-digits-check";

    private static volatile boolean on =
            Boolean.parseBoolean(DetectionSettings.TURNED_DIGITS_TO_PERSON_DEFAULT);

    private TurnedDigitLines() {
    }

    /** Whether a turned line with digits no found value takes goes to a person. */
    public static boolean on() {
        return on;
    }

    static void on(boolean value) {
        on = value;
    }

    /** A turned line on the page (page shares) and the digits in it no found value takes. */
    public record Line(double left, double top, double width, double height, int digits) {
    }

    /** The page's turned lines that hold at least {@link #MIN_DIGITS} digits no found value on the page takes. */
    public static List<Line> unaccounted(PageText page, List<FindingLocation> found) {
        List<TextSpan> words = words(page);
        Set<TextSpan> tall = words.stream().filter(s -> tall(page, s)).collect(Collectors.toSet());
        List<double[]> columns = new ArrayList<>();
        List<TextSpan> seeds = tall.stream().filter(s -> letters(page, s) >= MIN_SEED_LETTERS)
                .sorted(Comparator.comparingDouble(TextSpan::top)).toList();
        for (TextSpan s : seeds) {
            double[] column = null;
            for (double[] c : columns) {
                if (s.left() < c[2] && s.left() + s.width() > c[0] && s.top() <= c[3] + GAP) column = c;
            }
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
                if (x < c[0] || x > c[2]) continue;
                boolean inLine = tall.contains(s) ? y >= c[1] - REACH && y <= c[3] + REACH
                        : (y >= c[1] - REACH && y < c[1]) || (y > c[3] && y <= c[3] + REACH);
                if (!inLine) continue;
                left = Math.min(left, s.left());
                top = Math.min(top, s.top());
                right = Math.max(right, s.left() + s.width());
                bottom = Math.max(bottom, s.top() + s.height());
                digits += untakenDigits(page, s, tall.contains(s), found);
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

    private static boolean tall(PageText page, TextSpan s) {
        return s.height() * page.height() > TALL_TO_WIDE * s.width() * page.width();
    }

    private static long letters(PageText page, TextSpan s) {
        return page.text().substring(s.startOffset(), s.endOffset()).chars().filter(Character::isLetterOrDigit).count();
    }

    /**
     * The word's digits no found value takes. Each digit has its own slice of the word's box: along its width for an
     * upright word, along its height for a turned one. A turned word may read up or down, so a found box takes a
     * turned digit only when it holds the digit's slice both ways.
     */
    private static int untakenDigits(PageText page, TextSpan s, boolean turned, List<FindingLocation> found) {
        int n = s.endOffset() - s.startOffset();
        int digits = 0;
        for (int i = 0; i < n; i++) {
            int at = s.startOffset() + i;
            if (!Character.isDigit(page.text().charAt(at))) continue;
            double share = (i + 0.5) / n;
            double x1 = turned ? s.left() + s.width() / 2 : s.left() + s.width() * share;
            double y1 = turned ? s.top() + s.height() * share : s.top() + s.height() / 2;
            double y2 = turned ? s.top() + s.height() * (1 - share) : y1;
            boolean taken = false;
            for (FindingLocation f : found) {
                FindingLocation.BoundingBox b = f.boundingBox();
                if ((f.startOffset() <= at && at < f.endOffset())
                        || (b != null && holds(b, x1, y1) && holds(b, x1, y2))) {
                    taken = true;
                    break;
                }
            }
            if (!taken) digits++;
        }
        return digits;
    }

    private static boolean holds(FindingLocation.BoundingBox b, double x, double y) {
        return x >= b.left() && x <= b.left() + b.width() && y >= b.top() && y <= b.top() + b.height();
    }
}
