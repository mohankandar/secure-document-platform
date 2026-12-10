package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.PageRegionsPort.TableCell;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Task 0295 (R3; design {@code docs/work/0295-design.md}, design chat 9 Dec 08:33): a candidate value's context from the
 * page's own structure, read from the reader's word boxes (the design's Source B; no model):
 * <ul>
 *   <li><b>text</b>: the sentence the value is in, words before and after it, and the sentence before (free text,
 *   where a sentence names whose number it is: "the Buyer's Social Security Number is ...");</li>
 *   <li><b>table</b>: the header of the value's column: the top cell of an aligned run of cells over the value, two or
 *   more rows above it (the own-label rule reads the cell directly above already);</li>
 *   <li><b>cell</b> (Source A, a layout model's table cells, when given): the label in the value's own cell, else the
 *   cell to its left, else the cell above it, with its column's and row's header cells. A label nearer on the page but
 *   in another cell (the next field's) is not the value's.</li>
 * </ul>
 * The context is the page's words only, never free text. It names kinds through the own-label rule's label phrases
 * ({@link KindLabels}); a phrase of no catalog kind ("loan number", "account holder") is another label.
 *
 * <p>{@link #confirms} is the confirm step's rule for two separate sources: the context names the value's kind and no
 * other, <b>and</b> the value's own check passes (an issuable SSN written 3-2-4, a card number with Luhn and an issuer
 * prefix, a routing number with its ABA check digit). Anything else: no decision (the value stays as it was).
 *
 * <p>Pure: no settings, no I/O.
 */
public final class ContextLayer {

    /** Where the context came from. */
    public enum Region { TEXT, TABLE, CELL, NONE }

    /**
     * A value's context.
     *
     * @param region     where it came from
     * @param words      the context's words (the sentence, the sentence before, or the column header), page order
     * @param kinds      the catalog kinds its label phrases name
     * @param otherLabel a label phrase of no catalog kind stands in it
     * @param label      the words of the first phrase that named a kind (empty: none); a finding's label words, so no
     *                   other word of the context (it may hold other values) leaves the layer
     */
    public record Context(Region region, List<PageWord> words, Set<EntityType> kinds, boolean otherLabel,
                          List<PageWord> label) {
        public Context {
            words = List.copyOf(words);
            kinds = kinds.isEmpty() ? Set.of() : Set.copyOf(kinds);
            label = List.copyOf(label);
        }

        static final Context NONE = new Context(Region.NONE, List.of(), Set.of(), false, List.of());

        /** The naming phrase's words joined. */
        public String labelText() {
            StringBuilder b = new StringBuilder();
            for (PageWord w : label) b.append(b.isEmpty() ? "" : " ").append(w.text());
            return b.toString();
        }

        /** The context's words joined, for a finding's label words and the debug trace. */
        public String text() {
            StringBuilder b = new StringBuilder();
            for (PageWord w : words) b.append(b.isEmpty() ? "" : " ").append(w.text());
            return b.toString();
        }
    }

    /** A sentence holds at least this many words: shorter runs are labels or table cells, not free text. */
    static final int SENTENCE_WORDS = 6;
    /** Words of a prose row are at most this many row heights apart (a table's columns are further). */
    static final double PROSE_GAP = 1.5;
    /** Rows of one paragraph are at most this many row heights apart (top to top). */
    static final double PARAGRAPH_STEP = 1.8;
    /** A column's cells overlap the value's column by at least this share of the narrower. */
    static final double COLUMN_OVERLAP = 0.5;

    private ContextLayer() {
    }

    /** The value's context: its sentence when it stands in free text, else its column's header, else none. */
    public static Context of(PageWords page, ValuePlace place) {
        return of(page, place, List.of());
    }

    /**
     * The value's context with a layout model's table cells of its page (empty: none): its cell's context when the
     * value stands in a cell whose labels name something, else as {@link #of(PageWords, ValuePlace)}.
     */
    public static Context of(PageWords page, ValuePlace place, List<TableCell> cells) {
        if (page == null || !page.boxesKnown()) return Context.NONE;
        List<PageWord> value = page.wordsAt(place);
        if (value.isEmpty()) return Context.NONE;
        if (cells != null && !cells.isEmpty()) {
            Context cell = cell(page.words(), value, cells);
            if (cell != null) return cell;
        }
        List<List<PageWord>> rows = rows(page.words());
        Context sentence = sentence(rows, value);
        if (sentence != null) return sentence;
        Context header = columnHeader(rows, value);
        return header != null ? header : Context.NONE;
    }

    /**
     * The confirm rule: the context names {@code kind} (an SSN-or-ITIN label names both) and no other kind or label,
     * and the value's own check passes. False when either source is missing or they disagree.
     */
    public static boolean confirms(EntityType kind, String valueText, Context context, LocalDate today) {
        if (context == null || context.region() == Region.NONE || context.otherLabel()) return false;
        if (!context.kinds().contains(kind)) return false;
        for (EntityType named : context.kinds()) {
            if (named != kind && !(sameFamily(named, kind))) return false;
        }
        return valueCheckPasses(kind, valueText, today);
    }

    /** The value's own check: proof of its kind from its characters alone. */
    public static boolean valueCheckPasses(EntityType kind, String valueText, LocalDate today) {
        if (valueText == null) return false;
        String digits = valueText.replaceAll("\\D", "");
        return switch (kind) {
            case SSN, CREDIT_CARD_NUMBER -> OwnLabelRule.shapeOf(kind, valueText, today) == ValueShape.STRONG;
            case BANK_ROUTING_NUMBER -> digits.length() == 9 && valueText.matches("[0-9 -]+")
                    && OwnLabelRule.aba(digits) && OwnLabelRule.routingPrefix(digits);
            default -> false;
        };
    }

    private static boolean sameFamily(EntityType a, EntityType b) {
        Set<EntityType> taxIds = EnumSet.of(EntityType.SSN, EntityType.ITIN);
        return taxIds.contains(a) && taxIds.contains(b);
    }

    // ------------------------------------------------------------------------------------------------------ rows

    /** The page's rows, top to bottom, each left to right. */
    static List<List<PageWord>> rows(List<PageWord> words) {
        List<PageWord> sorted = new ArrayList<>(words);
        sorted.sort(Comparator.comparingDouble(PageWord::top).thenComparingDouble(PageWord::left));
        List<List<PageWord>> rows = new ArrayList<>();
        for (PageWord w : sorted) {
            List<PageWord> row = null;
            for (int i = rows.size() - 1; i >= 0 && i >= rows.size() - 3; i--) {
                if (PageRows.sameRow(rows.get(i).get(0), w)) {
                    row = rows.get(i);
                    break;
                }
            }
            if (row == null) {
                row = new ArrayList<>();
                rows.add(row);
            }
            row.add(w);
        }
        rows.forEach(r -> r.sort(Comparator.comparingDouble(PageWord::left)));
        return rows;
    }

    private static int rowOf(List<List<PageWord>> rows, PageWord w) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).contains(w)) return i;
        return -1;
    }

    // -------------------------------------------------------------------------------------------------- sentence

    /**
     * The value's sentence and the one before, when the value stands in free text: its paragraph's words in reading
     * order, cut at sentence ends. Null when the sentence is shorter than {@link #SENTENCE_WORDS} words besides the value
     * (a label and its value, a table's cells).
     */
    private static Context sentence(List<List<PageWord>> rows, List<PageWord> value) {
        int r = rowOf(rows, value.get(0));
        if (r < 0 || !prose(rows.get(r))) return null;
        // The paragraph: rows next to each other, about one row apart.
        int top = r;
        while (top > 0 && paragraphStep(rows.get(top - 1), rows.get(top))) top--;
        int bottom = r;
        while (bottom + 1 < rows.size() && paragraphStep(rows.get(bottom), rows.get(bottom + 1))) bottom++;
        List<PageWord> flow = new ArrayList<>();
        for (int i = top; i <= bottom; i++) flow.addAll(rows.get(i));
        int first = flow.indexOf(value.get(0));
        int last = flow.indexOf(value.get(value.size() - 1));
        if (first < 0 || last < first) return null;
        int start = first;
        while (start > 0 && !endsSentence(flow.get(start - 1))) start--;
        int end = last;
        while (end < flow.size() - 1 && !endsSentence(flow.get(end))) end++;
        int words = (end - start + 1) - (last - first + 1);
        if (words < SENTENCE_WORDS - 1) return null;
        int before = start;
        if (start > 0) {
            before = start - 1;
            while (before > 0 && !endsSentence(flow.get(before - 1))) before--;
        }
        List<PageWord> context = new ArrayList<>(flow.subList(before, end + 1));
        context.removeAll(value);
        Context named = named(Region.TEXT, context);
        // In prose, everyday words that are labels elsewhere ("closing", "payment", "application") stand anywhere: another
        // label conflicts only right beside the value ("the loan number 412-...", "... 412-55-7531 (order no.)").
        boolean otherBeside = otherLabelBeside(flow.subList(start, first), true)
                || otherLabelBeside(flow.subList(last + 1, end + 1), false);
        return new Context(Region.TEXT, named.words(), named.kinds(), otherBeside, named.label());
    }

    /**
     * Task 0295: an other-label phrase (no catalog kind) right beside the value: ending at the last word before it, or
     * starting at the first word after it, filler words ("number", "no", "is", "was", "#") between them skipped.
     */
    private static boolean otherLabelBeside(List<PageWord> side, boolean before) {
        List<PageWord> words = new ArrayList<>(side);
        if (before) java.util.Collections.reverse(words);
        int k = 0;
        while (k < words.size() && KindLabels.filler(words.get(k))) k++;
        if (k >= words.size()) return false;
        for (KindLabels.Phrase phrase : KindLabels.ALL) {
            if (!phrase.kinds().isEmpty() || KindLabels.MISREAD_ONLY.contains(phrase.words())) continue;
            int n = phrase.words().size();
            List<PageWord> order = new ArrayList<>(side);
            int from = before ? side.size() - k - n : k;
            if (from < 0 || from + n > order.size()) continue;
            boolean all = true;
            for (int j = 0; j < n && all; j++) all = KindLabels.matches(phrase.words().get(j), order.get(from + j));
            if (all) return true;
        }
        return false;
    }

    /** A row of prose: its words follow each other with ordinary spaces (a table's cells stand far apart). */
    static boolean prose(List<PageWord> row) {
        for (int i = 1; i < row.size(); i++) {
            PageWord a = row.get(i - 1);
            PageWord b = row.get(i);
            double gap = b.left() - (a.left() + a.width());
            if (gap > PROSE_GAP * Math.max(a.height(), b.height())) return false;
        }
        return row.size() >= 3;
    }

    private static boolean paragraphStep(List<PageWord> upper, List<PageWord> lower) {
        double height = Math.max(upper.get(0).height(), lower.get(0).height());
        return height > 0 && lower.get(0).top() - upper.get(0).top() <= PARAGRAPH_STEP * height;
    }

    /** A word that ends a sentence: "." "!" "?" after a word of 4 letters or more (not "No.", "Sec.", "S.S.N."). */
    static boolean endsSentence(PageWord w) {
        String t = w.text();
        if (t.endsWith("!") || t.endsWith("?")) return true;
        if (!t.endsWith(".")) return false;
        String letters = t.substring(0, t.length() - 1);
        return letters.length() >= 4 && letters.chars().allMatch(Character::isLetter)
                || letters.length() >= 4 && letters.chars().allMatch(c -> Character.isDigit(c) || c == '-');
    }

    // ------------------------------------------------------------------------------------------------ the column

    /**
     * The header of the value's column: going up from the value's row, each row's words overlapping the value's
     * column; the walk stops at a row with none. The header is the topmost such cell when it holds no digit and is two
     * or more rows above the value (a run of at least one other cell between). Null otherwise.
     */
    private static Context columnHeader(List<List<PageWord>> rows, List<PageWord> value) {
        int r = rowOf(rows, value.get(0));
        if (r < 0) return null;
        double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(0);
        double x1 = value.stream().mapToDouble(w -> w.left() + w.width()).max().orElse(0);
        List<PageWord> topCell = null;
        int cells = 0;
        for (int i = r - 1; i >= 0; i--) {
            List<PageWord> cell = rows.get(i).stream().filter(w -> overlaps(w, x0, x1)).toList();
            if (cell.isEmpty()) break;
            topCell = cell;
            cells++;
            if (cell.stream().noneMatch(w -> w.text().chars().anyMatch(Character::isDigit))) break;
        }
        if (topCell == null || cells < 2) return null;
        if (topCell.stream().anyMatch(w -> w.text().chars().anyMatch(Character::isDigit))) return null;
        return named(Region.TABLE, topCell);
    }

    private static boolean overlaps(PageWord w, double x0, double x1) {
        double shared = Math.min(w.left() + w.width(), x1) - Math.max(w.left(), x0);
        double narrower = Math.min(w.width(), x1 - x0);
        return narrower > 0 && shared >= COLUMN_OVERLAP * narrower;
    }

    // -------------------------------------------------------------------------------------------- the cell (A)

    /**
     * The value's cell context: the cell holding the value's middle (the smallest, if cells overlap); its label is the
     * first of its own words before the value, the cell to its left, the cell above it that names a kind or holds an
     * other label; the header cells of its column and row add theirs. Null when the value is in no cell or nothing
     * there names anything.
     */
    private static Context cell(List<PageWord> words, List<PageWord> value, List<TableCell> cells) {
        double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(0);
        double x1 = value.stream().mapToDouble(w -> w.left() + w.width()).max().orElse(0);
        double y0 = value.stream().mapToDouble(PageWord::top).min().orElse(0);
        double y1 = value.stream().mapToDouble(w -> w.top() + w.height()).max().orElse(0);
        TableCell own = cells.stream().filter(c -> c.holds((x0 + x1) / 2, (y0 + y1) / 2))
                .min(Comparator.comparingDouble(c -> c.width() * c.height())).orElse(null);
        if (own == null) return null;
        List<PageWord> ownWords = wordsIn(words, own);
        int first = ownWords.indexOf(value.get(0));
        List<PageWord> before = first < 0 ? List.of() : ownWords.subList(0, first);
        TableCell left = cells.stream().filter(c -> c.table() == own.table() && c.spansRow(own.row())
                && c.col() + c.colSpan() == own.col()).findFirst().orElse(null);
        TableCell above = cells.stream().filter(c -> c.table() == own.table() && c.spansColumn(own.col())
                && c.row() + c.rowSpan() == own.row()).findFirst().orElse(null);
        Context label = null;
        for (List<PageWord> candidate : List.of(before, wordsIn(words, left), wordsIn(words, above))) {
            Context named = named(Region.CELL, withoutValue(candidate, value));
            if (!named.kinds().isEmpty() || named.otherLabel()) {
                label = named;
                break;
            }
        }
        List<PageWord> headerWords = new ArrayList<>();
        for (TableCell c : cells) {
            if (c == own || c.table() != own.table()) continue;
            boolean overColumn = c.columnHeader() && c.spansColumn(own.col()) && c.row() < own.row();
            boolean besideRow = c.rowHeader() && c.spansRow(own.row()) && c.col() < own.col();
            if (overColumn || besideRow) headerWords.addAll(wordsIn(words, c));
        }
        Context header = named(Region.CELL, withoutValue(headerWords, value));
        boolean headerNames = !header.kinds().isEmpty() || header.otherLabel();
        if (label == null && !headerNames) return null;
        Set<EntityType> kinds = EnumSet.noneOf(EntityType.class);
        List<PageWord> contextWords = new ArrayList<>();
        if (label != null) {
            kinds.addAll(label.kinds());
            contextWords.addAll(label.words());
        }
        kinds.addAll(header.kinds());
        contextWords.addAll(header.words());
        List<PageWord> naming = label != null && !label.label().isEmpty() ? label.label() : header.label();
        return new Context(Region.CELL, contextWords, kinds,
                (label != null && label.otherLabel()) || header.otherLabel(), naming);
    }

    /** The words whose middle is in the cell, in reading order (rows top to bottom, each left to right). */
    private static List<PageWord> wordsIn(List<PageWord> words, TableCell cell) {
        if (cell == null) return List.of();
        List<PageWord> in = words.stream()
                .filter(w -> cell.holds(w.left() + w.width() / 2, w.top() + w.height() / 2)).toList();
        List<PageWord> ordered = new ArrayList<>();
        rows(in).forEach(ordered::addAll);
        return ordered;
    }

    private static List<PageWord> withoutValue(List<PageWord> words, List<PageWord> value) {
        List<PageWord> out = new ArrayList<>(words);
        out.removeAll(value);
        return out;
    }

    // ------------------------------------------------------------------------------------------ the kinds named

    /** The context with the kinds its label phrases name (longest phrase first, each word in one phrase at most). */
    static Context named(Region region, List<PageWord> words) {
        Set<EntityType> kinds = EnumSet.noneOf(EntityType.class);
        boolean other = false;
        List<PageWord> label = List.of();
        int i = 0;
        while (i < words.size()) {
            KindLabels.Phrase found = null;
            for (KindLabels.Phrase phrase : KindLabels.ALL) {
                if (phraseAt(phrase, words, i)) {
                    found = phrase;
                    break;
                }
            }
            if (found == null) {
                i++;
                continue;
            }
            if (found.kinds().isEmpty()) other = true;
            else {
                kinds.addAll(found.kinds());
                if (label.isEmpty()) label = words.subList(i, i + found.words().size());
            }
            i += found.words().size();
        }
        return new Context(region, words, kinds, other, label);
    }

    private static boolean phraseAt(KindLabels.Phrase phrase, List<PageWord> words, int i) {
        List<String> p = phrase.words();
        if (i + p.size() > words.size()) return false;
        for (int k = 0; k < p.size(); k++) {
            if (!KindLabels.matches(p.get(k), words.get(i + k))) return false;
        }
        // A phrase OCR only misreads ("pl" for "DL") never labels from a sentence or a header.
        return !KindLabels.MISREAD_ONLY.contains(p);
    }
}
