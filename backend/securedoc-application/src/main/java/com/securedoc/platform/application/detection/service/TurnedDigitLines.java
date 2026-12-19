package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.detection.ownlabel.LanguagePack;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.finding.EntityType;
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
 * line and starts the next, so two short notes in one margin are never added up. The line is answered as a whole, so
 * it never leaves the page unseen, when what no found value takes is a value's shape: {@link #MIN_DIGITS} digits in all
 * (a card read in damaged groups), one group of {@link #MIN_GROUP} (an SSN, an account number), or a group of
 * {@link #MIN_LABELLED_GROUP} beside the label of a kind that is on (a licence or passport number under its label).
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

    /**
     * Nine digits in one group (an SSN, a taxpayer or account number): more than a date or a form number holds. A group
     * is digits joined only by spaces, dashes, slashes or dots; a letter, or a digit a found value takes, ends it.
     */
    static final int MIN_GROUP = 9;

    /** Beside a label of a kind that is on, a group of four digits is enough (a licence or passport number, a date). */
    static final int MIN_LABELLED_GROUP = 4;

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

    /**
     * A turned line on the page (page shares): the digits in it no found value takes, its longest group of them, and
     * the kinds (of those on) whose label it holds.
     */
    public record Line(double left, double top, double width, double height, int digits, int group,
                       Set<EntityType> labels) {

        /** Whether the line goes to a person: many digits, one long group, or a value beside its label. */
        boolean answered() {
            return digits >= MIN_DIGITS || group >= MIN_GROUP || (!labels.isEmpty() && group >= MIN_LABELLED_GROUP);
        }
    }

    /** {@link #unaccounted(PageText, List, Set)} with no kind's label counted. */
    public static List<Line> unaccounted(PageText page, List<FindingLocation> found) {
        return unaccounted(page, found, Set.of());
    }

    /**
     * The page's turned lines that hold a value no found value on the page takes: at least {@link #MIN_DIGITS} digits,
     * a group of {@link #MIN_GROUP}, or a group of {@link #MIN_LABELLED_GROUP} beside a label of a kind in {@code on}.
     */
    public static List<Line> unaccounted(PageText page, List<FindingLocation> found, Set<EntityType> on) {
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
            List<TextSpan> inColumn = new ArrayList<>();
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
                inColumn.add(s);
            }
            inColumn.sort(Comparator.comparingDouble(s -> s.top() + s.height() / 2));
            // Each character's class along the line: an untaken digit, a joining mark, or anything that ends a group.
            StringBuilder marks = new StringBuilder();
            List<String> lineWords = new ArrayList<>();
            List<String> wordMarks = new ArrayList<>();
            int digits = 0;
            for (TextSpan s : inColumn) {
                boolean[] taken = taken(page, s, tall.contains(s), found);
                String text = page.text().substring(s.startOffset(), s.endOffset());
                StringBuilder own = new StringBuilder(text.length());
                for (int i = 0; i < text.length(); i++) {
                    char ch = text.charAt(i);
                    if (Character.isDigit(ch)) {
                        own.append(taken[i] ? TAKEN : DIGIT);
                        if (!taken[i]) digits++;
                    } else {
                        own.append(JOINING.indexOf(ch) >= 0 ? ' ' : '|');
                    }
                }
                marks.append(own.toString().replace(TAKEN, '|')).append(' ');
                lineWords.add(text);
                wordMarks.add(own.toString());
            }
            Line line = new Line(left, top, right - left, bottom - top, digits, longestGroup(marks),
                    labelsIn(lineWords, wordMarks, on));
            if (line.answered()) lines.add(line);
        }
        return lines;
    }

    /** Marks that join a value's digits into one group: "123-45-6789", "4111 1111", "01/02/1990", "12.345.678". */
    private static final String JOINING = " -/.";

    /** A character's class along the line: a digit no found value takes, and one a found value takes. */
    private static final char DIGIT = 'd';
    private static final char TAKEN = 't';

    private static int longestGroup(CharSequence marks) {
        int best = 0, run = 0;
        for (int i = 0; i < marks.length(); i++) {
            char m = marks.charAt(i);
            if (m == 'd') best = Math.max(best, ++run);
            else if (m == '|') run = 0;
        }
        return best;
    }

    /**
     * The kinds in {@code on} whose label phrase the line's words hold, read either way along the line, and that reach a
     * group of at least {@link #MIN_LABELLED_GROUP} untaken digits: the first digits next to the phrase on either side,
     * past any words of letters only ("SSN on file 123-45-6789"). A found value's digit there ends the label's reach: the
     * label names that value ("card 4111 … auth 601652" holds no card number left to answer). {@code marks} gives each
     * word's characters: {@link #DIGIT}, {@link #TAKEN}, a joining mark as a space, anything else as '|'.
     */
    static Set<EntityType> labelsIn(List<String> lineWords, List<String> marks, Set<EntityType> on) {
        if (on.isEmpty()) return Set.of();
        List<String> folded = new ArrayList<>();
        List<String> foldedMarks = new ArrayList<>();
        for (int i = 0; i < lineWords.size(); i++) {
            String word = lineWords.get(i);
            String mark = marks.get(i);
            // A label stuck to its value ("SSN:123456789", "DL#1234567") is read as the label, then the value.
            int digit = firstDigit(word);
            if (digit > 0 && !folded(word.substring(0, digit)).isEmpty()
                    && folded(word.substring(0, digit)).chars().noneMatch(Character::isDigit)) {
                folded.add(folded(word.substring(0, digit)));
                foldedMarks.add(mark.substring(0, digit));
                word = word.substring(digit);
                mark = mark.substring(digit);
            }
            String w = folded(word);
            if (w.isEmpty() && mark.indexOf(DIGIT) < 0 && mark.indexOf(TAKEN) < 0) continue;
            folded.add(w);
            foldedMarks.add(mark);
        }
        Set<EntityType> found = java.util.EnumSet.noneOf(EntityType.class);
        for (EntityType kind : on) {
            for (List<String> phrase : LanguagePack.kindLabels(kind.name())) {
                List<String> words = phrase.stream().map(TurnedDigitLines::folded).filter(w -> !w.isEmpty()).toList();
                List<String> reversed = new ArrayList<>(words);
                java.util.Collections.reverse(reversed);
                if (!words.isEmpty() && (reaches(folded, foldedMarks, words) || reaches(folded, foldedMarks, reversed))) {
                    found.add(kind);
                    break;
                }
            }
        }
        return Set.copyOf(found);
    }

    private static int firstDigit(String word) {
        for (int i = 0; i < word.length(); i++) {
            if (Character.isDigit(word.charAt(i))) return i;
        }
        return -1;
    }

    /** Whether {@code phrase} stands in {@code line} with an untaken group of the labelled size next to it. */
    private static boolean reaches(List<String> line, List<String> marks, List<String> phrase) {
        for (int i = 0; i + phrase.size() <= line.size(); i++) {
            if (!line.subList(i, i + phrase.size()).equals(phrase)) continue;
            StringBuilder after = new StringBuilder();
            for (int k = i + phrase.size(); k < line.size(); k++) after.append(marks.get(k)).append(' ');
            StringBuilder before = new StringBuilder();
            for (int k = i - 1; k >= 0; k--) before.append(new StringBuilder(marks.get(k)).reverse()).append(' ');
            if (firstGroup(after) >= MIN_LABELLED_GROUP || firstGroup(before) >= MIN_LABELLED_GROUP) return true;
        }
        return false;
    }

    /** The length of the first digit group along {@code marks}, past letters; 0 when a found value's digit comes first. */
    private static int firstGroup(CharSequence marks) {
        int run = 0;
        for (int i = 0; i < marks.length(); i++) {
            char m = marks.charAt(i);
            if (run == 0) {
                if (m == TAKEN) return 0;
                if (m == DIGIT) run = 1;
            } else if (m == DIGIT) {
                run++;
            } else if (m != ' ') {
                return run;
            }
        }
        return run;
    }

    /** A word as labels are compared: lower case, letters and digits only ("D.O.B." is "dob", "SSN:" is "ssn"). */
    private static String folded(String word) {
        StringBuilder b = new StringBuilder(word.length());
        for (char ch : word.toLowerCase(java.util.Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(ch)) b.append(ch);
        }
        return b.toString();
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
     * Which of the word's characters a found value takes. Each character has its own slice of the word's box: along its
     * width for an upright word, along its height for a turned one. A turned word may read up or down, so a found box
     * takes a turned character only when it holds the character's slice both ways.
     */
    private static boolean[] taken(PageText page, TextSpan s, boolean turned, List<FindingLocation> found) {
        int n = s.endOffset() - s.startOffset();
        boolean[] taken = new boolean[n];
        for (int i = 0; i < n; i++) {
            int at = s.startOffset() + i;
            double share = (i + 0.5) / n;
            double x1 = turned ? s.left() + s.width() / 2 : s.left() + s.width() * share;
            double y1 = turned ? s.top() + s.height() * share : s.top() + s.height() / 2;
            double y2 = turned ? s.top() + s.height() * (1 - share) : y1;
            for (FindingLocation f : found) {
                FindingLocation.BoundingBox b = f.boundingBox();
                if ((f.startOffset() <= at && at < f.endOffset())
                        || (b != null && holds(b, x1, y1) && holds(b, x1, y2))) {
                    taken[i] = true;
                    break;
                }
            }
        }
        return taken;
    }

    private static boolean holds(FindingLocation.BoundingBox b, double x, double y) {
        return x >= b.left() && x <= b.left() + b.width() && y >= b.top() && y <= b.top() + b.height();
    }
}
