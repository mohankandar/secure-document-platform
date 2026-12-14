package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Task 0131 (owner 2026-11-29, decisions 2, 5 and 7): a value bound to its own label on the same row of a read page,
 * from the words' places, not the text order. OCR puts a label and its value in the text in any order (table cells,
 * a card's label column, two columns read across), and the label may have no separator ("DOB 01/02/1980") or be
 * misread ("pop" for a small "DOB"). A value bound this way, in a valid format, has the label evidence typed text has.
 * Task 0162: the ID-card layout guess is gone (owner D5). Offsets and places only: a value is never kept, logged or shown.
 */
public final class OcrLabelBinding {

    static final String DETECTOR_NAME = "ocr-label-binding";
    static final String DETECTOR_VERSION = "1";
    /** The label evidence of typed text (rule reader, value bound to its own label on the same line: 0.85-0.95). */
    public static final double LABEL_BOUND_CONFIDENCE = 0.90;

    /** Label words follow each other closely; a value starts within this share of the page width of its label. */
    private static final double LABEL_WORD_GAP = 0.04;
    private static final double MAX_VALUE_GAP = 0.25;
    /** The pieces of one value OCR split ("_535-" "78-1205") stand this close. */
    private static final double VALUE_PIECE_GAP = 0.015;
    private static final int MAX_VALUE_PIECES = 4;
    /** Things printed before a value that are not text: "|", ":", "—-", "7]", "a", "No.", "#". */
    private static final Set<String> TRAILERS = Set.of("no", "number", "num", "nr", "#", "");

    private static final Map<EntityType, List<List<String>>> LABELS = labels();
    private static final Set<String> NOT_BIRTH = Set.of("exp", "expires", "expiry", "expiration", "iss", "issued",
            "issue", "rev", "dd", "valid");

    private OcrLabelBinding() {
    }

    /** One read word with its place; {@code norm} lower case without surrounding marks. Offsets into the page text. */
    record Word(String raw, String norm, int start, int end, double left, double top, double width, double height,
                double confidence) {
        double right() {
            return left + width;
        }

        double centre() {
            return top + height / 2;
        }

        boolean hasDigit() {
            return raw.chars().anyMatch(Character::isDigit);
        }

        /** Offsets and place only: the word may be a value. */
        @Override
        public String toString() {
            return "Word[" + start + "-" + end + "]";
        }
    }

    /** The text read inside a box, its word count and their mean confidence. In memory only. */
    public record BoxText(String text, int words, double confidence) {
        @Override
        public String toString() {
            return "BoxText[words=" + words + "]";
        }
    }

    // ------------------------------------------------------------------------------------------------ the page's words

    static List<Word> words(PageText page) {
        List<Word> words = new ArrayList<>();
        if (page == null) return words;
        String text = page.text();
        for (TextSpan span : page.spans()) {
            if (span.startOffset() < 0 || span.endOffset() > text.length() || span.endOffset() <= span.startOffset()) {
                continue;
            }
            String raw = text.substring(span.startOffset(), span.endOffset()).strip();
            if (raw.isEmpty()) continue;
            words.add(new Word(raw, norm(raw), span.startOffset(), span.endOffset(), span.left(), span.top(),
                    span.width(), span.height(), span.confidence()));
        }
        // Task 0209: one reading per place (a page's own text added after OCR's reads its words again).
        return com.securedoc.platform.application.detection.ownlabel.OneReading.fold(words, Word::raw, Word::left,
                Word::top, Word::width, Word::height);
    }

    static String norm(String raw) {
        return raw.toLowerCase(Locale.ROOT).replaceAll("^[^a-z0-9#]+|[^a-z0-9#]+$", "");
    }

    /** On one visual row: they share most of the smaller height, or their centres are close. */
    static boolean sameRow(Word a, Word b) {
        // Task 0162 (D4): the one "same row" definition, shared with the own-label rule and the OCR row rebuild.
        return com.securedoc.platform.application.detection.ownlabel.PageRows.sameRow(a.top(), a.height(), b.top(),
                b.height());
    }

    private static List<Word> rowRightOf(List<Word> words, Word anchor, double from) {
        return words.stream().filter(w -> w != anchor && sameRow(anchor, w) && w.left() >= from - 0.002)
                .sorted(Comparator.comparingDouble(Word::left)).toList();
    }

    // ----------------------------------------------------------------------------------------------------- the labels

    /** A label of {@code type} found at {@code words}: its last word, or null. */
    private static Word labelAt(List<Word> words, Word first, EntityType type) {
        for (List<String> label : LABELS.getOrDefault(type, List.of())) {
            if (!label.get(0).equals(first.norm())) continue;
            Word last = first;
            boolean whole = true;
            for (int i = 1; i < label.size() && whole; i++) {
                Word next = nextOnRow(words, last);
                if (next != null && label.get(i).equals(next.norm())) last = next;
                else whole = false;
            }
            if (whole) return last;
        }
        return null;
    }

    private static Word nextOnRow(List<Word> words, Word after) {
        Word best = null;
        for (Word w : words) {
            if (w == after || !sameRow(after, w) || w.left() < after.right() - 0.002) continue;
            if (w.left() - after.right() > LABEL_WORD_GAP) continue;
            if (best == null || w.left() < best.left()) best = w;
        }
        return best;
    }

    /** The words of the value right of a label on its row, or empty: noise before it is skipped, text stops it. */
    private static List<Word> valueRightOf(List<Word> words, Word labelEnd) {
        List<Word> value = new ArrayList<>();
        double edge = labelEnd.right();
        for (Word w : rowRightOf(words, labelEnd, labelEnd.right())) {
            if (value.isEmpty()) {
                if (w.left() - edge > MAX_VALUE_GAP) break;
                if (!w.hasDigit()) {
                    if (TRAILERS.contains(w.norm()) || w.norm().length() <= 2) {
                        edge = w.right();
                        continue;
                    }
                    break;
                }
                value.add(w);
            } else {
                Word last = value.get(value.size() - 1);
                boolean piece = w.left() - last.right() <= VALUE_PIECE_GAP
                        && (w.hasDigit() || w.norm().isEmpty());
                if (!piece || value.size() == MAX_VALUE_PIECES) break;
                value.add(w);
            }
        }
        return value;
    }

    private static String joined(List<Word> value) {
        StringBuilder text = new StringBuilder();
        for (Word w : value) text.append(w.raw());
        return text.toString();
    }

    // ------------------------------------------------------------------------------------------- values with a label

    /**
     * The SSN, ITIN and date-of-birth values bound to their own label on this page, in a valid format, as located entities at
     * the label evidence; the date of birth of an ID card by its layout too. One entity per run of words that stand
     * together in the page text (OCR may put other words between the pieces of one value).
     */
    static List<DetectedEntity> find(PageText page, Set<EntityType> enabled, LocalDate today) {
        List<DetectedEntity> found = new ArrayList<>();
        List<Word> words = words(page);
        if (words.isEmpty()) return found;
        // Task 0188: an ITIN too (a 9xx value under an SSN or ITIN label; never an SSN), by the ITIN switch.
        for (EntityType type : List.of(EntityType.SSN, EntityType.ITIN, EntityType.DATE_OF_BIRTH)) {
            if (!enabled.contains(type)) continue;
            for (Word first : words) {
                Word labelEnd = labelAt(words, first, type);
                if (labelEnd == null) continue;
                List<Word> value = valueRightOf(words, labelEnd);
                // A stray mark OCR read as a digit before the value ("7] 735-99-1014") is not part of it.
                while (value.size() > 1 && value.get(0).raw().replaceAll("\\D", "").length() <= 2
                        && ValueShapes.of(type, joined(value.subList(1, value.size())), today) == ValueShapes.Shape.VALID) {
                    value = value.subList(1, value.size());
                }
                if (value.isEmpty() || ValueShapes.of(type, joined(value), today) != ValueShapes.Shape.VALID) continue;
                addRuns(found, page, type, value);
            }
        }
        // Task 0162 (owner D5): the ID-card layout guess (the one plausible birth date on a card is its date of birth) is
        // gone; a card's field code is its label ("3 DOB"), read by the own-label rule.
        return found;
    }

    /** True when a value of {@code type} bound to its own label covers part of {@code start}-{@code end}. */
    static boolean bound(List<DetectedEntity> bound, EntityType type, int start, int end) {
        return bound.stream().anyMatch(e -> e.entityType().equals(type.name()) && e.startOffset() < end
                && start < e.endOffset());
    }

    private static void addRuns(List<DetectedEntity> found, PageText page, EntityType type, List<Word> value) {
        List<Word> byText = value.stream().sorted(Comparator.comparingInt(Word::start)).toList();
        int start = -1;
        int end = -1;
        for (Word w : byText) {
            int wordStart = w.start() + leadingMarks(page.text(), w.start(), w.end());
            if (start >= 0 && page.text().substring(end, w.start()).strip().isEmpty()) {
                end = w.end();
                continue;
            }
            if (start >= 0) add(found, page, type, start, end);
            start = wordStart;
            end = w.end();
        }
        if (start >= 0) add(found, page, type, start, end);
    }

    private static int leadingMarks(String text, int start, int end) {
        int i = start;
        while (i < end - 1 && !Character.isLetterOrDigit(text.charAt(i))) i++;
        return i - start;
    }

    private static void add(List<DetectedEntity> found, PageText page, EntityType type, int start, int end) {
        boolean known = found.stream().anyMatch(e -> e.entityType().equals(type.name()) && e.startOffset() < end
                && start < e.endOffset());
        if (!known) {
            found.add(new DetectedEntity(type.name(), page.pageNumber(), start, end, LABEL_BOUND_CONFIDENCE,
                    DETECTOR_NAME, DETECTOR_VERSION));
        }
    }

    // ------------------------------------------------------------------------------------- what stands inside a box

    /** The words whose centre lies inside {@code box}, in reading order, joined; no words: empty text. */
    public static BoxText textIn(PageText page, BoundingBox box) {
        List<Word> inside = new ArrayList<>();
        for (Word w : words(page)) {
            double cx = w.left() + w.width() / 2;
            double cy = w.centre();
            if (cx >= box.left() && cx <= box.left() + box.width() && cy >= box.top() && cy <= box.top() + box.height()) {
                inside.add(w);
            }
        }
        inside.sort(Comparator.comparingDouble(Word::centre).thenComparingDouble(Word::left));
        StringBuilder text = new StringBuilder();
        double confidence = 0;
        Word last = null;
        for (Word w : inside) {
            if (last != null && (!sameRow(last, w) || w.left() - last.right() > VALUE_PIECE_GAP)) text.append(' ');
            text.append(w.raw());
            confidence += w.confidence();
            last = w;
        }
        return new BoxText(text.toString(), inside.size(), inside.isEmpty() ? 0 : confidence / inside.size());
    }

    /**
     * Task 0235 (4): the whole row {@code box} stands on: every word on a row with a word the box touches (its centre
     * within the box's height, any part across its width), left to right. {@link #textIn} takes only words whose
     * centre is in the box, so a box over part of a machine-readable line, which OCR reads as one long word, holds none.
     */
    static String rowThrough(PageText page, BoundingBox box) {
        List<Word> all = words(page);
        List<Word> touched = new ArrayList<>();
        for (Word w : all) {
            double cy = w.centre();
            if (cy >= box.top() && cy <= box.top() + box.height() && w.right() >= box.left()
                    && w.left() <= box.left() + box.width()) {
                touched.add(w);
            }
        }
        if (touched.isEmpty()) return "";
        List<Word> row = new ArrayList<>();
        for (Word w : all) {
            if (touched.stream().anyMatch(t -> sameRow(t, w))) row.add(w);
        }
        row.sort(Comparator.comparingDouble(Word::left));
        StringBuilder text = new StringBuilder();
        for (Word w : row) {
            if (!text.isEmpty()) text.append(' ');
            text.append(w.raw());
        }
        return text.toString();
    }

    /**
     * Task 0195: the words inside {@code box} in reading order: row by row from the top, left to right in a row. (On a
     * sloping row {@link #textIn} orders by each word's centre and can put a row's words out of order.)
     */
    static List<Word> inReadingOrder(PageText page, BoundingBox box) {
        List<Word> inside = new ArrayList<>();
        for (Word w : words(page)) {
            double cx = w.left() + w.width() / 2;
            double cy = w.centre();
            if (cx >= box.left() && cx <= box.left() + box.width() && cy >= box.top() && cy <= box.top() + box.height()) {
                inside.add(w);
            }
        }
        inside.sort(Comparator.comparingDouble(Word::centre));
        List<List<Word>> rows = new ArrayList<>();
        for (Word w : inside) {
            List<Word> row = rows.stream().filter(r -> sameRow(r.get(0), w)).findFirst().orElse(null);
            if (row == null) {
                row = new ArrayList<>();
                rows.add(row);
            }
            row.add(w);
        }
        List<Word> ordered = new ArrayList<>();
        for (List<Word> row : rows) {
            row.sort(Comparator.comparingDouble(Word::left));
            ordered.addAll(row);
        }
        return ordered;
    }

    /**
     * Task 0195: the value read inside {@code box}: its words that hold a digit, in reading order, joined. A label in the
     * box ("DL", "Employee's social security number") is left out. Empty: no such word.
     */
    static String valueIn(PageText page, BoundingBox box) {
        StringBuilder value = new StringBuilder();
        for (Word w : inReadingOrder(page, box)) {
            if (w.hasDigit()) value.append(value.isEmpty() ? "" : " ").append(w.raw());
        }
        return value.toString();
    }

    /**
     * A covered box takes in the whole of each value word it was decided on: the words with a digit whose centre lies in
     * {@code box} (as {@link #textIn} counts them). The box only grows: a model's box half a row off its value (v6-16's
     * credit score, benchmark 4 Dec) otherwise covers part of the characters and leaves the value readable. No such word:
     * the box as given.
     */
    static BoundingBox withValueWords(PageText page, BoundingBox box) {
        if (page == null || box == null) return box;
        double left = box.left(), top = box.top();
        double right = box.left() + box.width(), bottom = box.top() + box.height();
        for (Word w : inReadingOrder(page, box)) {
            if (!w.hasDigit()) continue;
            left = Math.min(left, w.left());
            top = Math.min(top, w.top());
            right = Math.max(right, w.right());
            bottom = Math.max(bottom, w.top() + w.height());
        }
        if (left == box.left() && top == box.top() && right == box.left() + box.width()
                && bottom == box.top() + box.height()) {
            return box;
        }
        return BoundingBox.of(left, top, right - left, bottom - top);
    }

    /**
     * Task 0200: label words that name a date of another kind than birth (a card's or an ID card's "Exp.", "ISS", "DD",
     * "Valid"): any of their words, normalised, is one of {@link #NOT_BIRTH}. Null or blank: false.
     */
    static boolean namesAnotherDate(String labelWords) {
        if (labelWords == null || labelWords.isBlank()) return false;
        for (String raw : labelWords.trim().split("\\s+")) {
            if (NOT_BIRTH.contains(norm(raw))) return true;
            // An ID card's field code glued to its name ("4aISS", "5DD"): the letters after the code.
            String letters = raw.replaceFirst("^\\d{1,2}[a-z]?", "");
            if (!letters.equals(raw) && NOT_BIRTH.contains(norm(letters))) return true;
        }
        return false;
    }

    /** Task 0147 (D13): an expiry or issue word ("EXP", "Expires", "Issued", "Valid") just left of the box on its row. */
    static boolean otherDateLabelLeftOf(PageText page, BoundingBox box) {
        Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
        return words(page).stream().anyMatch(w -> sameRow(w, probe) && w.right() <= box.left() + 0.002
                && box.left() - w.right() <= 0.15 && NOT_BIRTH.contains(w.norm()));
    }

    /**
     * Task 0204 (R3, v6d-12 W-2 box 15): the words "State ID" stand on the box's row, ending left of the box's middle and
     * at most 0.15 of the page left of it: the employer's state ID number's own label (box 15 of a W-2).
     */
    static boolean stateIdLabelLeftOf(PageText page, BoundingBox box) {
        Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
        List<Word> row = words(page).stream().filter(w -> sameRow(w, probe))
                .sorted(Comparator.comparingDouble(Word::left)).toList();
        for (int i = 1; i < row.size(); i++) {
            Word id = row.get(i);
            if (!"state".equals(row.get(i - 1).norm()) || !"id".equals(id.norm())) continue;
            if (id.right() <= box.left() + box.width() / 2 && box.left() - id.right() <= 0.15) return true;
        }
        return false;
    }

    /** Task 0221: how far left of a box its row's label words may start, as a share of the page width. */
    static final double ROW_LABEL_REACH = 0.30;

    /**
     * Task 0221: the words on {@code box}'s row ending left of it and starting at most {@link #ROW_LABEL_REACH} left of
     * it, after the last word with a digit (a value ends the label), in reading order; "" when there are none.
     */
    public static String rowLabelLeftOf(PageText page, BoundingBox box) {
        Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
        List<Word> left = words(page).stream().filter(w -> sameRow(w, probe) && w.right() <= box.left() + 0.002
                && box.left() - w.left() <= ROW_LABEL_REACH).sorted(Comparator.comparingDouble(Word::left)).toList();
        int from = 0;
        for (int i = 0; i < left.size(); i++) if (left.get(i).hasDigit()) from = i + 1;
        StringBuilder label = new StringBuilder();
        for (Word w : left.subList(from, left.size())) label.append(label.isEmpty() ? "" : " ").append(w.raw());
        return label.toString();
    }

    /**
     * Task 0365 (a) (B's bar, v6d-05): the field numbers an ID card gives a date that is no birth date, as the card
     * standard numbers them: 4a the issue date, 4b the expiry date (3 is the birth date).
     */
    private static final Set<String> OTHER_DATE_FIELD_CODES = Set.of("4a", "4b");

    /**
     * Task 0365 (a): the last field number left of {@code box} on its row, at most {@link #ROW_LABEL_REACH} away, is an
     * issue or expiry date's ({@link #OTHER_DATE_FIELD_CODES}): the card names the date, even when OCR did not read its
     * name ("4a" with "ISS" missed).
     */
    public static boolean otherDateFieldCodeLeftOf(PageText page, BoundingBox box) {
        if (page == null || box == null) return false;
        Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
        return words(page).stream().filter(w -> sameRow(w, probe) && w.right() <= box.left() + 0.002
                        && box.left() - w.left() <= ROW_LABEL_REACH && FIELD_CODE.matcher(w.norm()).matches())
                .max(Comparator.comparingDouble(Word::left))
                .map(w -> OTHER_DATE_FIELD_CODES.contains(w.norm())).orElse(false);
    }

    /**
     * True when a label of {@code type} stands left of {@code box} on its row with nothing but noise between: the
     * box's value is in its own labelled field.
     */
    static boolean labelLeftOf(PageText page, EntityType type, BoundingBox box) {
        List<Word> words = words(page);
        Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
        for (Word first : words) {
            if (!sameRow(first, probe) || first.left() >= box.left()) continue;
            Word labelEnd = labelAt(words, first, type);
            if (labelEnd == null || labelEnd.right() > box.left() + box.width() * 0.25) continue;
            if (box.left() - labelEnd.right() > MAX_VALUE_GAP) continue;
            boolean textBetween = words.stream().anyMatch(w -> sameRow(w, probe) && w.left() >= labelEnd.right() - 0.002
                    && w.right() <= box.left() + 0.002 && !w.hasDigit() && !TRAILERS.contains(w.norm())
                    && w.norm().length() > 2);
            if (!textBetween) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------- task 0205: a label beside its covered value

    /** Task 0205 (R1): a word narrower or lower than this share of the page is a speck, not a read character. */
    static final double SPECK = 0.002;
    /** Task 0205 (R2): the most space between a label's box and the cover of its value on the same row. */
    static final double COVER_BESIDE = 0.05;
    /** An ID card's field number ("3", "4d", "15"). */
    private static final Pattern FIELD_CODE = Pattern.compile("\\d{1,2}[a-z]?");

    /**
     * Task 0260 (P3 (b), design chat 6 Dec 04:42; v6e-05's upgrade page, "Social Security No. on file, last 4 digits:"):
     * words of a label's phrase that hold no value, for R2 ({@link #whyNotBesideACover}): the number word after its name,
     * "on file", and the last-four phrase, its count included ("last 4 digits", read glued as "last4").
     */
    private static final Set<String> LABEL_PHRASE_WORDS = Set.of("no", "number", "num", "nbr", "#", "on", "file",
            "last", "digits", "digit", "four");
    private static final Pattern LAST_COUNT = Pattern.compile("last[1-9]");
    private static final Pattern COUNT = Pattern.compile("[1-9]");
    /** A field number glued to the name of the next field ("9class", "4ddln"). */
    private static final Pattern FIELD_CODE_GLUED = Pattern.compile("\\d{1,2}([a-z]?)([a-z]+)");
    private static final Pattern FIELD_CODE_AND_NAME = Pattern.compile("\\d{1,2}[a-z]?[a-z]{2,}");

    private static List<Word> inBox(List<Word> words, BoundingBox box) {
        List<Word> inside = new ArrayList<>();
        for (Word w : words) {
            double cx = w.left() + w.width() / 2;
            double cy = w.centre();
            if (cx >= box.left() && cx <= box.left() + box.width() && cy >= box.top() && cy <= box.top() + box.height()) {
                inside.add(w);
            }
        }
        return inside;
    }

    /**
     * Task 0205 (R1): what OCR reads on a cover (a black bar read as a garbled word, confidence 0) or a speck of a few
     * pixels is no readable character: most of the word's area inside one of {@code covers}, or the word narrower or
     * lower than {@link #SPECK}.
     */
    static boolean coveredOrSpeck(Word w, List<BoundingBox> covers) {
        if (w.width() < SPECK || w.height() < SPECK) return true;
        double area = w.width() * w.height();
        for (BoundingBox c : covers) {
            double x = Math.min(c.left() + c.width(), w.right()) - Math.max(c.left(), w.left());
            double y = Math.min(c.top() + c.height(), w.top() + w.height()) - Math.max(c.top(), w.top());
            if (x > 0 && y > 0 && x * y > area / 2) return true;
        }
        return false;
    }

    /**
     * Task 0205 (R1): a word with a digit inside {@code box} (its centre inside) that is a readable character: not
     * lying mostly on one of {@code covers} and not a speck. Any other word with a digit counts.
     */
    public static boolean readableDigitIn(PageText page, BoundingBox box, List<BoundingBox> covers) {
        return inBox(words(page), box).stream().anyMatch(w -> w.hasDigit() && !coveredOrSpeck(w, covers));
    }

    /** Task 0205 (R4): the digits in the words inside {@code box}. */
    public static int digitsIn(PageText page, BoundingBox box) {
        return (int) textIn(page, box).text().chars().filter(Character::isDigit).count();
    }

    /**
     * Task 0205 (R2, design chat 09:36): the box holds only a label of {@code type} (its words, and a field number such
     * as "3" or "4d"), a cover from {@code covers} starts right beside it on its row, and the row to the right up to the
     * next label holds no readable digit outside a cover: the box is the label of that covered value. A box with no
     * label of the kind, with any other word, without a cover beside it, or with a readable digit on the row: false.
     */
    public static boolean onlyOwnLabelBesideACover(PageText page, EntityType type, BoundingBox box,
                                                   List<BoundingBox> covers) {
        return whyNotBesideACover(page, type, box, covers) == null;
    }

    /**
     * Task 0210: why {@link #onlyOwnLabelBesideACover} says no, as a code for the debug trace ({@code NO_LABEL},
     * {@code OTHER_WORD}, {@code NO_COVER_BESIDE}, {@code DIGIT_ON_ROW}); null when it says yes. Never a value.
     */
    public static String whyNotBesideACover(PageText page, EntityType type, BoundingBox box, List<BoundingBox> covers) {
        List<Word> words = words(page);
        List<Word> inside = inBox(words, box);
        Set<String> tokens = new java.util.HashSet<>();
        LABELS.getOrDefault(type, List.of()).forEach(tokens::addAll);
        // Task 0210: in reading order (row by row, left to right in a row), so a field number stands before its name
        // even where the name's centre sits a hair higher (v6b-06: "4d DLN" read as "DLN 4d").
        List<Word> read = inReadingOrder(page, box).stream().filter(w -> !coveredOrSpeck(w, covers)).toList();
        boolean label = false;
        for (int i = 0; i < read.size(); i++) {
            Word w = read.get(i);
            if (labelAt(words, w, type) != null || gluedToItsLabel(w.norm(), tokens)) {
                label = true;
            } else if (tokens.contains(w.norm())) {
                continue;
            } else if (LABEL_PHRASE_WORDS.contains(w.norm()) || LAST_COUNT.matcher(w.norm()).matches()
                    || (COUNT.matcher(w.norm()).matches() && i > 0 && "last".equals(read.get(i - 1).norm()))) {
                continue; // Task 0260 (P3 (b)): "No.", "on file", "last 4 digits": the label's phrase, no value
            } else if (FIELD_CODE.matcher(w.norm()).matches() && i + 1 < read.size()
                    && (tokens.contains(read.get(i + 1).norm()) || labelAt(words, read.get(i + 1), type) != null)) {
                continue; // the field's number, right before its name
            } else {
                return "OTHER_WORD";
            }
        }
        if (!label) return "NO_LABEL";
        double right = box.left() + box.width();
        BoundingBox cover = coverBeside(box, covers);
        if (cover == null) return "NO_COVER_BESIDE";
        double coverEnd = cover.left() + cover.width();
        Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
        List<Word> row = words.stream().filter(w -> !inside.contains(w) && sameRow(w, probe)
                && w.left() >= right - 0.002).sorted(Comparator.comparingDouble(Word::left)).toList();
        for (int i = 0; i < row.size(); i++) {
            Word w = row.get(i);
            if (coveredOrSpeck(w, covers)) continue;
            boolean letters = w.norm().chars().anyMatch(Character::isLetter);
            if (!w.hasDigit()) {
                if (letters && w.left() >= coverEnd - 0.002) return null; // the next label
                continue;
            }
            // The next field's number with its name ("9 CLASS", "9CLASS") is the next label too.
            if (FIELD_CODE_AND_NAME.matcher(w.norm()).matches()) return null;
            if (FIELD_CODE.matcher(w.norm()).matches() && i + 1 < row.size() && !row.get(i + 1).hasDigit()
                    && row.get(i + 1).norm().chars().anyMatch(Character::isLetter)) {
                return null;
            }
            return "DIGIT_ON_ROW";
        }
        return null;
    }

    /**
     * Task 0344: the first of {@code type}'s own label phrases that stands in {@code text} as whole words in order
     * ("6011 ... (Credit Card #)" holds "credit card"); null when none does. Brackets, colons and commas split words.
     */
    public static String ownLabelIn(EntityType type, String text) {
        if (text == null || text.isBlank()) return null;
        List<String> words = new java.util.ArrayList<>();
        for (String raw : text.trim().split("[\\s()\\[\\]:,]+")) {
            String n = norm(raw);
            if (!n.isEmpty()) words.add(n);
        }
        for (List<String> phrase : LABELS.getOrDefault(type, List.of())) {
            for (int i = 0; i + phrase.size() <= words.size(); i++) {
                if (words.subList(i, i + phrase.size()).equals(phrase)) return String.join(" ", phrase);
            }
        }
        return null;
    }

    /**
     * Task 0212, shared by 0242: the model's label words name {@code type}'s own label: each word is one of its label
     * words (or glued to one) or an ID card's field code, and at least one is a label word ("3 DOB", "D.O.B.").
     */
    public static boolean namesOwnLabel(EntityType type, String modelLabel) {
        if (modelLabel == null || modelLabel.isBlank()) return false;
        Set<String> tokens = new java.util.HashSet<>();
        LABELS.getOrDefault(type, List.of()).forEach(tokens::addAll);
        boolean named = false;
        for (String raw : modelLabel.trim().split("\\s+")) {
            String n = norm(raw);
            if (n.isEmpty()) continue;
            if (tokens.contains(n) || gluedToItsLabel(n, tokens)) named = true;
            else if (!FIELD_CODE.matcher(n).matches()) return false;
        }
        return named;
    }

    /**
     * Task 0242: a word whose centre lies in {@code box} holds a digit and is no ID card's field code ("1", "4d"): what
     * may be a value there.
     */
    public static boolean digitBesideFieldCodesIn(PageText page, BoundingBox box) {
        return digitBesideFieldCodesIn(page, box, null);
    }

    /**
     * As {@link #digitBesideFieldCodesIn(PageText, BoundingBox)}. Task 0254 (P7, design chat 6 Dec 07:40; v6d-19): with
     * {@code type}, a word that is an ID card's field code glued to that kind's <b>own</b> label, as OCR reads a card's
     * small caption ("3D0B": "3" and "DOB" read "d0b"; "4dDLN"), is that label, not a value's digit. Another kind's label
     * glued to a code, or any other digit: still a digit.
     */
    public static boolean digitBesideFieldCodesIn(PageText page, BoundingBox box, EntityType type) {
        Set<String> tokens = new java.util.HashSet<>();
        if (type != null) LABELS.getOrDefault(type, List.of()).forEach(tokens::addAll);
        for (Word w : words(page)) {
            double cx = w.left() + w.width() / 2;
            double cy = w.top() + w.height() / 2;
            boolean inside = cx >= box.left() && cx <= box.left() + box.width() && cy >= box.top()
                    && cy <= box.top() + box.height();
            if (!inside || !w.hasDigit() || FIELD_CODE.matcher(w.norm()).matches()) continue;
            if (!tokens.isEmpty() && gluedToItsLabel(w.norm(), tokens)) continue;
            return true;
        }
        return false;
    }

    /**
     * Task 0212 (R7, design chat 14:57): an item without characters whose box sits one row off its own label. True
     * only when all hold: no word touching {@code box} has a digit; the model's own label words ({@code modelLabel})
     * name {@code type} (its label words and field numbers only, at least one label word); a label of {@code type} on
     * the page lies one row above or below the box (its gap to the box at most the box's height) and starts inside the
     * box's left half (left-aligned, the box already carrying its margin); that label passes R2
     * ({@link #whyNotBesideACover}: a cover beside it, no readable digit on its row); and the box's own row holds no
     * readable digit outside a cover from the label's left edge to that cover's right edge. Anything else: false (held).
     */
    public static boolean labelOneRowOff(PageText page, EntityType type, BoundingBox box, String modelLabel,
                                         List<BoundingBox> covers) {
        if (!namesOwnLabel(type, modelLabel)) return false;
        Set<String> tokens = new java.util.HashSet<>();
        LABELS.getOrDefault(type, List.of()).forEach(tokens::addAll);
        List<Word> words = words(page);
        double right = box.left() + box.width();
        double bottom = box.top() + box.height();
        for (Word w : words) {
            boolean touches = w.left() < right && w.right() > box.left() && w.top() < bottom
                    && w.top() + w.height() > box.top();
            if (touches && w.hasDigit()) return false;
        }
        for (Word first : words) {
            Word last = labelAt(words, first, type);
            if (last == null && gluedToItsLabel(first.norm(), tokens)) last = first;
            if (last == null) continue;
            // The field's number right before its name, on its row, belongs to the label.
            Word start = first;
            for (Word w : words) {
                if (w != first && FIELD_CODE.matcher(w.norm()).matches() && sameRow(w, first) && w.right() <= first.left()
                        && first.left() - w.right() <= 0.02) {
                    start = w;
                }
            }
            double top = Math.min(start.top(), last.top());
            double labelBottom = Math.max(start.top() + start.height(), last.top() + last.height());
            double gap = labelBottom <= box.top() ? box.top() - labelBottom
                    : top >= bottom ? top - bottom : -1;
            if (gap < 0 || gap > box.height()) continue;
            if (start.left() < box.left() || start.left() > box.left() + box.width() / 2) continue;
            BoundingBox label = BoundingBox.of(start.left(), top, last.right() - start.left(), labelBottom - top);
            label = VisionFindings.widened(label);
            if (whyNotBesideACover(page, type, label, covers) != null) continue;
            BoundingBox cover = coverBeside(label, covers);
            if (cover == null) continue;
            double coverEnd = cover.left() + cover.width();
            Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
            double from = start.left();
            boolean digit = words.stream().anyMatch(w -> sameRow(w, probe) && w.right() > from - 0.002
                    && w.left() < coverEnd && w.hasDigit() && !coveredOrSpeck(w, covers));
            if (!digit) return true;
        }
        return false;
    }

    /** The first cover from {@code covers} starting beside {@code box} on its row (R2's test), or null. */
    private static BoundingBox coverBeside(BoundingBox box, List<BoundingBox> covers) {
        double right = box.left() + box.width();
        return covers.stream()
                .filter(c -> c.left() >= box.left() + box.width() / 2 && c.left() - right <= COVER_BESIDE
                        && Math.min(c.top() + c.height(), box.top() + box.height()) - Math.max(c.top(), box.top())
                        >= box.height() / 2)
                .min(Comparator.comparingDouble(BoundingBox::left)).orElse(null);
    }

    /**
     * A field number glued to one of the kind's label words ("4ddln", "3dob"); task 0210: also where the label word is
     * one of its OCR readings with a digit ("3d0b": "d0b" is a reading of "DOB" the label table already knows).
     */
    private static boolean gluedToItsLabel(String norm, Set<String> tokens) {
        java.util.regex.Matcher m = FIELD_CODE_GLUED.matcher(norm);
        if (m.matches() && (tokens.contains(m.group(2)) || tokens.contains(m.group(1) + m.group(2)))) return true;
        // The field number (one or two digits, with or without its letter) cut off, the rest one of the label words.
        for (int digits = 1; digits <= 2 && digits < norm.length() && Character.isDigit(norm.charAt(digits - 1));
             digits++) {
            String rest = norm.substring(digits);
            if (tokens.contains(rest)) return true;
            if (rest.length() > 1 && Character.isLetter(rest.charAt(0)) && tokens.contains(rest.substring(1))) return true;
        }
        return false;
    }

    private static Map<EntityType, List<List<String>>> labels() {
        Map<EntityType, List<List<String>>> labels = new EnumMap<>(EntityType.class);
        labels.put(EntityType.SSN, List.of(List.of("ssn"), List.of("s.s.n"), List.of("social", "security"),
                List.of("soc", "sec"), List.of("ss#")));
        // "pop", "d0b", "do8": how OCR reads a small, bold "DOB" on a card.
        labels.put(EntityType.DATE_OF_BIRTH, List.of(List.of("dob"), List.of("d.o.b"), List.of("pop"), List.of("d0b"),
                List.of("do8"), List.of("date", "of", "birth"), List.of("dateof", "birth"), List.of("date", "ofbirth"),
                List.of("birth", "date"), List.of("birthdate"), List.of("born")));
        labels.put(EntityType.CREDIT_CARD_NUMBER, List.of(List.of("card", "number"), List.of("card", "no"),
                List.of("credit", "card"), List.of("card", "#"), List.of("cc#")));
        labels.put(EntityType.BANK_ROUTING_NUMBER, List.of(List.of("routing"), List.of("aba"), List.of("rtn"),
                List.of("transit")));
        labels.put(EntityType.BANK_ACCOUNT_NUMBER, List.of(List.of("account"), List.of("acct"), List.of("a/c")));
        labels.put(EntityType.CREDIT_SCORE, List.of(List.of("credit", "score"), List.of("fico"), List.of("score")));
        // "pl": how OCR reads a small, bold "DL" on a card.
        labels.put(EntityType.DRIVERS_LICENSE_NUMBER, List.of(List.of("dl"), List.of("pl"), List.of("d1"),
                List.of("dln"), List.of("lic"), List.of("license"), List.of("licence"), List.of("lic#")));
        labels.put(EntityType.PASSPORT_NUMBER, List.of(List.of("passport")));
        // Task 0188 (owner 3 Dec 15:25): a 9xx value is an ITIN whatever its label, an SSN label included.
        List<List<String>> itin = new java.util.ArrayList<>(labels.get(EntityType.SSN));
        itin.addAll(List.of(List.of("itin"), List.of("individual", "taxpayer")));
        labels.put(EntityType.ITIN, List.copyOf(itin));
        return labels;
    }

    // ------------------------------------------------------------------- task 0240: a passport number by its label

    /** Task 0240: the words a passport label may hold besides "passport": a number word or mark. */
    private static final Set<String> PASSPORT_FILLERS = Set.of("", "no", "number", "num", "nr", "#");
    /** Task 0240: words that make a row a licence's: its own label words and a driver's. */
    private static final Set<String> LICENCE_WORDS = licenceWords();

    private static Set<String> licenceWords() {
        Set<String> words = new java.util.HashSet<>();
        LABELS.get(EntityType.DRIVERS_LICENSE_NUMBER).forEach(words::addAll);
        words.addAll(List.of("driver", "drivers", "driver's", "operator", "licencia"));
        return Set.copyOf(words);
    }

    /**
     * Task 0240: the label words name a passport and nothing else: one word within one letter of "passport" (OCR's
     * "Aassport"), the others only number words or marks ("No.", "Number", "#", or a two-letter word one letter off
     * "no": OCR's "Ao."). Any other word (a licence's, an ID's, a card's): false.
     */
    static boolean namesOnlyAPassport(String labelWords) {
        if (labelWords == null || labelWords.isBlank()) return false;
        boolean named = false;
        for (String raw : labelWords.trim().split("\\s+")) {
            String n = norm(raw).replaceAll("#+$", "");
            if (PASSPORT_FILLERS.contains(n) || (n.length() == 2 && oneLetterOff(n, "no"))) continue;
            if (n.equals("passport") || oneLetterOff(n, "passport")) named = true;
            else return false;
        }
        return named;
    }

    /** Task 0240: one letter changed, added or left out. */
    static boolean oneLetterOff(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1 || a.equals(b)) return false;
        int i = 0;
        while (i < a.length() && i < b.length() && a.charAt(i) == b.charAt(i)) i++;
        if (a.length() == b.length()) return a.substring(i + 1).equals(b.substring(i + 1));
        String longer = a.length() > b.length() ? a : b;
        String shorter = longer == a ? b : a;
        return longer.substring(i + 1).equals(shorter.substring(i));
    }

    /**
     * Task 0240: the page's own label for {@code box} names a passport only ({@link #namesOnlyAPassport}), and no licence
     * word stands on the box's row or the label's row. The label is the words left of the box on its row
     * ({@link #rowLabelLeftOf}) when they hold a word of two letters or more, else the row directly above it,
     * left-aligned ({@link #labelAbove}). No label: false.
     */
    static boolean passportLabelFor(PageText page, BoundingBox box) {
        List<Word> words = words(page);
        Word probe = new Word("", "", -1, -1, box.left(), box.top(), box.width(), box.height(), 0);
        String left = rowLabelLeftOf(page, box);
        List<Word> labelRow;
        String label;
        if (java.util.Arrays.stream(left.split("\\s+")).anyMatch(w -> norm(w).replaceAll("[^a-z]", "").length() >= 2)) {
            label = left;
            labelRow = List.of(probe);
        } else {
            List<Word> above = labelAbove(words, box);
            if (above.isEmpty()) return false;
            label = above.stream().map(Word::raw).collect(java.util.stream.Collectors.joining(" "));
            labelRow = List.of(probe, above.get(0));
        }
        if (!namesOnlyAPassport(label)) return false;
        for (Word w : words) {
            if (labelRow.stream().anyMatch(r -> sameRow(r, w)) && LICENCE_WORDS.contains(w.norm())) return false;
        }
        return true;
    }

    /**
     * Task 0240: the words of the row directly above {@code box} that start between a little left of it and its middle,
     * then the rest of that row up to the box's right edge, left to right: a label printed over its value. The row is the
     * nearest one whose word centres lie above the box, at most one row's height above it. None: empty.
     */
    static List<Word> labelAbove(List<Word> words, BoundingBox box) {
        Word nearest = null;
        for (Word w : words) {
            double bottom = w.top() + w.height();
            if (w.centre() >= box.top() || box.top() - bottom > Math.max(box.height(), w.height())) continue;
            if (w.left() < box.left() - 0.03 || w.left() > box.left() + box.width() / 2) continue;
            if (nearest == null || bottom > nearest.top() + nearest.height()) nearest = w;
        }
        if (nearest == null) return List.of();
        Word row = nearest;
        return words.stream().filter(w -> sameRow(row, w) && w.left() >= box.left() - 0.03
                        && w.left() <= box.left() + box.width())
                .sorted(Comparator.comparingDouble(Word::left)).toList();
    }

    // ---- Task 0265 (design chat 6 Dec 18:42 (1), 19:12; v7x 739905100172 p1, D2 v7x 739905100430 p1) ----------------

    /** A word read at least this sure may be cut off a held box as another value; a label word at any confidence. */
    static final double CUT_CONFIDENCE = 0.8;
    /** A word sharing a run of this many characters with the item's own (look-alikes folded) may be the value. */
    static final int SHARED_RUN = 3;

    /**
     * Task 0265: a held vision item's box, cut back so that it does not reach words that are not its value. Only the
     * left and right edges move; its height stays. The words on the box's rows that reach into it are taken from each
     * edge inward, and the edge moves past each one while it is either
     * <ul>
     *   <li>a label word of {@code type} ({@link #LABELS}, or a field number right before one), or</li>
     *   <li>only when the item's own characters hold a digit: a word read at least {@link #CUT_CONFIDENCE} sure that
     *       shares no run of {@link #SHARED_RUN} characters with them (another value, such as a loan number).</li>
     * </ul>
     * It stops at the first other word, and never cuts into it. With a placeholder or no characters (XXXX, empty),
     * only label words are cut, since what the value is can't be told. Words without a letter or digit (a scribble)
     * are never cut. When every word would go, or the box would be left with no width, the box is returned unchanged
     * (fail closed: never smaller than the value).
     */
    public static BoundingBox heldBoxCut(PageText page, EntityType type, BoundingBox box, String itemText) {
        if (page == null || box == null) return box;
        double boxRight = box.left() + box.width();
        double boxBottom = box.top() + box.height();
        List<Word> row = words(page).stream()
                .filter(w -> w.centre() >= box.top() && w.centre() <= boxBottom)
                .filter(w -> w.right() > box.left() && w.left() < boxRight)
                .sorted(Comparator.comparingDouble(Word::left)).toList();
        if (row.isEmpty()) return box;
        Set<String> tokens = new java.util.HashSet<>();
        LABELS.getOrDefault(type, List.of()).forEach(tokens::addAll);
        String own = folded(itemText);
        boolean real = itemText != null && itemText.chars().anyMatch(Character::isDigit);
        int first = 0;
        int last = row.size() - 1;
        double left = box.left();
        double right = boxRight;
        while (first <= last && notTheValue(row, first, tokens, own, real)) {
            left = Math.max(left, row.get(first).right());
            first++;
        }
        while (last >= first && notTheValue(row, last, tokens, own, real)) {
            right = Math.min(right, row.get(last).left());
            last--;
        }
        if (first > last) return box;
        left = Math.min(left, row.get(first).left());
        right = Math.max(right, row.get(last).right());
        if (right - left <= 0 || (left <= box.left() && right >= boxRight)) return box;
        return BoundingBox.of(left, box.top(), right - left, box.height());
    }

    private static boolean notTheValue(List<Word> row, int i, Set<String> tokens, String own, boolean real) {
        Word w = row.get(i);
        if (tokens.contains(w.norm())) return true;
        if (FIELD_CODE.matcher(w.norm()).matches() && i + 1 < row.size() && tokens.contains(row.get(i + 1).norm())) {
            return true;
        }
        if (!real || w.confidence() < CUT_CONFIDENCE) return false;
        String mine = folded(w.raw());
        if (mine.isEmpty()) return false;
        for (int a = 0; a + SHARED_RUN <= mine.length(); a++) {
            if (own.contains(mine.substring(a, a + SHARED_RUN))) return false;
        }
        return mine.length() >= SHARED_RUN || !own.contains(mine);
    }

    /** Letters and digits, upper case, with look-alikes folded (O 0, I L 1, S 5, B 8, Z 2): a misread value stays itself. */
    private static String folded(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder();
        for (char c : text.toUpperCase(Locale.ROOT).toCharArray()) {
            if (!Character.isLetterOrDigit(c)) continue;
            out.append(switch (c) {
                case 'O' -> '0';
                case 'I', 'L' -> '1';
                case 'S' -> '5';
                case 'B' -> '8';
                case 'Z' -> '2';
                default -> c;
            });
        }
        return out.toString();
    }
}
