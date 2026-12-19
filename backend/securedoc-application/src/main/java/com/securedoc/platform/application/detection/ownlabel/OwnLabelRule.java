package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.decide.shapes.CardCheck;
import com.securedoc.platform.application.detection.ownlabel.KindLabels.Phrase;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0162 (owner decisions D1, D3, D4; principle of 1 Dec 12:59): the one rule every reader uses to decide a
 * candidate value. A finding comes only from a value's own label and its own shape:
 * <ul>
 *   <li>own label and a valid shape: covered without a person;</li>
 *   <li>only one of the two: a person decides, told which half failed ({@link ReasonCode});</li>
 *   <li>neither: no finding.</li>
 * </ul>
 * A strong shape (an issuable 3-2-4 SSN, a card with a check digit and an issuer prefix, an ABA-valid routing number)
 * with no label goes to a person; a weak shape with no label is dropped. A label of something else rules a value out,
 * except a strong shape, which goes to a person. Pure: no I/O, no settings, no values kept or logged. The caller
 * filters kinds the entity turned off.
 *
 * <p>Own label (D4), by position on the page, never by character distance: the label before the value on its row with
 * only filler between (other values of the same kind may stand between, one label for a row of values); a label in
 * brackets right after it; the caption on the row directly above; a column header further up the same column, the cells
 * between holding values; an ID card's field code ("3 DOB", "4d DLN"). The nearest label decides.</p>
 */
public final class OwnLabelRule {

    /** Below this word confidence (0-1) a read character is a guess (CHARACTERS_UNSURE). */
    public static final double UNSURE_WORD_CONFIDENCE = 0.50;
    /** Empty cells a column may have between a value and its header. */
    private static final int MAX_EMPTY_CELLS = 2;

    /** A word that ends a sentence ("850.", "1961;"), not an abbreviation's dot inside a bracket ("(No.)"). */
    private static final Pattern SENTENCE_END = Pattern.compile("[.;!?]$");
    private static final Pattern SSN_324 =Pattern.compile("^(\\d{3})[-–. ](\\d{2})[-–. ](\\d{4})$");
    private static final Pattern MASK = Pattern.compile("(?i)[x*•#]{2,}");
    private static final Pattern NUMERIC_DATE = Pattern.compile("^(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4}|\\d{2})$");
    private static final Pattern ISO_DATE = Pattern.compile("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$");
    private static final String MONTHS = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|"
            + "aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|enero|febrero|marzo|abril|"
            + "mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)";
    private static final Pattern MONTH_FIRST = Pattern.compile(
            "(?i)^" + MONTHS + "\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})$");
    private static final Pattern DAY_FIRST = Pattern.compile(
            "(?i)^(\\d{1,2})\\s+(?:de\\s+)?" + MONTHS + "\\.?,?\\s+(?:de(?:l)?\\s+)?(\\d{4})$");
    /** A day, a month's name and a four-digit year joined by one "-" or "." ("01-SEP-1941"; {@link #monthNameDashDate}). */
    private static final Pattern DASHED_DAY_FIRST = Pattern.compile("(?i)^(\\d{1,2})([-.])" + MONTHS + "\\2(\\d{4})$");
    private static final Pattern EIN = Pattern.compile("^\\d{2}-?\\d{7}$");
    private static final Pattern PASSPORT = Pattern.compile("^[A-Z]{0,2}\\d{6,9}$");

    private OwnLabelRule() {
    }

    // ------------------------------------------------------------------------------------------------- the decision

    /**
     * The decision from the evidence. {@code evidence.otherLabel} is set only when it competes with the own label: at the
     * same place (both set), or nearer (the own label is then left out by {@link #evidence}).
     */
    public static Outcome decide(Evidence evidence) {
        ValueShape shape = evidence.shape();
        if (shape == ValueShape.MASKED) return Outcome.drop(DropReason.MASKED);
        boolean strong = shape == ValueShape.STRONG;
        boolean valid = strong || shape == ValueShape.VALID;
        if (evidence.hasOwnLabel() && evidence.hasOtherLabel()) {
            return Outcome.person(ReasonCode.TWO_LABELS_CLAIM,
                    evidence.ownLabel().words() + " / " + evidence.otherLabel().words());
        }
        if (evidence.hasOwnLabel()) {
            String label = evidence.ownLabel().words();
            if (!valid) return Outcome.person(ReasonCode.SHAPE_NOT_VALID, label);
            if (evidence.charactersUnsure()) return Outcome.person(ReasonCode.CHARACTERS_UNSURE, label);
            return Outcome.cover(label);
        }
        if (evidence.hasOtherLabel()) {
            return strong ? Outcome.person(ReasonCode.OTHER_LABEL_CLAIMS, evidence.otherLabel().words()) : Outcome.drop(DropReason.OTHER_LABEL);
        }
        return strong ? Outcome.person(ReasonCode.STRONG_SHAPE_NO_LABEL, null) : Outcome.drop(DropReason.NO_LABEL);
    }

    /**
     * Task 0188: {@link #decide(Evidence)} for a value of {@code kind}. An ITIN under the label of something else only
     * ("Reference 912-78-1234") is no finding: never covered and never offered to a person (before task 0138 it was
     * not read at all). An SSN there still goes to a person (owner 2026-11-30, option B).
     */
    public static Outcome decide(EntityType kind, Evidence evidence) {
        if (kind == EntityType.ITIN && !evidence.hasOwnLabel() && evidence.hasOtherLabel()) {
            return Outcome.drop(DropReason.ITIN_UNDER_OTHER_LABEL);
        }
        // Task 0235 (3) (owner 5 Dec 23:16; v6e-30, a passport number that is also a valid routing number, under
        // "Passport No." on the line above, passports off): a strong shape alone on its line under the caption of another
        // sensitive kind, a value of that kind, is that kind's value (covered by that kind's own rule when it is on, left
        // when it is off), not this kind's for a person to decide. A rule-out caption ("Reference") and a label on the
        // value's row are as before; an SSN keeps its person (owner 30 Nov, option B).
        if (!evidence.hasOwnLabel() && evidence.hasOtherLabel() && evidence.shape() == ValueShape.STRONG
                && evidence.otherLabel().kind() != null && evidence.otherLabel().kind() != kind
                && evidence.otherLabel().place() == LabelPlace.LINE_ABOVE
                && kind != EntityType.SSN && kind != EntityType.ITIN) {
            return Outcome.drop(DropReason.OTHER_KINDS_CAPTION);
        }
        return decide(evidence);
    }

    /** {@link #evidence} with the shape read from the text at {@code place}, then {@link #decide}. */
    public static Outcome evaluate(EntityType kind, PageWords page, ValuePlace place, LocalDate today) {
        List<PageWord> value = page.wordsAt(place);
        String text = place.isBox() ? joined(value) : page.text().substring(place.start(), place.end());
        if (notThisKind(kind, text)) return Outcome.drop(DropReason.NOT_THIS_KIND);
        Evidence evidence = evidence(kind, shapeOf(kind, text, today), page, place, READ_WORDS_UNSURE);
        Outcome outcome = nearMiss(kind, page, place, evidence, oneDigitOff(kind, text, page, decide(kind, evidence), today));
        return inACoveredColumn(kind, page, place, outcome, today);
    }

    private static volatile boolean scoreColumnRows =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SCORE_COLUMN_ROWS_DEFAULT);

    /**
     * Whether a row name OCR misread with a digit for a look-alike letter ("Exper1an") still names its row, and whether a
     * value of a kind named by row names, with no label, in the same column as covered values of its kind, goes to a
     * person. Off: both as before.
     */
    public static void scoreColumnRows(boolean on) {
        scoreColumnRows = on;
    }

    public static boolean scoreColumnRows() {
        return scoreColumnRows;
    }

    /**
     * A word's form: each digit as 9, each letter as a, other characters as they are, a comma, semicolon or full stop
     * at its end aside ("742," is written like "815").
     */
    private static String formOf(String text) {
        return text.strip().replaceAll("[,;.]+$", "").replaceAll("\\d", "9").replaceAll("\\p{L}", "a");
    }

    /**
     * How far down or up the column, in the value's own word heights, a covered value of its kind still counts: a table
     * that gives each row two or three lines puts the next row's value about four to seven word heights away.
     */
    private static final double COLUMN_REACH = 7;

    private static final ThreadLocal<Boolean> IN_COLUMN_CHECK = ThreadLocal.withInitial(() -> false);

    /**
     * A table names each row's value by a word on its row (a bureau for its score). When that word can't be read, the
     * row's value has no label while the values above and below it in the same column are covered: one value left
     * readable in a covered column. Such a value, of a valid shape and dropped only for want of a label, goes to a person
     * when a value of its kind within {@link #COLUMN_REACH} lines, overlapping it across, is covered. Never covered on
     * that alone: the column says only that the row is like its neighbours.
     */
    public static Outcome inACoveredColumn(EntityType kind, PageWords page, ValuePlace place, Outcome outcome,
                                           LocalDate today) {
        if (!scoreColumnRows || IN_COLUMN_CHECK.get() || outcome.dropReason() != DropReason.NO_LABEL
                || KindLabels.ROW_NAMES.getOrDefault(kind, List.of()).isEmpty()) {
            return outcome;
        }
        List<PageWord> value = page.wordsAt(place);
        if (value.isEmpty()) return outcome;
        String text = place.isBox() ? joined(value) : page.text().substring(place.start(), place.end());
        ValueShape shape = shapeOf(kind, text, today);
        if (shape != ValueShape.VALID && shape != ValueShape.STRONG) return outcome;
        PageWord first = value.get(0);
        // The words the value stands in, as written: "604" inside "604(a)(3)(A)" is a section number, not a score.
        String form = formOf(joined(value));
        double left = value.stream().mapToDouble(PageWord::left).min().orElseThrow();
        double right = value.stream().mapToDouble(PageWord::right).max().orElseThrow();
        // Set back to false, not to an earlier value: this method returns above whenever the guard is already set.
        IN_COLUMN_CHECK.set(true);
        try {
            for (PageWord w : page.words()) {
                if (value.contains(w) || PageRows.sameRow(w, first) || w.right() <= left || w.left() >= right
                        || Math.abs(w.centre() - first.centre()) > COLUMN_REACH * first.height()) {
                    continue;
                }
                // Only a word written like the value counts: "(800)" beside "742" is an area code, not a sibling.
                if (!formOf(w.text()).equals(form) || shapeOf(kind, w.text(), today) == ValueShape.NONE) continue;
                if (evaluate(kind, page, ValuePlace.ofText(w.start(), w.end()), today).covers()) {
                    return Outcome.person(ReasonCode.NO_OWN_LABEL, null);
                }
            }
        } finally {
            IN_COLUMN_CHECK.set(false);
        }
        return outcome;
    }

    /**
     * Task 0229 (a) (design chat 5 Dec 19:04, the owner's v6e-16 leak): a valid or strong value with no own label that the
     * rule would drop (for want of a label, or under the label of something else) goes to a person, {@code
     * LABEL_NOT_RECOGNISED} with the words as read, when the words at its own label's place (before it on its row, or the
     * caption directly above it) are a near miss of its kind's own label ({@link #nearMissOwnLabel}): a fax read "Date of
     * Birth" as "Dare of Hirth" and the value was dropped under "VIN" below it. Never covered on a near miss alone.
     */
    public static Outcome nearMiss(EntityType kind, PageWords page, ValuePlace place, Evidence evidence, Outcome outcome) {
        // Task 0236 (design chat 6 Dec 00:17, v6e-21's W-2): a strong SSN shape and a near miss of "social security
        // number" at its own label's place, together, are covered (never a near miss alone: 0229 stands).
        if (kind == EntityType.SSN && outcome.reason() == ReasonCode.STRONG_SHAPE_NO_LABEL
                && evidence.shape() == ValueShape.STRONG && !evidence.hasOwnLabel()) {
            String caption = ssnCaptionNearMiss(page, place);
            if (caption != null) return Outcome.cover(caption);
        }
        // Task 0244 part 2 (design chat 6 Dec 02:36, v6e-12's bank application read "Date off Birth"): a valid or strong
        // value whose own label place shows the kind's own label with one letter stray, missing, doubled or changed (the
        // words' letters joined, a phrase of 8 letters or more) is covered. Both conditions, or as before. SSN and ITIN
        // keep 0236's narrower rule (a strong shape only); another kind's label on the value's own row keeps the outcome.
        if (!outcome.covers() && !evidence.hasOwnLabel() && kind != EntityType.SSN && kind != EntityType.ITIN
                && (evidence.shape() == ValueShape.VALID || evidence.shape() == ValueShape.STRONG)) {
            String label = ownLabelOneLetterOff(kind, page, place, evidence.hasOtherLabel());
            if (label != null && !otherLabelOnOwnRow(evidence, label)) return Outcome.cover(label);
        }
        if (!outcome.dropped() || evidence.hasOwnLabel()
                || (evidence.shape() != ValueShape.VALID && evidence.shape() != ValueShape.STRONG)) {
            return outcome;
        }
        String words = nearMissOwnLabel(kind, page, place, evidence.hasOtherLabel());
        return words == null ? outcome : Outcome.person(ReasonCode.LABEL_NOT_RECOGNISED, words);
    }

    /** Task 0244 part 2: the shortest own phrase, letters joined, a one-letter miss may stand for. */
    static final int ONE_LETTER_OFF_MIN = 8;
    /** Task 0244 part 2: at most this many words in brackets after the value are read as its label. */
    private static final int BRACKET_WORDS = 6;

    /** Another label on the value's own row, not a word of the one-letter-off label itself ("Date" of "Date off Birth"). */
    private static boolean otherLabelOnOwnRow(Evidence evidence, String label) {
        if (!evidence.hasOtherLabel() || label.contains(evidence.otherLabel().words())) return false;
        LabelPlace p = evidence.otherLabel().place();
        return p == LabelPlace.SAME_ROW_BEFORE || p == LabelPlace.AFTER_IN_BRACKETS || p == LabelPlace.AFTER_ON_ROW
                || p == LabelPlace.ID_FIELD_CODE;
    }

    /**
     * Task 0244 part 2: the words at {@code kind}'s own label place that read as one of its own phrases with one letter
     * off (see {@link #nearMiss}), or null. The places: the words right before the value on its row (their letters end
     * with the phrase), the words in brackets right after it (their letters start with the phrase), and the cell of the
     * row directly above where the value starts its own cell (as {@link #nearMissOwnLabel}). An exact phrase is the
     * rule's own business and is not taken here; nor are words that are exactly another kind's label.
     */
    static String ownLabelOneLetterOff(EntityType kind, PageWords page, ValuePlace place) {
        return ownLabelOneLetterOff(kind, page, place, false);
    }

    /** As above; {@code skipProse} (task 0396): words in running text in the row above are no label. */
    static String ownLabelOneLetterOff(EntityType kind, PageWords page, ValuePlace place, boolean skipProse) {
        List<List<String>> phrases = KindLabels.OWN.get(kind);
        List<PageWord> value = page.wordsAt(place);
        if (phrases == null || value.isEmpty()) return null;
        List<List<String>> targets = phrases.stream()
                .filter(p -> String.join("", p).replaceAll("[^a-z]", "").length() >= ONE_LETTER_OFF_MIN).toList();
        if (targets.isEmpty()) return null;
        Set<String> exact = new HashSet<>();
        for (List<String> p : phrases) exact.add(String.join("", p).replaceAll("[^a-z]", ""));
        PageWord first = value.get(0);
        PageWord last = value.get(value.size() - 1);
        Set<PageWord> inValue = new HashSet<>(value);
        List<PageWord> left = rowLeftOf(page, first, inValue);
        String found = oneLetterOff(left, targets, exact, true);
        if (found != null && !otherKindsLabel(kind, left)) return found;
        // Another kind's label right before the value ("Account No. <value> (...)") is its label: nothing further here.
        List<PageWord> before = new ArrayList<>(left);
        while (!before.isEmpty() && KindLabels.filler(before.getLast())) before.removeLast();
        if (!before.isEmpty() && otherKindsLabel(kind, before)) return null;
        List<PageWord> right = rowRightOf(page, last, inValue);
        if (!right.isEmpty() && right.get(0).text().startsWith("(")) {
            List<PageWord> bracket = right.subList(0, Math.min(BRACKET_WORDS, right.size()));
            found = oneLetterOff(bracket, targets, exact, false);
            if (found != null && !otherKindsLabel(kind, bracket)) return found;
        }
        if (!left.isEmpty() && !cellGap(page, left.getLast(), first)) return null;
        List<PageWord> aboveWords = page.words().stream()
                .filter(w -> !inValue.contains(w) && !PageRows.sameRow(w, first) && w.centre() < first.top())
                .sorted(Comparator.comparingDouble(PageWord::centre).reversed()).toList();
        if (aboveWords.isEmpty()) return null;
        PageWord anchor = aboveWords.get(0);
        if (page.boxesKnown() && first.top() - anchor.centre() > first.height() * NEAR_MISS_ROWS_ABOVE) return null;
        List<PageWord> row = aboveWords.stream().filter(w -> PageRows.sameRow(w, anchor))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(first.left());
        double x1 = value.stream().mapToDouble(PageWord::right).max().orElse(first.right());
        double skew = page.boxesKnown() ? first.height() * 0.5 : 0;
        List<PageWord> cell = cellOver(page, row, x0 - skew, x1 + skew);
        found = oneLetterOff(cell, targets, exact, true);
        if (found == null && labelInsideCaption) found = oneLetterOffInside(page, cell, targets, exact);
        if (found != null && skipProse && inRunningText(page, row, foundWords(cell, found))) return null;
        return found != null && !otherKindsLabel(kind, cell) ? found : null;
    }

    private static volatile boolean labelInsideCaption =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LABEL_INSIDE_CAPTION_DEFAULT);

    /**
     * Whether the caption over a value labels it when the kind's own label stands one letter off among other words of
     * the caption, not only at its end. Default off.
     */
    public static void labelInsideCaption(boolean on) {
        labelInsideCaption = on;
    }

    /**
     * A caption of several languages holds the label in the middle ("Geburtstag/Date off birth/Date de naissance"), so
     * a reading slip in it is not at the caption's end, where {@link #oneLetterOff} looks. Here the phrase one letter
     * off may be a part of the caption of its own: whole words between the caption's separators ("/" or "|", a word
     * of its own or glued between two words, "Geburtstag/Date"), or before the first one. Words inside a sentence
     * stand between other words, never between separators, so running text labels nothing here. A word that holds the
     * phrase whole and one letter more is another word ("Discovery" is not "Discover"), not a slip of it. The value's
     * valid shape and the other checks of {@link #ownLabelOneLetterOff} stand as for the end of the caption.
     */
    private static String oneLetterOffInside(PageWords page, List<PageWord> cell, List<List<String>> targets,
                                             Set<String> exact) {
        for (int end = cell.size() - 1; end > 0; end--) {
            if (captionSeparator(cell.get(end - 1)) || !partedBefore(page, cell, end)) continue;
            List<PageWord> before = cell.subList(0, end);
            String found = oneLetterOff(before, targets, exact, true);
            if (found == null || holdsAPhraseWhole(found, targets)) continue;
            int start = end - 1;
            while (start > 0 && !joined(before.subList(start, end)).equals(found)) start--;
            if (start == 0 || partedBefore(page, cell, start)) return found;
        }
        return null;
    }

    /** A caption's separator stands right before word {@code i}: as a word of its own, or glued between the two. */
    private static boolean partedBefore(PageWords page, List<PageWord> cell, int i) {
        PageWord prev = cell.get(i - 1);
        PageWord next = cell.get(i);
        if (captionSeparator(prev) || captionSeparator(next)) return true;
        String text = page.text();
        if (prev.end() > next.start() || next.start() > text.length()) return false;
        String between = text.substring(prev.end(), next.start());
        return between.indexOf('/') >= 0 || between.indexOf('|') >= 0;
    }

    /** A word that only parts a caption's languages or fields: "/" or "|". */
    private static boolean captionSeparator(PageWord w) {
        String t = w.text().strip();
        return t.equals("/") || t.equals("|");
    }

    /** The words' letters hold one of the phrases whole, with letters more: a longer word, not the phrase misread. */
    private static boolean holdsAPhraseWhole(String words, List<List<String>> targets) {
        String got = words.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]", "");
        for (List<String> t : targets) {
            String phrase = String.join("", t).replaceAll("[^a-z]", "");
            if (got.length() > phrase.length() && got.contains(phrase)) return true;
        }
        return false;
    }

    private static String letters(List<PageWord> words) {
        return words.isEmpty() ? "" : joined(words).toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]", "");
    }

    /**
     * The last ({@code atEnd}) or first words of {@code words}, as many as a target phrase has, whose letters joined are
     * that phrase with exactly one letter off; or null. Whole words only (a letter of the word before is never taken in),
     * and never words that are exactly one of the kind's own phrases (the rule's own business: "License number" spaced
     * is no licence label, task 0047, though "license-number" glued is).
     */
    private static String oneLetterOff(List<PageWord> words, List<List<String>> targets, Set<String> exact,
                                       boolean atEnd) {
        for (List<String> t : targets) {
            int n = t.size();
            if (n > words.size()) continue;
            List<PageWord> part = atEnd ? words.subList(words.size() - n, words.size()) : words.subList(0, n);
            String got = letters(part);
            if (got.isEmpty() || exact.contains(got)) continue;
            if (withinOneEdit(got, String.join("", t).replaceAll("[^a-z]", ""))) return joined(part);
        }
        return null;
    }

    /** The words' letters, joined, are exactly a label phrase of another kind (that kind's label, not a misreading). */
    private static boolean otherKindsLabel(EntityType kind, List<PageWord> words) {
        String l = letters(words);
        for (var e : KindLabels.OWN.entrySet()) {
            if (e.getKey() == kind) continue;
            for (List<String> p : e.getValue()) {
                String t = String.join("", p).replaceAll("[^a-z]", "");
                if (t.length() >= 3 && (l.endsWith(t) || l.startsWith(t))) return true;
            }
        }
        return false;
    }

    /**
     * Task 0236: the phrases a strong SSN shape is covered under on a near miss, their letters joined. Task 0251 (design
     * chat P-C2; v6e-05's timeshare purchase read "Social Socurity # |"): "social security" too, as the words' end.
     */
    private static final List<String> SSN_CAPTIONS = List.of("socialsecuritynumber", "socialsecurity");
    private static final Pattern SSN_DASHED = Pattern.compile("\\d{3}-\\d{2}-\\d{4}");

    /**
     * Task 0236 (design chat 6 Dec 00:17; v6e-21's W-2 read "a Employee'ssocials security number"): the words at a dashed
     * 3-2-4 value's own label place (before it on its row, or the cell of the row directly above, as in {@link
     * #nearMissOwnLabel}) whose letters, joined, end with "social security number" with at most one letter added,
     * missing or changed; or null. The caller decides only for a strong shape.
     */
    static String ssnCaptionNearMiss(PageWords page, ValuePlace place) {
        List<PageWord> value = page.wordsAt(place);
        if (value.isEmpty() || !SSN_DASHED.matcher(joined(value).strip()).matches()) return null;
        PageWord first = value.get(0);
        Set<PageWord> inValue = new HashSet<>(value);
        // Fillers are not taken off: "number" is one, and the phrase needs it (only letters are compared).
        List<PageWord> left = rowLeftOf(page, first, inValue);
        if (endsNearSsnCaption(left)) return joined(left);
        // The line directly above is looked at whatever stands before the value: the row walk takes a word up to a line
        // higher as on the value's row (the W-2's box letter "a"), and the caption must still end over the value's cell.
        List<PageWord> aboveWords = page.words().stream()
                .filter(w -> !inValue.contains(w) && !PageRows.sameRow(w, first) && w.centre() < first.top())
                .sorted(Comparator.comparingDouble(PageWord::centre).reversed()).toList();
        if (aboveWords.isEmpty()) return null;
        PageWord anchor = aboveWords.get(0);
        if (page.boxesKnown() && first.top() - anchor.centre() > first.height() * NEAR_MISS_ROWS_ABOVE) return null;
        List<PageWord> row = aboveWords.stream().filter(w -> PageRows.sameRow(w, anchor))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(first.left());
        double x1 = value.stream().mapToDouble(PageWord::right).max().orElse(first.right());
        double skew = page.boxesKnown() ? first.height() * 0.5 : 0;
        List<PageWord> cell = cellOver(page, row, x0 - skew, x1 + skew);
        return endsNearSsnCaption(cell) ? joined(cell) : null;
    }

    /** Task 0236: the words' letters, joined, end with one of {@link #SSN_CAPTIONS} within one edit. */
    private static boolean endsNearSsnCaption(List<PageWord> words) {
        if (words.isEmpty()) return false;
        String letters = joined(words).toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]", "");
        for (String caption : SSN_CAPTIONS) {
            for (int n = caption.length() - 1; n <= caption.length() + 1; n++) {
                if (n > letters.length()) break;
                if (withinOneEdit(letters.substring(letters.length() - n), caption)) return true;
            }
        }
        return false;
    }

    private static boolean withinOneEdit(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) return false;
        int i = 0;
        int j = 0;
        int edits = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) { i++; j++; continue; }
            if (++edits > 1) return false;
            if (a.length() > b.length()) i++;
            else if (a.length() < b.length()) j++;
            else { i++; j++; }
        }
        return edits + (a.length() - i) + (b.length() - j) <= 1;
    }

    /** Task 0229 (a): a caption above may stand at most this many value heights above the value's top. */
    private static final double NEAR_MISS_ROWS_ABOVE = 3.0;

    /**
     * Task 0229 (a): the words at the own label's place of the value at {@code place} that are a near miss of one of
     * {@code kind}'s own label phrases, or null. The places: the words right before it on its row (filler and brackets
     * after them skipped), and, where the value starts its own cell, the cell of the row directly above it. A near miss: the same number of words, each word
     * the label word with at most one edit (four to seven letters) or two (eight or more); words of three letters or
     * fewer must match exactly, and a phrase of one word needs six letters or more ("dob" and "ssn" are never guessed).
     */
    public static String nearMissOwnLabel(EntityType kind, PageWords page, ValuePlace place) {
        return nearMissOwnLabel(kind, page, place, false);
    }

    /** As above; {@code skipProse} (task 0396): words in running text in the row above are no label. */
    static String nearMissOwnLabel(EntityType kind, PageWords page, ValuePlace place, boolean skipProse) {
        List<List<String>> phrases = kind == null ? null : KindLabels.OWN.get(kind);
        List<PageWord> value = page.wordsAt(place);
        if (phrases == null || value.isEmpty()) return null;
        PageWord first = value.get(0);
        Set<PageWord> inValue = new HashSet<>(value);
        List<PageWord> row0 = rowLeftOf(page, first, inValue);
        List<PageWord> left = new ArrayList<>(row0);
        while (!left.isEmpty() && KindLabels.filler(left.getLast())) left.removeLast();
        String found = nearMissIn(phrases, left, true);
        if (found != null) return found;
        // The caption above is the value's label place only where the value starts its own cell, as in the rule: a row
        // that reads "Loan number 7700123456" is labelled on its row, whatever the row above says.
        if (!row0.isEmpty() && !cellGap(page, row0.getLast(), first)) return null;
        List<PageWord> aboveWords = page.words().stream()
                .filter(w -> !inValue.contains(w) && !PageRows.sameRow(w, first) && w.centre() < first.top())
                .sorted(Comparator.comparingDouble(PageWord::centre).reversed()).toList();
        if (aboveWords.isEmpty()) return null;
        PageWord anchor = aboveWords.get(0);
        if (page.boxesKnown() && first.top() - anchor.centre() > first.height() * NEAR_MISS_ROWS_ABOVE) return null;
        List<PageWord> row = aboveWords.stream().filter(w -> PageRows.sameRow(w, anchor))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(first.left());
        double x1 = value.stream().mapToDouble(PageWord::right).max().orElse(first.right());
        double skew = page.boxesKnown() ? first.height() * 0.5 : 0;
        List<PageWord> cell = cellOver(page, row, x0 - skew, x1 + skew);
        String near = nearMissIn(phrases, cell, false);
        return near != null && skipProse && inRunningText(page, row, foundWords(cell, near)) ? null : near;
    }



    /** Task 0396: the consecutive words of {@code words} whose texts, joined by spaces, read {@code found}; else none. */
    static List<PageWord> foundWords(List<PageWord> words, String found) {
        for (int s = 0; s < words.size(); s++) {
            StringBuilder joined = new StringBuilder();
            for (int e = s; e < words.size(); e++) {
                if (e > s) joined.append(' ');
                joined.append(words.get(e).text());
                if (joined.toString().equals(found)) return words.subList(s, e + 1);
                if (joined.length() >= found.length()) break;
            }
        }
        return List.of();
    }

    /** Task 0229 (a): a phrase near-missed by consecutive words of {@code words} (only its last words when {@code atEnd}). */
    private static String nearMissIn(List<List<String>> phrases, List<PageWord> words, boolean atEnd) {
        for (List<String> phrase : phrases) {
            int n = phrase.size();
            if (n > words.size() || (n == 1 && phrase.get(0).length() < 6)) continue;
            for (int s = atEnd ? words.size() - n : 0; s + n <= words.size(); s++) {
                boolean near = true;
                boolean misread = false;
                for (int k = 0; k < n && near; k++) {
                    String word = KindLabels.key(words.get(s + k));
                    near = nearWord(phrase.get(k), word);
                    misread |= !phrase.get(k).equals(word);
                }
                // The label as printed is the rule's own business (it stood where the rule did not take it, or inside a
                // longer label of something else: "Account Owner"); only a misreading is a near miss.
                if (near && misread && !inOtherLabel(words, s, n)) {
                    return String.join(" ", words.subList(s, s + n).stream().map(PageWord::text).toList());
                }
            }
        }
        return null;
    }

    /**
     * Task 0229 (a): words {@code s} to {@code s + n} overlap a longer label of something else, as printed or misread
     * ("Account Owner", "Accoumt Owner"): the longer phrase wins, as in the rule. A shorter one ("Date" in "Date of
     * Hirth") does not.
     */
    private static boolean inOtherLabel(List<PageWord> words, int s, int n) {
        for (List<String> other : KindLabels.OTHER) {
            if (other.size() <= n) continue;
            for (int t = 0; t + other.size() <= words.size(); t++) {
                if (t >= s + n || t + other.size() <= s) continue;
                boolean same = true;
                for (int k = 0; k < other.size() && same; k++) {
                    same = nearWord(other.get(k), KindLabels.key(words.get(t + k)));
                }
                if (same) return true;
            }
        }
        return false;
    }

    /** Task 0229 (a): {@code word} is {@code labelWord}, or a misreading of it within the edits its length allows. */
    static boolean nearWord(String labelWord, String word) {
        if (labelWord.equals(word)) return true;
        int length = labelWord.length();
        int allowed = length <= 3 ? 0 : length < 8 ? 1 : 2;
        return allowed > 0 && Math.abs(length - word.length()) <= allowed && editDistance(labelWord, word) <= allowed;
    }

    /** Task 0229 (a): the edit (Levenshtein) distance between two words. */
    static int editDistance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int change = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + change);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    /**
     * The label of something else that claims the value at {@code place} on {@code page} (its own label absent), with
     * the place it stands at; null when none.
     */
    public static FoundLabel otherLabel(EntityType kind, PageWords page, ValuePlace place, LocalDate today) {
        List<PageWord> value = page.wordsAt(place);
        if (value.isEmpty()) return null;
        String text = place.isBox() ? joined(value) : page.text().substring(place.start(), place.end());
        Evidence evidence = evidence(kind, shapeOf(kind, text, today), page, place, false);
        return evidence.hasOwnLabel() || !evidence.hasOtherLabel() ? null : evidence.otherLabel();
    }

    /**
     * Task 0250 (design chat 6 Dec 04:42; v6e-09's timeshare purchase, B 04:21: its sale date held TWO_LABELS_CLAIM,
     * accepted, covered): the words directly before {@code value} on its own row are read exactly as another date's label
     * ("Sales Date", "Date of Sale", "Purchase Date", "Contract Date", ...), and no date-of-birth label word stands
     * anywhere on that row. Then a date of birth's claim on the value (the vision model's own label words, taken from
     * another row) is no claim.
     */
    public static boolean namedOtherDateBefore(PageWords page, List<PageWord> value) {
        if (page == null || value == null || value.isEmpty()) return false;
        PageWord first = value.stream().min(Comparator.comparingDouble(PageWord::left)).orElseThrow();
        Set<PageWord> inValue = new HashSet<>(value);
        List<PageWord> row = page.words().stream().filter(w -> !inValue.contains(w) && PageRows.sameRow(w, first))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        for (PageWord w : row) {
            String n = w.norm();
            if (BIRTH_WORDS.contains(n) || n.contains("birth")) return false;
        }
        List<String> before = row.stream().filter(w -> w.left() < first.left()).map(PageWord::norm)
                .filter(n -> !n.isEmpty()).toList();
        for (List<String> phrase : OTHER_DATE_LABELS) {
            if (before.size() >= phrase.size() && before.subList(before.size() - phrase.size(), before.size())
                    .equals(phrase)) {
                return true;
            }
        }
        return false;
    }

    /** Task 0250: another date's label, as words read exactly. */
    private static final List<List<String>> OTHER_DATE_LABELS = List.of(List.of("sale", "date"),
            List.of("sales", "date"), List.of("date", "of", "sale"), List.of("purchase", "date"),
            List.of("date", "of", "purchase"), List.of("contract", "date"), List.of("closing", "date"),
            List.of("settlement", "date"));
    /** Task 0250: the words of a date of birth's labels (a row with one is never only another date's). */
    private static final Set<String> BIRTH_WORDS = Set.of("dob", "d.o.b", "d0b", "do8", "pop", "born", "birthdate");

    /**
     * Task 0235 (2): {@code label} (a label the rule found, as the page reads it) stands on {@code value}'s own row,
     * directly before it (the row's words before the value end with it; an ID card's field code glued to it, "5DD", is
     * part of the row), and is a label read as itself, not one of OCR's misreadings of a card's "DL" ({@code
     * KindLabels.Phrase#misreadOnly}).
     */
    public static boolean labelBeforeOnRow(PageWords page, String label, List<PageWord> value) {
        if (label == null || value.isEmpty()) return false;
        String wanted = normJoined(label);
        if (wanted.isEmpty()) return false;
        PageWord first = value.stream().min(Comparator.comparingDouble(PageWord::left)).orElseThrow();
        Set<PageWord> inValue = new HashSet<>(value);
        StringBuilder before = new StringBuilder();
        page.words().stream()
                .filter(w -> !inValue.contains(w) && PageRows.sameRow(w, first) && w.left() < first.left())
                .sorted(Comparator.comparingDouble(PageWord::left))
                .forEach(w -> before.append(w.norm()));
        if (!before.toString().endsWith(wanted)) return false;
        return KindLabels.ALL.stream().anyMatch(p -> !p.misreadOnly() && wanted.endsWith(String.join("", p.words())));
    }

    private static String normJoined(String words) {
        StringBuilder out = new StringBuilder();
        for (String w : words.trim().split("\\s+")) out.append(new PageWord(w, 0, 0, 0, 0, 0, 0, 1).norm());
        return out.toString();
    }

    /**
     * Task 0235 (2): the words of {@code label} (as a reader wrote them; marks around a word ignored, case ignored) stand
     * one after another on one row of the page, and that row is not {@code value}'s row: the label of another row.
     */
    public static boolean labelOnAnotherRow(PageWords page, String label, List<PageWord> value) {
        if (label == null || value.isEmpty()) return false;
        List<String> wanted = java.util.Arrays.stream(label.trim().split("\\s+"))
                .map(w -> new PageWord(w, 0, 0, 0, 0, 0, 0, 1).norm()).filter(w -> !w.isEmpty()).toList();
        if (wanted.isEmpty()) return false;
        List<PageWord> words = page.words();
        for (int i = 0; i + wanted.size() <= words.size(); i++) {
            PageWord first = words.get(i);
            if (value.stream().anyMatch(v -> PageRows.sameRow(v, first))) continue;
            boolean run = true;
            for (int k = 0; k < wanted.size() && run; k++) {
                PageWord w = words.get(i + k);
                run = w.norm().equals(wanted.get(k)) && PageRows.sameRow(w, first);
            }
            if (run) return true;
        }
        return false;
    }

    /**
     * Task 0193 A2 (design chat 3 Dec 23:48): a value read from the page's words under its own label with a valid or
     * strong shape is covered even when OCR was unsure of its characters (word confidence below {@link
     * #UNSURE_WORD_CONFIDENCE}): the place is right and the label says what it is; the final check is the net. Without
     * its own label, or with no valid shape, it goes to a person as before. Readers that mark characters unsure for other
     * causes (an MRZ line read at the wrong length, a corrected letter) still decide by {@link #decide(Evidence)}.
     */
    private static final boolean READ_WORDS_UNSURE = false;

    /** Task 0193 A1: an SSN of 3-2-4 groups with one group one digit long or short ("123-456-7890", "12-34-5678"). */
    private static final Pattern SSN_ONE_DIGIT_OFF = Pattern.compile("^(\\d{2,4})[-–. ](\\d{1,3})[-–. ](\\d{3,5})$");

    /**
     * Task 0193 A1 (design chat 3 Dec 23:48): under its own SSN label, a 3-2-4 SSN as OCR read it with one digit added
     * or missing in one group is covered at its place as read, not sent to a person for its shape. Not one starting with
     * 9 (an ITIN); a rule-out or another kind's label never reaches here (no own label). Only on a page read with word
     * places (the box as read): a vision model's own words alone never settle it (0184: a person).
     */
    static Outcome oneDigitOff(EntityType kind, String text, PageWords page, Outcome outcome, LocalDate today) {
        if (kind == EntityType.CREDIT_CARD_NUMBER) return cardUnderItsLabel(kind, text, page, outcome);
        if (kind == EntityType.DATE_OF_BIRTH) return partialDateUnderItsLabel(kind, text, page, outcome, today);
        if (kind != EntityType.SSN || outcome.reason() != ReasonCode.SHAPE_NOT_VALID || !page.boxesKnown()) return outcome;
        return ssnOneDigitOff(text) ? Outcome.cover(outcome.labelWords()) : outcome;
    }

    /**
     * Under its own card label, a run that fails the card check is covered as read only when it shows damage: a
     * character inside it that is no digit (a letter OCR read for a digit, a stray mark between groups). A clean
     * all-digit run of card length that fails the check stays with a person: it may be another number printed under
     * the card's column (a rewards number), or a card with one wrong digit. Only on a page read with word places.
     */
    public static Outcome cardUnderItsLabel(EntityType kind, String text, PageWords page, Outcome outcome) {
        if (kind != EntityType.CREDIT_CARD_NUMBER || outcome.reason() != ReasonCode.SHAPE_NOT_VALID
                || !page.boxesKnown() || text == null) {
            return outcome;
        }
        return damagedCardRun(clean(text)) ? Outcome.cover(outcome.labelWords()) : outcome;
    }

    /** 13-19 digits or look-alike letters, spaces and dashes between, with at least one character that is no digit. */
    static boolean damagedCardRun(String t) {
        String run = t.replaceAll("[ -]", "");
        long readable = run.chars().filter(c -> Character.isDigit(c) || CARD_LOOK_ALIKES.indexOf(c) >= 0).count();
        return readable >= 13 && readable <= 19 && run.length() <= readable + 1 && !run.matches("\\d+");
    }

    /** The letters OCR reads for a digit in a card's run (l I | for 1, O o for 0, S for 5, B for 8). */
    private static final String CARD_LOOK_ALIKES = "lI|OoSB";

    /**
     * Task 0378 ({@code securedoc.detection.partial-date-of-birth.enabled}, default off; spec DOB-ADR-002): under its own
     * date-of-birth label, a partial date ("May 1985", "05/1985", "XX/XX/1985", a year alone) is covered at its place as
     * read, not sent to a person for its shape. As for the SSN above, only on a page read with word places. The year
     * must be within the last 120 years.
     */
    public static Outcome partialDateUnderItsLabel(EntityType kind, String text, PageWords page, Outcome outcome,
                                                   LocalDate today) {
        if (!partialDateOfBirth || kind != EntityType.DATE_OF_BIRTH
                || outcome.reason() != ReasonCode.SHAPE_NOT_VALID || !page.boxesKnown() || text == null) {
            return outcome;
        }
        return partialDate(clean(text), today) ? Outcome.cover(outcome.labelWords()) : outcome;
    }

    /** Task 0378: the shapes of a partial date. Group "y" is the year. */
    public static final Pattern PARTIAL_DATE = Pattern.compile("(?i)(?:"
            + "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?"
            + "|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?,?\\s+"
            + "|(?:0?[1-9]|1[0-2])[/.-]"
            + "|[x*#]{1,2}[/.-][x*#]{1,2}[/.-]"
            + ")?(?<y>(?:19|20)\\d{2})");

    public static boolean partialDate(String t, LocalDate today) {
        Matcher m = PARTIAL_DATE.matcher(t.strip());
        if (!m.matches()) return false;
        int year = Integer.parseInt(m.group("y"));
        return year <= today.getYear() && year >= today.getYear() - 120;
    }

    /** Task 0378: set at start, tests set and reset it. */
    private static volatile boolean idDateForms =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.ID_DATE_FORMS_DEFAULT);

    /**
     * Whether an identity document's ways of writing a date of birth are read: a label of several languages glued by
     * slashes ("NACIMIENTO/DATE OF BIRTH/DATE") is split into its words, and a date written day, month and year with
     * single spaces ("14 03 1962") is a date of birth when its own label says so. Off: neither.
     */
    public static void idDateForms(boolean on) {
        idDateForms = on;
    }

    public static boolean idDateForms() {
        return idDateForms;
    }

    private static volatile boolean licenceWordOnLicence =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LICENCE_WORD_ON_LICENCE_DEFAULT);

    /**
     * Whether, on a page titled as a driving licence, the bare word "LIC", "LICENSE" or "LICENCE" ("LIC#", "LIC NO")
     * labels the licence number. Elsewhere such a word names some other licence and labels nothing, as before.
     */
    public static void licenceWordOnLicence(boolean on) {
        licenceWordOnLicence = on;
    }

    public static boolean licenceWordOnLicence() {
        return licenceWordOnLicence;
    }

    private static final Set<String> LICENCE_WORDS = Set.of("lic", "license", "licence");

    /**
     * The word is a bare licence word and one of the page's lines is a driving licence's title (switch on). A form's
     * "Driver's license no." names a driving licence too, but as a field's label, so the page's other licence numbers
     * (a contractor's, a marriage licence's) stay readable.
     */
    private static boolean licenceWordHere(PageWords page, PageWord w) {
        return licenceWordOnLicence && LICENCE_WORDS.contains(KindLabels.key(w).replaceAll("[^a-z]", ""))
                && LanguagePack.titledDrivingLicence(page.text());
    }

    /**
     * Whether a label word read with two narrow letters merged or one split ("CW2" for "CVV2", "Nurnber" for "Number")
     * still reads as the label. Off: as before.
     */
    public static void letterPairMisreads(boolean on) {
        KindLabels.letterPairs = on;
    }

    public static boolean letterPairMisreads() {
        return KindLabels.letterPairs;
    }

    private static volatile boolean fieldNumberVouches =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.FIELD_NUMBER_VOUCHES_DEFAULT);

    /**
     * Whether, on a page titled as a driving licence, a field's own number vouches for its short label read one letter
     * off ("3 DOD" for "3 DOB"): the card prints the number and the label in tiny type, and OCR misreads a letter of the
     * label more often than the number. Off: such a label labels nothing, as before.
     */
    public static void fieldNumberVouches(boolean on) {
        fieldNumberVouches = on;
    }

    public static boolean fieldNumberVouches() {
        return fieldNumberVouches;
    }

    /** The field numbers a driving licence prints before the short labels of the kinds found here. */
    private static final Map<String, EntityType> LICENCE_FIELD_NUMBERS =
            Map.of("3", EntityType.DATE_OF_BIRTH, "4d", EntityType.DRIVERS_LICENSE_NUMBER);

    /**
     * The label of word {@code i} vouched for by the field number right before it (switch on): the word has the length
     * of one of that field's own one-word labels of three letters or more and differs from it in one letter, and the
     * page is titled as a driving licence. A shorter label one letter off is any short word. Null otherwise.
     */
    private static Phrase vouchedLabel(PageWords page, List<PageWord> words, int i) {
        if (!fieldNumberVouches || i <= 0) return null;
        EntityType kind = LICENCE_FIELD_NUMBERS.get(KindLabels.key(words.get(i - 1)));
        if (kind == null) return null;
        String k = KindLabels.key(words.get(i));
        for (List<String> label : KindLabels.OWN.getOrDefault(kind, List.of())) {
            if (label.size() == 1 && label.get(0).length() >= 3 && oneLetterChanged(label.get(0), k)
                    && LanguagePack.titledDrivingLicence(page.text())) {
                return new Phrase(List.of(k), Set.of(kind));
            }
        }
        return null;
    }

    /** True when the two words have the same length and differ in exactly one place. */
    private static boolean oneLetterChanged(String a, String b) {
        if (a.length() != b.length()) return false;
        int diff = 0;
        for (int j = 0; j < a.length() && diff < 2; j++) {
            if (a.charAt(j) != b.charAt(j)) diff++;
        }
        return diff == 1;
    }

    private static volatile boolean lastFourForms =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LAST_FOUR_FORMS_DEFAULT);

    /**
     * Whether an SSN's last four is read in the ways running text wraps and words it: "ending with 4321", the four on
     * the next line ("SSN ending in" / "4321", "SSN ending" / "in 4321"). Off: only "ending in 4321" on one line.
     */
    public static void lastFourForms(boolean on) {
        lastFourForms = on;
    }

    public static boolean lastFourForms() {
        return lastFourForms;
    }

    private static volatile boolean partialDateOfBirth;

    public static void partialDateOfBirth(boolean on) {
        partialDateOfBirth = on;
    }

    public static boolean partialDateOfBirth() {
        return partialDateOfBirth;
    }

    public static boolean ssnOneDigitOff(String valueText) {
        if (valueText == null) return false;
        String t = clean(valueText);
        Matcher m = SSN_ONE_DIGIT_OFF.matcher(t);
        // A date written 2-2-4 ("12-25-2026") is no SSN with a digit missing.
        if (!m.matches() || m.group(1).charAt(0) == '9' || date(t) != null) return false;
        int off = Math.abs(m.group(1).length() - 3) + Math.abs(m.group(2).length() - 2) + Math.abs(m.group(3).length() - 4);
        return off == 1;
    }

    /**
     * Task 0168 part 3 (owner 2 Dec 07:51): as {@link #evaluate}, for a value the AI or the vision model proposed. A
     * proposal is never dropped for want of a label the rules know: it goes to a person as {@link
     * ReasonCode#LABEL_NOT_RECOGNISED}, with the words before it on its row ({@link #unknownLabelWords}). Still dropped:
     * a masked value, and a weak shape under the label of something else (labels of something else still win).
     *
     * <p>Task 0172 (design chat 14:25, D1): only a real value is kept for want of a label. A proposal with no label the
     * rules know goes to a person as {@code LABEL_NOT_RECOGNISED} only when its characters have a valid shape for its
     * kind ({@link #shapeOf}); with no valid shape (a name or a ZIP code proposed as an account) it is dropped, as D1
     * says, unless its characters were read unsurely ({@link #proposalReadUnsurely}): then a person,
     * {@code CHARACTERS_UNSURE}, never dropped.</p>
     */
    public static Outcome evaluateProposal(EntityType kind, PageWords page, ValuePlace place, LocalDate today) {
        List<PageWord> value = page.wordsAt(place);
        String text = place.isBox() ? joined(value) : page.text().substring(place.start(), place.end());
        if (notThisKind(kind, text)) return Outcome.drop(DropReason.NOT_THIS_KIND);
        Evidence evidence = evidence(kind, shapeOf(kind, text, today), page, place, READ_WORDS_UNSURE);
        Outcome outcome = nearMiss(kind, page, place, evidence, oneDigitOff(kind, text, page, decide(kind, evidence), today));
        outcome = cardContextProposal(kind, page, value, place, evidence, outcome);
        if (!outcome.dropped() || evidence.shape() == ValueShape.MASKED || evidence.hasOtherLabel()) return outcome;
        if (evidence.shape() == ValueShape.VALID) {
            return Outcome.person(ReasonCode.LABEL_NOT_RECOGNISED, unknownLabelWords(page, value));
        }
        if (proposalReadUnsurely(page, place, value)) return Outcome.person(ReasonCode.CHARACTERS_UNSURE, null);
        return outcome;
    }

    /** W10 (ts1w-05): {@code securedoc.detection.card-context-proposals.enabled}, default off. */
    private static volatile boolean cardContextProposals;

    /** W10 (ts1w-05): switches it (the detection service's wiring at start; tests set and reset it). */
    public static void cardContextProposals(boolean on) {
        cardContextProposals = on;
    }

    /**
     * W10 (ts1w-05's card imprint slip, rounds 162642 to 173538): the rules' own reading covers a strong card with no label
     * when a card word stands within two lines ({@code card-context-words}, W10 cause 2), but the AI's and the vision
     * model's proposal of the same card went through this method without that step, held it STRONG_SHAPE_NO_LABEL, and
     * the hold won. With the switch on, a proposal gets the same step: a strong card, held only for want of a label, with
     * a card word ({@link LanguagePack#cardWordNear}) on its lines or within two lines, is covered. Nothing else changes.
     */
    static Outcome cardContextProposal(EntityType kind, PageWords page, List<PageWord> value, ValuePlace place,
                                       Evidence evidence, Outcome outcome) {
        if (!cardContextProposals || kind != EntityType.CREDIT_CARD_NUMBER || evidence.shape() != ValueShape.STRONG
                || outcome.dropped() || outcome.covers() || outcome.reason() != ReasonCode.STRONG_SHAPE_NO_LABEL) {
            return outcome;
        }
        int start = place.isBox() ? (value.isEmpty() ? -1 : value.get(0).start()) : place.start();
        int end = place.isBox() ? (value.isEmpty() ? -1 : value.get(value.size() - 1).end()) : place.end();
        if (start < 0 || end <= start || end > page.text().length()) return outcome;
        String word = LanguagePack.cardWordNear(page.text(), start, end);
        return word == null ? outcome : Outcome.cover(word);
    }

    /**
     * Task 0176 (owner 3 Dec 09:10, the v6d-26 leak): how a masked SSN proposal ("XXX-XX-1234") is read. {@code OFF}:
     * "Treat labeled last-four SSNs as sensitive" is off, a masked value is dropped as before. {@code DETECT}: it is the
     * labelled last four, never dropped. {@code FINAL_CHECK}: only one under its own SSN label is a value left readable.
     */
    public enum LastFour {
        OFF, DETECT, FINAL_CHECK;

        public static LastFour detect(boolean maskSsnLastFour) {
            return maskSsnLastFour ? DETECT : OFF;
        }

        public static LastFour finalCheck(boolean maskSsnLastFour) {
            return maskSsnLastFour ? FINAL_CHECK : OFF;
        }
    }

    /** Task 0176: an SSN masked by its sender with its last four shown, "XXX-XX-1234", "***-**-1234". */
    private static final Pattern SSN_MASKED_LAST_FOUR = Pattern.compile(
            "(?<![\\w*•#-])[Xx*•#]{3}[-–. ]?[Xx*•#]{2}[-–. ]?\\d{4}(?![\\w-])");
    /** Task 0176: the text is an SSN masked to its last four, nothing else ("XXX-XX-1234"). */
    public static boolean ssnMaskedLastFour(String text) {
        return text != null && SSN_MASKED_LAST_FOUR.matcher(text.strip()).matches();
    }

    /**
     * Task 0193: such an SSN with its last four read partly as letters OCR reads for digits (O, o, D, Q for 0; I, l, L, |,
     * i, ! for 1; Z for 2; S, s for 5; G, b for 6; T for 7; B for 8; g, q for 9). Exactly four characters after the mask.
     */
    private static final Pattern SSN_MASK_MISREAD_LAST_FOUR = Pattern.compile(
            "(?<![\\w*•#-])[Xx*•#]{3}[-–. ]?[Xx*•#]{2}[-–. ]?[0-9OoDQIlL|i!ZSsGbTBgq]{4}(?![\\w-])");

    /** Task 0176: the mask of such an SSN right before a place that holds only its four digits. */
    private static final Pattern SSN_MASK_BEFORE = Pattern.compile("(?<![\\w*•#-])[Xx*•#]{3}[-–. ]?[Xx*•#]{2}[-–. ]?$");

    /**
     * Task 0176: as {@link #evaluateProposal(EntityType, PageWords, ValuePlace, LocalDate)}, with the last-four setting.
     * With it on, an SSN proposal that is an SSN masked to its last four ({@link #maskedLastFourPlace}) is never dropped
     * for being masked: under its own SSN label it is the labelled last four and covered, as {@code
     * own-label-rule-last-four} covers it; under the label of something else ({@code OTHER_LABEL_CLAIMS}), under both
     * ({@code TWO_LABELS_CLAIM}) or under none ({@code LABEL_NOT_RECOGNISED}) a person decides. In the final check
     * ({@link LastFour#FINAL_CHECK}) only the own-labelled one is a value left readable; the rest is no hit. Masked cards
     * and accounts ("****1234") are no SSN mask and are dropped as before.
     */
    public static Outcome evaluateProposal(EntityType kind, PageWords page, ValuePlace place, LocalDate today,
                                           LastFour lastFour) {
        if (lastFour != null && lastFour != LastFour.OFF && kind == EntityType.SSN) {
            ValuePlace masked = maskedLastFourPlace(page, place);
            if (masked != null) return maskedLastFour(page, masked, lastFour);
        }
        return evaluateProposal(kind, page, place, today);
    }

    private static Outcome maskedLastFour(PageWords page, ValuePlace place, LastFour lastFour) {
        Evidence evidence = evidence(EntityType.SSN, ValueShape.VALID, page, place, false);
        if (evidence.hasOwnLabel() && evidence.hasOtherLabel()) {
            return Outcome.person(ReasonCode.TWO_LABELS_CLAIM,
                    evidence.ownLabel().words() + " / " + evidence.otherLabel().words());
        }
        if (evidence.hasOwnLabel()) return Outcome.cover(evidence.ownLabel().words());
        if (lastFour == LastFour.FINAL_CHECK) return Outcome.drop(DropReason.LAST_FOUR_FINAL_CHECK);
        if (evidence.hasOtherLabel()) {
            return Outcome.person(ReasonCode.OTHER_LABEL_CLAIMS, evidence.otherLabel().words());
        }
        return Outcome.person(ReasonCode.LABEL_NOT_RECOGNISED, unknownLabelWords(page, page.wordsAt(place)));
    }

    /**
     * Task 0176: the place of an SSN masked to its last four, or null. A box: its words hold one such mask and no other
     * digit. A text place: it is such a mask, or only its four digits with the mask right before them (the AI path cuts a
     * last four to its digits); the place then takes the mask in, so its label is read where the mask starts.
     */
    static ValuePlace maskedLastFourPlace(PageWords page, ValuePlace place) {
        if (place.isBox()) {
            String text = joined(page.wordsAt(place));
            Matcher m = SSN_MASKED_LAST_FOUR.matcher(text);
            if (m.find() && text.replaceAll("\\D", "").length() == 4) return place;
            // Task 0193 (v6-26): OCR read the four digits after an intact mask partly as letters ("XXX-XX-LOL7"). Each is a
            // letter OCR reads for a digit, so it is still the masked last four; its digits don't decide its cover.
            Matcher misread = SSN_MASK_MISREAD_LAST_FOUR.matcher(text);
            return misread.find() && text.replaceAll("\\D", "").length() <= 4 ? place : null;
        }
        String all = page.text();
        if (place.start() < 0 || place.end() > all.length() || place.start() >= place.end()) return null;
        String text = all.substring(place.start(), place.end()).strip();
        if (SSN_MASKED_LAST_FOUR.matcher(text).matches()) return place;
        if (!text.matches("\\d{4}")) return null;
        Matcher before = SSN_MASK_BEFORE.matcher(all.substring(Math.max(0, place.start() - 12), place.start()));
        return before.find() ? ValuePlace.ofText(place.start() - (before.end() - before.start()), place.end()) : null;
    }

    /**
     * Task 0172: why {@link #evaluateProposal} dropped a proposal, for the log (a code, never a value): {@code MASKED},
     * {@code OTHER_LABEL} (a weak shape under the label of something else) or {@code SHAPE_NOT_VALID} (D1: neither its
     * own label nor a valid shape, read clearly).
     */
    public static String proposalDropReason(EntityType kind, PageWords page, ValuePlace place, LocalDate today) {
        List<PageWord> value = page.wordsAt(place);
        String text = place.isBox() ? joined(value) : page.text().substring(place.start(), place.end());
        if (notThisKind(kind, text)) return "ITIN_VALUE";
        ValueShape shape = shapeOf(kind, text, today);
        if (shape == ValueShape.MASKED) return "MASKED";
        return evidence(kind, shape, page, place, false).hasOtherLabel() ? "OTHER_LABEL"
                : ReasonCode.SHAPE_NOT_VALID.name();
    }

    /**
     * Task 0188 (owner 3 Dec 15:25): a 9xx value ({@link #itinValue}) is never an SSN, whatever its label: as an SSN it is
     * no finding and never goes to a person. The caller proposes it as an ITIN, which the ITIN switch decides. Nine digits
     * of another area are never an ITIN.
     */
    static boolean notThisKind(EntityType kind, String text) {
        if (kind == EntityType.SSN) return kindOfValue(kind, text) == EntityType.ITIN;
        if (kind != EntityType.ITIN || text == null) return false;
        // Nine digits of another area are an SSN's, never an ITIN's (an SSN label is an ITIN's own only over a 9xx value).
        String digits = text.replaceAll("\\D", "");
        return digits.length() == 9 && digits.charAt(0) != '9';
    }

    /** A 9xx value, together or 3-2-4, standing alone among the words. */
    private static final Pattern ITIN_TOKEN = Pattern.compile("(?<![\\d-])9\\d{2}([-–. ]?)\\d{2}\\1\\d{4}(?![\\d-])");
    /** A 9xx value written as an SSN is (3-2-4, separated). */
    private static final Pattern ITIN_LAYOUT = Pattern.compile("(?<![\\d-])9\\d{2}([-–. ])\\d{2}\\1\\d{4}(?![\\d-])");
    /** Kinds a 9xx value written 3-2-4 is never taken for: not numbers of an ID's kind. */
    private static final Set<EntityType> NEVER_ITIN = java.util.EnumSet.of(EntityType.DATE_OF_BIRTH,
            EntityType.CREDIT_SCORE, EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN, EntityType.SIGNATURE,
            EntityType.FACE_PHOTO);

    /**
     * Task 0188 (owner 3 Dec 15:25): the kind a value proposed as {@code kind} is. {@link EntityType#ITIN} for a 9xx
     * value (the only number among {@code text}'s words) proposed as an SSN, written together or 3-2-4, or proposed as
     * another ID-like kind and written 3-2-4 (an SSN's layout; the v6d-16 ITIN taken for a licence); otherwise {@code
     * kind}. The caller then applies the entity's switches: with ITIN off the value is no finding of any kind.
     */
    public static EntityType kindOfValue(EntityType kind, String text) {
        if (kind == null || text == null || kind == EntityType.ITIN || NEVER_ITIN.contains(kind)) return kind;
        Pattern pattern = kind == EntityType.SSN ? ITIN_TOKEN : ITIN_LAYOUT;
        Matcher m = pattern.matcher(text);
        if (!m.find()) return kind;
        String rest = text.substring(0, m.start()) + " " + text.substring(m.end());
        return rest.chars().anyMatch(Character::isDigit) ? kind : EntityType.ITIN;
    }

    /** Task 0172: below this mean word confidence the characters in a proposed box can't say there is no value. */
    public static final double CLEAR_BOX_WORDS = 0.6;

    /**
     * Task 0172: the proposal's characters can't be judged: no words at its place, a word under {@link
     * #UNSURE_WORD_CONFIDENCE}, or (a vision box) its words' mean under {@link #CLEAR_BOX_WORDS}, as task 0163 had it.
     * A page known only as text (typed) is read surely.
     */
    static boolean proposalReadUnsurely(PageWords page, ValuePlace place, List<PageWord> value) {
        if (value.isEmpty()) return true;
        if (!page.boxesKnown()) return false;
        if (value.stream().anyMatch(w -> w.confidence() < UNSURE_WORD_CONFIDENCE)) return true;
        return place.isBox() && value.stream().mapToDouble(PageWord::confidence).average().orElse(0) < CLEAR_BOX_WORDS;
    }

    /** At most this many words before a value are kept as the label the rules did not know. */
    static final int MAX_UNKNOWN_LABEL_WORDS = 4;
    /** The last word of a label: a colon or "#" after it, or a number word ("No.", "Nbr", "Num", "Number"). */
    private static final Pattern LABEL_END = Pattern.compile("(?i)(.*\\p{L}.*[:#]|#|no\\.?:?|nbr\\.?:?|num\\.?:?|number:?)");

    /**
     * Task 0168 part 3: the words right before a value on its row, nearest last, at most {@link
     * #MAX_UNKNOWN_LABEL_WORDS}: what a label the list does not know would be. Words with a digit (another value, a
     * field number), words with no letter, and words before a comma or semicolon are not taken. The nearest word must
     * look like a label's end (a colon or "#" after it, or "No", "Nbr", "Num", "Number"): words before a value without
     * one may be a name, which is a value and is never kept. Null when there are none.
     */
    static String unknownLabelWords(PageWords page, List<PageWord> value) {
        if (value.isEmpty()) return null;
        PageWord first = value.getFirst();
        List<PageWord> before = new ArrayList<>();
        for (PageWord w : page.words()) {
            if (value.contains(w) || w.end() > first.start()) continue;
            if (!PageRows.sameRow(w, first) || w.left() > first.left()) continue;
            before.add(w);
        }
        before.sort(Comparator.comparingDouble(PageWord::left));
        if (before.isEmpty() || !LABEL_END.matcher(before.getLast().text()).matches()) return null;
        List<String> kept = new ArrayList<>();
        for (int i = before.size() - 1; i >= 0 && kept.size() < MAX_UNKNOWN_LABEL_WORDS; i--) {
            PageWord w = before.get(i);
            // A dot may end an abbreviation ("Lic.", "No."); a comma or semicolon ends the words before.
            if (w.hasDigit() || w.text().matches(".*[;!?,]$")
                    || !w.text().matches(".*\\p{L}.*") && !w.text().equals("#")) break;
            kept.addFirst(w.text());
        }
        return kept.isEmpty() ? null : String.join(" ", kept);
    }

    /** W10 (ts1w-33): {@code securedoc.detection.washington-licence.enabled}, default off; see {@link #shapeOf}. */
    private static volatile boolean washingtonLicence;

    public static void washingtonLicence(boolean on) {
        washingtonLicence = on;
    }

    /** {@code securedoc.detection.title-number.enabled}, default off; see {@link #titleNumber(EntityType, PageWords, List)}. */
    private static volatile boolean titleNumber =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.TITLE_NUMBER_DEFAULT);

    public static void titleNumber(boolean on) {
        titleNumber = on;
    }

    /** Whether the title-number reading is on (it also reads "NO.S1234567" as "NO." and the value, {@link PageWords}). */
    static boolean titleNumberOn() {
        return titleNumber;
    }

    /** The rows, from the top of the page, in which a card's or a document's title stands. */
    private static final int TITLE_ROWS = 3;

    /** The words that name a number on their own ("No.", "Nbr", "#"). */
    private static final Set<String> NUMBER_WORDS = Set.of("no", "nr", "nbr", "num", "number");

    /**
     * A card names its number by its title: "OPERATOR LICENSE" across the top, then "NO. S1234567" further down, often
     * with a field code before ("4d NO.") or a field after it on the row ("CLASS C"). A value whose cell holds, before
     * it, only a number word ("No.", "#"), with at most a field code, filler or the title's own words before that, has
     * the title as its label when one of the page's top rows is a label phrase of the value's kind with no number on
     * it. The title then decides before any label after the value on its row. Nothing else is labelled so.
     */
    private static Found titleNumber(EntityType kind, PageWords page, List<PageWord> value) {
        Found none = new Found(List.of(), false);
        PageWord first = value.get(0);
        List<PageWord> left = rowLeftOf(page, first, new HashSet<>(value));
        int start = 0;
        for (int i = 1; i < left.size(); i++) {
            if (cellGap(page, left.get(i - 1), left.get(i))) start = i;
        }
        List<PageWord> cell = new ArrayList<>(left.subList(start, left.size()));
        while (!cell.isEmpty() && KindLabels.key(cell.get(cell.size() - 1)).isEmpty()
                && !cell.get(cell.size() - 1).text().contains("#")) {
            cell.remove(cell.size() - 1); // a lone ":" or "-" between the number word and the value
        }
        if (cell.isEmpty()) return none;
        PageWord numberWord = cell.get(cell.size() - 1);
        if (!NUMBER_WORDS.contains(KindLabels.key(numberWord)) && !numberWord.text().strip().startsWith("#")) return none;
        Match title = titleOfKind(kind, page, first);
        if (title == null) return none;
        Set<String> titleWords = new HashSet<>();
        for (PageWord w : title.words()) titleWords.add(KindLabels.key(w));
        for (PageWord w : cell.subList(0, cell.size() - 1)) {
            String key = KindLabels.key(w);
            if (!KindLabels.fieldCode(key) && !KindLabels.filler(w) && !titleWords.contains(key)) return none;
        }
        return new Found(List.of(title), false);
    }

    /** A label phrase of {@code kind}, alone with no number on its row, in one of the page's top rows above the value. */
    private static Match titleOfKind(EntityType kind, PageWords page, PageWord first) {
        List<PageWord> byTop = page.words().stream().sorted(Comparator.comparingDouble(PageWord::top)).toList();
        List<List<PageWord>> rows = new ArrayList<>();
        for (PageWord w : byTop) {
            List<PageWord> row = rows.stream().filter(r -> PageRows.sameRow(r.get(0), w)).findFirst().orElse(null);
            if (row == null) {
                if (rows.size() == TITLE_ROWS) break;
                rows.add(row = new ArrayList<>());
            }
            row.add(w);
        }
        for (int r = 0; r < rows.size(); r++) {
            List<PageWord> row = rows.get(r);
            if (row.stream().anyMatch(w -> PageRows.sameRow(w, first)) || row.get(0).centre() >= first.top()) break;
            if (row.stream().anyMatch(PageWord::hasDigit)) continue;
            List<PageWord> sorted = row.stream().sorted(Comparator.comparingDouble(PageWord::left)).toList();
            for (Phrase phrase : KindLabels.ALL) {
                if (!phrase.kinds().contains(kind) || phrase.misreadOnly()) continue;
                int n = phrase.words().size();
                for (int i = 0; i + n <= sorted.size(); i++) {
                    boolean same = true;
                    for (int k = 0; k < n && same; k++) same = matchesAt(k, phrase.words().get(k), sorted.get(i + k));
                    if (same) {
                        // Right above when no word of the page stands between the title's row and the value's.
                        double rowBottom = row.stream().mapToDouble(w -> w.top() + w.height()).max().orElse(0);
                        boolean rightAbove = page.words().stream().noneMatch(w -> !row.contains(w)
                                && !PageRows.sameRow(w, first) && w.centre() > rowBottom && w.centre() < first.top());
                        return new Match(sorted.subList(i, i + n), rightAbove ? LabelPlace.LINE_ABOVE
                                : LabelPlace.COLUMN_HEADER, phrase.kinds());
                    }
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------------- the shape

    /** The shape of {@code valueText} for {@code kind}; {@link ValueShape#NONE} for a kind with no shape check. */
    public static ValueShape shapeOf(EntityType kind, String valueText, LocalDate today) {
        if (kind == null || valueText == null) return ValueShape.NONE;
        String t = clean(valueText);
        String digits = t.replaceAll("\\D", "");
        if ((kind == EntityType.SSN || kind == EntityType.CREDIT_CARD_NUMBER || kind == EntityType.BANK_ACCOUNT_NUMBER)
                && MASK.matcher(t).find() && digits.length() <= 4) {
            return ValueShape.MASKED;
        }
        return switch (kind) {
            case SSN -> ssn(t, digits);
            // Task 0188 (owner 3 Dec 15:25): every 9xx value of nine digits is an ITIN, whatever its group; written 3-2-4
            // in the issued ranges it is a strong shape, as an SSN is (with no label: a person).
            case ITIN -> !itinValue(t) ? ValueShape.NONE
                    : SSN_324.matcher(t).matches() && !digits.startsWith("00", 3) && !digits.endsWith("0000")
                    ? ValueShape.STRONG : ValueShape.VALID;
            case DATE_OF_BIRTH -> {
                LocalDate date = com.securedoc.platform.application.detection.service.ValueShapes.birthCentury(date(t), t,
                        today);
                yield date != null && !date.isAfter(today) && !date.isBefore(today.minusYears(120))
                        ? ValueShape.VALID : ValueShape.NONE;
            }
            case CREDIT_CARD_NUMBER -> card(t, digits);
            // D3 as decided: a valid ABA check digit is a strong shape (no range check: the decision names none).
            case BANK_ROUTING_NUMBER -> digits.length() == 9 && t.matches("[0-9 -]+") && aba(digits)
                    ? ValueShape.STRONG : ValueShape.NONE;
            // Task 0193 (design chat 3 Dec 23:48, answer A): an account has at least 5 digits; four digits alone are a
            // last four (a must-not value, as a masked one: v6-26's "Checking ****5205" with its stars lost).
            case BANK_ACCOUNT_NUMBER -> t.matches("\\d{4}") ? ValueShape.MASKED
                    : digits.length() >= 5 && digits.length() <= 17 && t.matches("[0-9 -]+")
                    ? ValueShape.VALID : ValueShape.NONE;
            case CREDIT_SCORE -> {
                if (!t.matches("\\d{3}")) yield ValueShape.NONE;
                int n = Integer.parseInt(t);
                yield n >= 300 && n <= 850 ? ValueShape.VALID : ValueShape.NONE;
            }
            case EIN -> EIN.matcher(t).matches() && digits.length() == 9 ? ValueShape.VALID : ValueShape.NONE;
            case DRIVERS_LICENSE_NUMBER -> {
                // W10 (ts1w-33, round 20261214-162642): a Washington licence (3 digits, up to 9 letters) is a licence
                // here too, as in ValueShapes: the AI's proposal under its label was held SHAPE_NOT_VALID.
                if (washingtonLicence && com.securedoc.platform.application.detection.service.ValueShapes.washingtonLicence(t)) {
                    yield ValueShape.VALID;
                }
                String compact = t.replaceAll("[^A-Za-z0-9]", "");
                long letters = compact.chars().filter(Character::isLetter).count();
                yield digits.length() >= 4 && compact.length() >= 5 && compact.length() <= 16 && letters <= 3
                        && date(t) == null ? ValueShape.VALID : ValueShape.NONE;
            }
            case PASSPORT_NUMBER -> PASSPORT.matcher(t.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT)).matches()
                    ? ValueShape.VALID : ValueShape.NONE;
            // Task 0291: a national ID number, 6 to 20 letters and digits (spaces and dashes aside), at least 2 digits,
            // not a date (a Mexican CURP has 18 characters, a Spanish DNI 8 digits and a letter).
            case NATIONAL_ID_NUMBER -> {
                String compact = t.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
                yield compact.matches("[A-Z0-9]{6,20}") && digits.length() >= 2 && date(t) == null
                        ? ValueShape.VALID : ValueShape.NONE;
            }
            case CVV -> t.matches("\\d{3,4}") ? ValueShape.VALID : ValueShape.NONE;
            case PIN -> t.matches("\\d{4,6}") ? ValueShape.VALID : ValueShape.NONE;
            default -> ValueShape.NONE;
        };
    }

    /**
     * OCR marks at the edges ("| _535-") and a stray space beside a dash ("535- 78") are not part of the value; nor is a
     * full stop after it (task 0177: a card's "03/09/1953.", a sentence's "born 01/02/1980.").
     */
    private static String clean(String valueText) {
        return valueText.strip().replaceAll("\\s+", " ")
                .replaceAll("^[|_:;,'\"\\s]+|[|_:;,'\"\\s.]+$", "")
                .replaceAll(" ?([-–]) ?", "$1");
    }

    private static ValueShape ssn(String t, String digits) {
        if (digits.length() != 9 || !t.matches("[0-9 .–-]+") || digits.charAt(0) == '9') return ValueShape.NONE;
        Matcher m = SSN_324.matcher(t);
        boolean separated = m.matches();
        return separated && issuable(digits) && !neverValid(digits) ? ValueShape.STRONG : ValueShape.VALID;
    }

    /**
     * SSA ranges: area not 000, 666 or 9xx, group not 00, serial not 0000. Task 0188 (owner 3 Dec 15:25, replaces
     * 0138): a 9xx value is an ITIN, never an SSN.
     */
    public static boolean issuable(String digits) {
        String area = digits.substring(0, 3);
        return !area.equals("000") && !area.equals("666") && area.charAt(0) != '9' && !digits.startsWith("00", 3)
                && !digits.endsWith("0000");
    }

    /**
     * Task 0188 (owner 3 Dec 15:25): nine digits that start with 9, written together or 3-2-4: an ITIN, never an SSN,
     * whatever its label ("SSN", "SSN or ITIN", none). It follows the ITIN switch only.
     */
    public static boolean itinValue(String valueText) {
        if (valueText == null) return false;
        String t = clean(valueText);
        String digits = t.replaceAll("\\D", "");
        return digits.length() == 9 && digits.charAt(0) == '9' && t.matches("[0-9 .–-]+")
                && (digits.equals(t) || SSN_324.matcher(t).matches());
    }

    /** The two best-known numbers no person holds: the card sample and the 1938 wallet insert. */
    public static boolean neverValid(String digits) {
        return digits.equals("123456789") || digits.equals("078051120");
    }

    private static ValueShape card(String t, String digits) {
        if (digits.length() < 13 || digits.length() > 19 || !t.matches("[0-9 -]+")) return ValueShape.NONE;
        boolean luhn = CardCheck.passes(digits);
        boolean issuer = issuerPrefix(digits);
        if (luhn && issuer) return ValueShape.STRONG;
        return luhn ? ValueShape.VALID : ValueShape.NONE;
    }

    /** Visa, Mastercard, Amex, Discover, UnionPay, JCB, Diners, each at its own lengths. */
    public static boolean issuerPrefix(String d) {
        int n = d.length();
        int two = Integer.parseInt(d.substring(0, 2));
        int three = Integer.parseInt(d.substring(0, 3));
        int four = Integer.parseInt(d.substring(0, 4));
        if (d.startsWith("4")) return n == 13 || n == 16 || n == 19;
        if ((two >= 51 && two <= 55) || (four >= 2221 && four <= 2720)) return n == 16;
        if (two == 34 || two == 37) return n == 15;
        if (d.startsWith("6011") || two == 65 || (three >= 644 && three <= 649) || two == 62) return n >= 16;
        if (four >= 3528 && four <= 3589) return n >= 16;
        if (two == 36 || two == 38 || (three >= 300 && three <= 305)) return n == 14;
        return false;
    }

    /** The ABA check digit of a 9-digit routing number (not all one digit). */
    public static boolean aba(String d) {
        if (d.length() != 9 || d.chars().distinct().count() == 1) return false;
        int sum = 3 * (n(d, 0) + n(d, 3) + n(d, 6)) + 7 * (n(d, 1) + n(d, 4) + n(d, 7)) + (n(d, 2) + n(d, 5) + n(d, 8));
        return sum % 10 == 0;
    }

    /** Valid first two digits of a routing number (Federal Reserve districts, thrift and electronic ranges). */
    public static boolean routingPrefix(String digits) {
        int two = Integer.parseInt(digits.substring(0, 2));
        return two <= 12 || (two >= 21 && two <= 32) || (two >= 61 && two <= 72) || two == 80;
    }

    private static int n(String d, int i) {
        return d.charAt(i) - '0';
    }

    /** A calendar date written in numbers (M/D/Y, D/M/Y, ISO) or in words ("July 17, 1971", "9 de marzo de 1980"). */
    public static LocalDate date(String t) {
        Matcher iso = ISO_DATE.matcher(t);
        if (iso.matches()) return safe(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)),
                Integer.parseInt(iso.group(3)));
        Matcher num = NUMERIC_DATE.matcher(t);
        if (num.matches()) {
            int a = Integer.parseInt(num.group(1));
            int b = Integer.parseInt(num.group(2));
            int y = Integer.parseInt(num.group(3));
            if (num.group(3).length() == 2) y += y > 30 ? 1900 : 2000;
            LocalDate d = safe(y, a, b);
            return d != null ? d : safe(y, b, a);
        }
        Matcher mf = MONTH_FIRST.matcher(t);
        if (mf.matches()) return safe(Integer.parseInt(mf.group(3)), month(mf.group(1)), Integer.parseInt(mf.group(2)));
        Matcher df = DAY_FIRST.matcher(t);
        if (df.matches()) return safe(Integer.parseInt(df.group(3)), month(df.group(2)), Integer.parseInt(df.group(1)));
        if (monthNameDashDate) {
            Matcher dd = DASHED_DAY_FIRST.matcher(t);
            if (dd.matches()) return safe(Integer.parseInt(dd.group(4)), month(dd.group(3)), Integer.parseInt(dd.group(1)));
        }
        return null;
    }

    /**
     * A date written day, month's name, year with "-" or "." between them ("01-SEP-1941", a credit report's way) is a
     * date ({@code securedoc.detection.month-name-dash-date.enabled}, default off; set at start, tests set and reset it).
     */
    private static volatile boolean monthNameDashDate =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.MONTH_NAME_DASH_DATE_DEFAULT);

    /** The date, when the value is written day, month's name, year with "-" or "." and the switch is on; else null. */
    public static LocalDate monthNameDashDate(String t) {
        if (!monthNameDashDate || t == null) return null;
        Matcher dd = DASHED_DAY_FIRST.matcher(t);
        return dd.matches() ? safe(Integer.parseInt(dd.group(4)), month(dd.group(3)), Integer.parseInt(dd.group(1))) : null;
    }

    public static void monthNameDashDate(boolean on) {
        monthNameDashDate = on;
    }

    public static boolean monthNameDashDate() {
        return monthNameDashDate;
    }

    private static int month(String name) {
        String m = name.toLowerCase(Locale.ROOT);
        String[][] names = {{"jan", "ene"}, {"feb"}, {"mar"}, {"apr", "abr"}, {"may"}, {"jun"}, {"jul"}, {"aug", "ago"},
                {"sep", "set"}, {"oct"}, {"nov"}, {"dec", "dic"}};
        for (int i = 0; i < names.length; i++) {
            for (String prefix : names[i]) if (m.startsWith(prefix)) return i + 1;
        }
        return 0;
    }

    private static LocalDate safe(int y, int m, int d) {
        try {
            return LocalDate.of(y, m, d);
        } catch (DateTimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------------- the label

    /**
     * False when no word of the page starts a label of {@code kind}: then no value of the kind on the page has its own
     * label, and a weak shape is dropped without looking further (a fast path for the rule readers).
     */
    public static boolean mayBeLabelled(EntityType kind, PageWords page) {
        java.util.Set<String> keys = new HashSet<>(page.keys());
        for (String key : page.keys()) keys.addAll(KindLabels.afterFieldCode(key)); // task 0177: "3DOB", "4dDLN"
        for (List<String> phrase : KindLabels.OWN.getOrDefault(kind, List.of())) {
            if (keys.contains(phrase.get(0))) return true;
        }
        if (kind == EntityType.DRIVERS_LICENSE_NUMBER && page.words().stream().anyMatch(w -> licenceWordHere(page, w))) {
            return true;
        }
        // DET-14: a card may carry an account label.
        return kind == EntityType.CREDIT_CARD_NUMBER && mayBeLabelled(EntityType.BANK_ACCOUNT_NUMBER, page);
    }

    /**
     * What the page shows about the value at {@code place}: its own label and a competing label of something else, by
     * position (same row before, in brackets right after, the row directly above, the column header, an ID card's field
     * code), never by character distance.
     */
    public static Evidence evidence(EntityType kind, ValueShape shape, PageWords page, ValuePlace place,
                                    boolean charactersUnsure) {
        return evidence(kind, shape, page, place, charactersUnsure, null);
    }

    /**
     * As {@link #evidence(EntityType, ValueShape, PageWords, ValuePlace, boolean)}, with the page before
     * ({@code previousPage}, null when not at hand): task 0167, a label at the foot of that page may own the first number
     * at the top of this one.
     */
    public static Evidence evidence(EntityType kind, ValueShape shape, PageWords page, ValuePlace place,
                                    boolean charactersUnsure, PageWords previousPage) {
        List<PageWord> value = page.wordsAt(place);
        if (value.isEmpty() || kind == null) return new Evidence(null, shape, null, charactersUnsure);
        // Task 0324 (owner's test 9 Dec, TS-611209): a value on a turned line (a margin note at 90°) is read on that line
        // set upright, as a straight row: its label before or after it on the line. Nothing else of the page labels it.
        TurnedLine.Upright turned = TurnedLine.of(page, value);
        if (turned != null) {
            page = turned.page();
            value = turned.value();
            previousPage = null;
        }
        Found found = sameRowBefore(kind, page, value);
        if (titleNumber && found.labels.isEmpty()) {
            Found title = titleNumber(kind, page, value);
            if (!title.labels.isEmpty()) found = title;
        }
        if (found.labels.isEmpty()) {
            Found after = afterOnRow(kind, page, value);
            if (!after.labels.isEmpty()) found = after;
        } else if (found.labels.stream().noneMatch(m -> m.kinds().contains(kind))) {
            // Task 0169 (design chat 12:06): a label in brackets right after the value that names its kind decides when
            // the value cannot be what the label before names ("Verified by phone: 2022 (last four of SSN)": four digits
            // are no phone number). When it could be both, both labels stand and a person decides (TWO_LABELS_CLAIM).
            Found after = afterOnRow(kind, page, value);
            Match bracket = after.labels.stream().filter(m -> m.place() == LabelPlace.AFTER_IN_BRACKETS
                    && m.kinds().contains(kind)).findFirst().orElse(null);
            if (bracket != null) {
                String valueText = joined(value);
                boolean fitsBefore = found.labels.stream().anyMatch(m -> fitsLabel(m, valueText));
                found = fitsBefore ? new Found(List.of(bracket, found.labels.get(0)), false)
                        : new Found(List.of(bracket), false);
            }
        }
        boolean startsCell = found.labels.isEmpty() && found.cellStart;
        if (startsCell) {
            found = above(kind, page, value);
        }
        if (found.labels.isEmpty() && startsCell) {
            found = below(page, value);
        }
        // Task 0387 part 2 (switch; fs1w 175145's accounts, NA-0047): running text wrapped before its value ("...take the
        // payment from my checking account" ending one line, the number starting the next).
        if (found.labels.isEmpty() && !turned(value)
                && (nothingOrAStrayLetter(rowLeftOf(page, value.get(0), new HashSet<>(value)))
                || (lastFourForms && kind == EntityType.SSN
                && onlyFiller(rowLeftOf(page, value.get(0), new HashSet<>(value)))))) {
            Found wrapped = wrappedFromLineAbove(kind, page, value);
            if (!wrapped.labels.isEmpty()) found = wrapped;
        }
        if (found.labels.isEmpty() && previousPage != null && firstNumberOnPage(page, value)) {
            found = previousPageFoot(kind, previousPage);
        }
        if (!found.labels.isEmpty()) found = withoutSpent(page, value, found);
        FoundLabel own = null;
        FoundLabel other = null;
        Match ownMatch = null;
        Match otherMatch = null;
        for (Match match : found.labels) {
            boolean isOwn = match.kinds().contains(kind)
                    || (kind == EntityType.CREDIT_CARD_NUMBER && shape == ValueShape.STRONG
                    && match.kinds().contains(EntityType.BANK_ACCOUNT_NUMBER)); // DET-14: a card labelled "Account Number"
            if (isOwn && own == null) {
                own = label(match.words(), match.place(), kind);
                ownMatch = match;
            } else if (!isOwn && other == null && claims(match, value)) {
                other = label(match.words(), match.place(), match.kinds().isEmpty() ? null : match.kinds().iterator().next());
                otherMatch = match;
            }
        }
        if (inFindStep() && own != null && other != null) {
            // Check 1 phase 1 (label grammar): a run of label words is one label named by its head (its last phrase).
            boolean checked = (kind == EntityType.CREDIT_CARD_NUMBER || kind == EntityType.BANK_ROUTING_NUMBER)
                    && (shape == ValueShape.VALID || shape == ValueShape.STRONG);
            if (otherMatch.kinds().isEmpty() && !checked && headOfRun(page, ownMatch, otherMatch, value)) {
                PHRASE_LOG.info("LABEL_PHRASE_HEAD_FREED kind={} head={}", kind, other.words());
                own = null;
            }
        } else if (!inFindStep() && own != null && other != null) {
            // Check 1 cause 1 A: the two labels are one phrase ("Account Ref.": own "Account", other "Ref"). Its last
            // word, the head, names the field; the word before it only qualifies it.
            // C's look 01:11: freed only when the head is a rule-out label (no kind: Ref, Reference, Contract); a head
            // naming another sensitive kind keeps today's person, and a card or routing number passing its own check is
            // never freed by a head. A freed value is logged with the words only.
            boolean checked = (kind == EntityType.CREDIT_CARD_NUMBER || kind == EntityType.BANK_ROUTING_NUMBER)
                    && (shape == ValueShape.VALID || shape == ValueShape.STRONG);
            if (otherMatch.kinds().isEmpty() && !checked && onePhrase(page, ownMatch, otherMatch)) {
                PHRASE_LOG.info("LABEL_PHRASE_HEAD_FREED kind={} head={}", kind, other.words());
                own = null;
            } else if (otherMatch.kinds().isEmpty() && onePhrase(page, otherMatch, ownMatch)) {
                // The same for the other order ("Ref Account"): only a rule-out word before the own head is set aside.
                other = null;
            }
        }
        if (own == null && scoreByItsBureau) {
            Match row = rowName(kind, page, value);
            if (row != null) {
                own = label(row.words(), row.place(), kind);
                // A header over the column names the column, not the row: the row's own name decides.
                if (otherMatch != null && otherMatch.place() != LabelPlace.SAME_ROW_BEFORE) other = null;
            }
        }
        return new Evidence(own, shape, other, charactersUnsure);
    }

    private static volatile boolean scoreByItsBureau =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SCORE_BY_ITS_BUREAU_DEFAULT);

    /**
     * Whether a value with no label of its own takes the name of its row ({@link KindLabels#ROW_NAMES}: a credit bureau
     * for its score) on a page that names its kind. Off: such a value has no label, as before.
     */
    public static void scoreByItsBureau(boolean on) {
        scoreByItsBureau = on;
    }

    public static boolean scoreByItsBureau() {
        return scoreByItsBureau;
    }

    /**
     * The row name that labels the value: a word naming whose value a row holds ("Bureau", "Equifax") on the value's own
     * row, or on the line right under it (within two line heights) when that line holds no value of the kind itself: a
     * list gives each bureau a line and its score the next. Only on a page that names the kind (one of its labels or
     * header words, "Scores" included). Null otherwise.
     */
    private static Match rowName(EntityType kind, PageWords page, List<PageWord> value) {
        List<List<String>> names = KindLabels.ROW_NAMES.getOrDefault(kind, List.of());
        if (names.isEmpty() || !namesKind(kind, page)) return null;
        PageWord first = value.get(0);
        Set<PageWord> inValue = new HashSet<>(value);
        PageWord own = rowNameIn(names, page.words().stream()
                .filter(w -> !inValue.contains(w) && PageRows.sameRow(w, first)).toList());
        if (own != null) return new Match(List.of(own), LabelPlace.SAME_ROW_BEFORE, java.util.EnumSet.of(kind));
        PageWord nearest = page.words().stream().filter(w -> w.centre() < first.top() && !PageRows.sameRow(w, first))
                .max(Comparator.comparingDouble(PageWord::centre)).orElse(null);
        if (nearest == null || first.centre() - nearest.centre() > 2 * first.height()) return null;
        List<PageWord> above = page.words().stream().filter(w -> PageRows.sameRow(w, nearest)).toList();
        // Whether a word has the kind's shape at all, as the other shape checks here ask it: no rule reads the clock.
        if (above.stream().anyMatch(w -> shapeOf(kind, w.text().replaceAll("[^0-9A-Za-z-]", ""), LocalDate.MAX)
                != ValueShape.NONE)) {
            return null;
        }
        PageWord name = rowNameIn(names, above);
        return name == null ? null : new Match(List.of(name), LabelPlace.LINE_ABOVE, java.util.EnumSet.of(kind));
    }

    /**
     * The first word of {@code row} that is one of the one-word row names, punctuation aside (and, with {@link
     * #scoreColumnRows}, digit misreads folded); null when none.
     */
    private static PageWord rowNameIn(List<List<String>> names, List<PageWord> row) {
        for (PageWord w : row) {
            String key = KindLabels.key(w);
            String letters = key.replaceAll("[^a-z]", "");
            // A digit OCR read for a look-alike letter ("Exper1an", "TransUni0n") is folded back, as labels are.
            String asI = scoreColumnRows ? KindLabels.lettersFor(key, 'i').replaceAll("[^a-z]", "") : letters;
            String asL = scoreColumnRows ? KindLabels.lettersFor(key, 'l').replaceAll("[^a-z]", "") : letters;
            for (List<String> name : names) {
                if (name.size() == 1 && (name.get(0).equals(letters) || name.get(0).equals(asI) || name.get(0).equals(asL))) {
                    return w;
                }
            }
        }
        return null;
    }

    /** True when the page holds one of the kind's own labels, or one of its header words (or that word's plural). */
    private static boolean namesKind(EntityType kind, PageWords page) {
        List<PageWord> words = page.words();
        for (int i = 0; i < words.size(); i++) {
            Phrase phrase = phraseEndingAt(words, i);
            if (phrase != null && phrase.kinds().contains(kind)) return true;
            String letters = KindLabels.key(words.get(i)).replaceAll("[^a-z]", "");
            for (List<String> header : KindLabels.HEADER_ONLY.getOrDefault(kind, List.of())) {
                if (header.size() == 1 && (letters.equals(header.get(0)) || letters.equals(header.get(0) + "s"))) {
                    return true;
                }
            }
        }
        return false;
    }


    private static final org.slf4j.Logger PHRASE_LOG = org.slf4j.LoggerFactory.getLogger(OwnLabelRule.class);


    /**
     * The label grammar (find step only): {@code modifier} and {@code head} are one run, the head naming the field, only when all hold:
     * <ul>
     *   <li>the modifier is one bare word, a label on its own being two fields ("Account number Member number");</li>
     *   <li>it ends right before the head on one line ({@link #onePhrase}: no slash, word, or line between);</li>
     *   <li>the gap between them is word spacing on a page with word places (no cell gap, not far right);</li>
     *   <li>the head is the label nearest the value: after the value on its row, or over the value on a caption line.</li>
     * </ul>
     * Otherwise both labels stand, as today.
     */
    private static boolean headOfRun(PageWords page, Match modifier, Match head, List<PageWord> value) {
        if (modifier == null || head == null || modifier.words().size() != 1 || head.words().isEmpty()) return false;
        if (!page.boxesKnown() || !onePhrase(page, modifier, head)) return false;
        PageWord a = modifier.words().get(0);
        PageWord b = head.words().get(0);
        if (cellGap(page, a, b) || farRight(a, b)) return false;
        return switch (head.place()) {
            case AFTER_ON_ROW -> modifier.place() == LabelPlace.AFTER_ON_ROW;
            case LINE_ABOVE, COLUMN_HEADER -> {
                double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(0);
                double x1 = value.stream().mapToDouble(PageWord::right).max().orElse(0);
                double skew = value.get(0).height() * 0.5;
                double hl = head.words().get(0).left();
                double hr = head.words().get(head.words().size() - 1).right();
                yield Math.min(hr, x1 + skew) > Math.max(hl, x0 - skew);
            }
            default -> false;
        };
    }

    /**
     * Check 1 phase 1: the label grammar and the misread table act only inside the find step (C's must, 15 Dec 08:20):
     * {@link #inFindStep} is set around detection's own reading of a document; anywhere else (the final check, the second
     * check, any new caller or thread) today's label reading applies. A lost flag means today's behaviour.
     */
    private static final ThreadLocal<Boolean> FIND_STEP = new ThreadLocal<>();

    /** Runs {@code body} as the find step: the phase-1 switches act inside it. */
    public static <T> T inFindStep(java.util.function.Supplier<T> body) {
        Boolean before = FIND_STEP.get();
        FIND_STEP.set(Boolean.TRUE);
        try {
            return body.get();
        } finally {
            if (before == null) FIND_STEP.remove();
            else FIND_STEP.set(before);
        }
    }

    static boolean inFindStep() {
        return Boolean.TRUE.equals(FIND_STEP.get());
    }








    /** {@code first} ends right before {@code second} starts on one line: only blanks, and a full stop or colon after it. */
    private static boolean onePhrase(PageWords page, Match first, Match second) {
        if (first == null || second == null || first.words().isEmpty() || second.words().isEmpty()) return false;
        int from = first.words().get(first.words().size() - 1).end();
        int to = second.words().get(0).start();
        String text = page.text();
        if (from < 0 || to <= from || to > text.length()) return false;
        return text.substring(from, to).matches("[.:]?[ \\t]+");
    }

    /**
     * Task 0174 (design chat 16:45): does a label of something else claim the value? A rule-out label (no kind: Ref,
     * Loan #, ISS, phone, an address line; E2) claims whatever it labels. A label of another sensitive kind claims the
     * value only when the value fits that kind ({@link #fitsKind}): a date is never a licence number, so the card's
     * "DRIVER LICENSE" title over a date of birth is not that date's label, and the value is judged on its own.
     */
    private static boolean claims(Match label, List<PageWord> value) {
        if (label.kinds().isEmpty()) return true;
        String text = joined(value);
        return label.kinds().stream().anyMatch(k -> fitsKind(k, text));
    }

    /** The kinds {@link #shapeOf} has a shape check for; a label of any other kind claims its value as before. */
    private static final Set<EntityType> SHAPE_CHECKED = java.util.EnumSet.of(EntityType.SSN, EntityType.ITIN,
            EntityType.DATE_OF_BIRTH, EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ROUTING_NUMBER,
            EntityType.BANK_ACCOUNT_NUMBER, EntityType.CREDIT_SCORE, EntityType.EIN, EntityType.DRIVERS_LICENSE_NUMBER,
            EntityType.PASSPORT_NUMBER, EntityType.NATIONAL_ID_NUMBER, EntityType.CVV, EntityType.PIN);

    /**
     * Task 0174: could {@code valueText} be a value of {@code kind}? A kind with no shape check: yes. A date of birth: any
     * calendar date (whatever today is). Otherwise a valid, strong or masked shape ({@link #shapeOf}).
     */
    static boolean fitsKind(EntityType kind, String valueText) {
        if (!SHAPE_CHECKED.contains(kind)) return true;
        if (kind == EntityType.DATE_OF_BIRTH) return date(clean(valueText)) != null;
        return shapeOf(kind, valueText, LocalDate.MAX) != ValueShape.NONE;
    }

    private static final Set<String> PHONE_WORDS = Set.of("phone", "telephone", "tel", "fax", "mobile", "cell");
    private static final Set<String> ZIP_WORDS = Set.of("zip", "postal");
    private static final Set<String> DATE_WORDS = Set.of("date", "dated", "issued", "issue", "iss", "exp", "expires",
            "expiry", "expiration", "valid", "signed", "effective", "due", "closing", "statement", "payment");
    private static final Pattern YEAR = Pattern.compile("^(19|20)\\d{2}$");

    /**
     * Task 0169: could the value be what this label names? A label of a kind: always (it is that kind's own label). A
     * label of something else with a shape we can test: a phone label takes 7 or more digits, a zip label 5 or 9, a date
     * label a date or a year. Any other label of something else: yes, so the value goes to a person rather than being
     * decided by the bracket after it.
     */
    private static boolean fitsLabel(Match label, String valueText) {
        if (!label.kinds().isEmpty()) return true;
        Set<String> words = new HashSet<>();
        label.words().forEach(w -> words.add(KindLabels.key(w)));
        String digits = valueText.replaceAll("\\D", "");
        if (words.stream().anyMatch(PHONE_WORDS::contains)) return digits.length() >= 7;
        if (words.stream().anyMatch(ZIP_WORDS::contains)) return digits.length() == 5 || digits.length() == 9;
        if (words.stream().anyMatch(DATE_WORDS::contains)) {
            String t = valueText.strip();
            return date(t) != null || YEAR.matcher(t).matches();
        }
        return true;
    }

    /** Labels found at one place; {@code cellStart}: nothing labels the value on its row and it starts its own cell. */
    private record Found(List<Match> labels, boolean cellStart) {
    }

    /** A label found for the value, with the kinds its phrase names. */
    private record Match(List<PageWord> words, LabelPlace place, Set<EntityType> kinds) {
    }

    /**
     * The words left of {@code first} on its row, reading left to right. The row is followed word by word: each word is
     * on the same row as its right-hand neighbour ({@link PageRows#sameRow}), so a scan's slope along a long line does
     * not cut the row (a label twelve words to the left may sit a line-height higher than the value). Words are ordered
     * by their left edges: OCR may stretch a word's box over its neighbours (Tesseract 5.3.4 boxed "Passport" in
     * "Passport No. A72556121" over "No." and into the number), and a stretched right edge must not hide a word.
     */
    private static List<PageWord> rowLeftOf(PageWords page, PageWord first, Set<PageWord> inValue) {
        List<PageWord> candidates = page.words().stream()
                .filter(w -> !inValue.contains(w) && w.left() < first.left())
                .sorted(Comparator.comparingDouble(PageWord::left).reversed()).toList();
        List<PageWord> row = walkRow(candidates, first, true);
        Collections.reverse(row);
        return row;
    }

    /** A score model's number: 1 to 10, maybe with ".0" ("FICO 2", "VantageScore 4.0"). */
    private static final Pattern SCORE_MODEL_NUMBER = Pattern.compile("(?:10|[1-9])(?:\\.0)?");

    /**
     * The word at {@code i} is the number of the score model a credit score label right before it names ("FICO 2 696",
     * "Vantage 3 702"): part of that label, so the row's label reaches the score. Only with the switch on, only for a
     * credit score.
     */
    private static boolean scoreModelNumber(EntityType kind, List<PageWord> left, int i) {
        if (!scoreModelNumber || kind != EntityType.CREDIT_SCORE || i == 0
                || !SCORE_MODEL_NUMBER.matcher(left.get(i).text().strip()).matches()) {
            return false;
        }
        Phrase before = phraseEndingAt(left, i - 1);
        if (before == null) before = gluedPhrase(left.get(i - 1));
        return before != null && before.kinds().contains(EntityType.CREDIT_SCORE);
    }

    /**
     * A score model's number between a credit score label and the score is part of the label
     * ({@code securedoc.detection.score-model-number.enabled}, default off; set at start, tests set and reset it).
     */
    private static volatile boolean scoreModelNumber =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SCORE_MODEL_NUMBER_DEFAULT);

    public static void scoreModelNumber(boolean on) {
        scoreModelNumber = on;
    }

    /** Task 0247: a ZIP code, five digits or five and four. */
    private static final java.util.regex.Pattern ZIP = java.util.regex.Pattern.compile("\\d{5}(?:-\\d{4})?");

    /**
     * Task 0247 (P5, design chat 6 Dec 03:38): a misread-only label ("pl", "d1": OCR's readings of a card's "DL") right
     * after a word ending in a comma, before a ZIP-shaped value, is an address's state ("Destin, FL 32541" read as
     * "Destin, PL 32541"), not a licence label.
     */
    static boolean addressState(Phrase phrase, List<PageWord> left, int startIndex, List<PageWord> value) {
        if (!phrase.misreadOnly() || startIndex == 0 || !left.get(startIndex - 1).text().endsWith(",")) return false;
        StringBuilder joined = new StringBuilder();
        for (PageWord w : value) joined.append(w.text());
        return ZIP.matcher(joined.toString().strip()).matches();
    }

    private static Found sameRowBefore(EntityType kind, PageWords page, List<PageWord> value) {
        PageWord first = value.get(0);
        Set<PageWord> inValue = new HashSet<>(value);
        List<PageWord> left = rowLeftOf(page, first, inValue);
        boolean cellStart = left.isEmpty() || cellGap(page, left.get(left.size() - 1), first);
        int i = left.size() - 1;
        boolean border = false;
        boolean onlyQualifiers = true; // check 1 phase 1: nothing but filler between this word and the value
        while (i >= 0) {
            Phrase phrase = phraseEndingAt(left, i);
            int span = phrase == null ? 0 : phrase.words().size();
            if (phrase == null && (phrase = gluedPhrase(left.get(i))) != null) span = 1;
            if (phrase == null && licenceWordHere(page, left.get(i))) {
                phrase = new Phrase(List.of(KindLabels.key(left.get(i))), Set.of(EntityType.DRIVERS_LICENSE_NUMBER));
                span = 1;
            }
            if (phrase == null && (phrase = vouchedLabel(page, left, i)) != null) span = 1;
            if (phrase != null) {
                int startIndex = i - span + 1;
                LabelPlace place = startIndex > 0 && KindLabels.fieldCode(KindLabels.key(left.get(startIndex - 1)))
                        || KindLabels.gluedFieldCode(left.get(startIndex), phrase.words().get(0))
                        ? LabelPlace.ID_FIELD_CODE : LabelPlace.SAME_ROW_BEFORE;
                if (place == LabelPlace.SAME_ROW_BEFORE && addressState(phrase, left, startIndex, value)) {
                    return new Found(List.of(), cellStart || border);
                }
                // Task 0387 (switch; fs1w-34, NA-0046): a label of another kind far left of the value on its row heads
                // another column ("Expiration", left of a CVV under its own "Security code" on a two-column card form).
                // It gives way only to the value's own label right above it; with none there it still claims the value.
                if (place == LabelPlace.SAME_ROW_BEFORE && !phrase.kinds().contains(kind)
                        && farRight(left.get(i), first)) {
                    // Only the line right above (C's second look; design chat 21:12): a column header further up
                    // does not beat the row's own label on its left.
                    List<Match> up = above(kind, page, value).labels.stream()
                            .filter(m -> m.place() == LabelPlace.LINE_ABOVE && m.kinds().contains(kind))
                            .filter(m -> !aboveCaptionOnly || standsAlone(page, m.words())).toList();
                    if (!up.isEmpty()) return new Found(up, false);
                }
                return new Found(List.of(new Match(left.subList(startIndex, i + 1), place, phrase.kinds())), false);
            }
            PageWord w = left.get(i);
            if (w.text().equals("|")) {
                // A table's cell border: a row header further left still labels the row ("Date of Birth | 01/15/1980");
                // blocked after it, the value starts its own cell and its column header may label it.
                border = true;
                i--;
                continue;
            }
            if (KindLabels.filler(w) || sameKindValue(kind, w)) {
                if (!KindLabels.filler(w)) onlyQualifiers = false;
                i--;
                continue;
            }
            if (scoreModelNumber(kind, left, i)) {
                onlyQualifiers = false;
                i--;
                continue;
            }
            return new Found(List.of(), cellStart || border);
        }
        return new Found(List.of(), true);
    }

    /**
     * Task 0167: a label right after the value on its row, with only filler between ("is", "is the", "was", "=", ":",
     * brackets, "last four of"). It counts when it closes a bracket or no number follows it on the row; a label followed
     * by a number starts the next field ("123-45-6789 Date of Birth 01/02/1980").
     */
    private static Found afterOnRow(EntityType kind, PageWords page, List<PageWord> value) {
        PageWord last = value.get(value.size() - 1);
        // Never across a sentence end: "range 300 to 850. Your credit score can change" (the label is the next sentence's).
        if (SENTENCE_END.matcher(last.text()).find()) return new Found(List.of(), false);
        List<PageWord> right = rowRightOf(page, last, new HashSet<>(value));
        // Task 0368 (switch): a word that starts far right of the value heads another column ("Mobile" over the phone
        // below it, beside a date of birth under its own "Date of Birth"): another kind's label there is no label after
        // this value. The value's own label far right still counts (C's second look: a right-aligned "Account Number"
        // must not turn a weak value's cover into a drop; an own label never covers a value as another kind).
        boolean far = !right.isEmpty() && farRight(last, right.get(0));
        int j = 0;
        while (j < right.size() && KindLabels.FILLER.contains(KindLabels.key(right.get(j)))
                && (!right.get(j).hasDigit() || KindLabels.key(right.get(j)).equals("4"))) { // "last 4 of SSN"
            if (SENTENCE_END.matcher(right.get(j).text()).find()) return new Found(List.of(), false);
            j++;
        }
        Phrase phrase = phraseStartingAt(right, j);
        if (phrase == null || phrase.misreadOnly()) return new Found(List.of(), false);
        int end = j + phrase.words().size() - 1;
        // Check 1 phase 1 (label grammar, find step only): the run read on to its head ("Account Ref." after an invoice
        // number, ts1w-57): the next phrase right after a one-word phrase is the run's head; both go to the evidence,
        // which reads them as one label (headOfRun).
        Phrase head = null;
        int headEnd = end;
        if (inFindStep() && phrase.words().size() == 1 && end + 1 < right.size()) {
            head = phraseStartingAt(right, end + 1);
            // Only a run the grammar decides: an own-kind word followed by a rule-out head. Any other pair after the
            // value is read by its first phrase.
            boolean ruleOutHead = head != null && head.kinds().isEmpty() && phrase.kinds().contains(kind);
            if (ruleOutHead && !head.misreadOnly()) headEnd = end + head.words().size();
            else head = null;
        }
        if (head != null) {
            boolean numberAfterRun = right.subList(headEnd + 1, right.size()).stream().anyMatch(PageWord::hasDigit);
            boolean bracketRun = right.get(0).text().startsWith("(") && right.get(headEnd).text().contains(")");
            if (!bracketRun && !numberAfterRun && !(far && !phrase.kinds().contains(kind) && !head.kinds().contains(kind))) {
                return new Found(List.of(new Match(right.subList(j, end + 1), LabelPlace.AFTER_ON_ROW, phrase.kinds()),
                        new Match(right.subList(end + 1, headEnd + 1), LabelPlace.AFTER_ON_ROW, head.kinds())), false);
            }
        }
        if (slashedLabelAfterValue) {
            Found joined = slashJoined(page, right, j, end, phrase);
            if (joined != null) return joined;
        }
        boolean bracket = right.get(0).text().startsWith("(") && right.get(end).text().contains(")");
        boolean numberAfter = right.subList(end + 1, right.size()).stream().anyMatch(PageWord::hasDigit);
        if (!bracket && numberAfter) return new Found(List.of(), false);
        if (far && !phrase.kinds().contains(kind)) return new Found(List.of(), false);
        LabelPlace place = bracket ? LabelPlace.AFTER_IN_BRACKETS : LabelPlace.AFTER_ON_ROW;
        return new Found(List.of(new Match(right.subList(j, end + 1), place, phrase.kinds())), false);
    }

    private static volatile boolean slashedLabelAfterValue =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SLASHED_LABEL_AFTER_VALUE_DEFAULT);

    /**
     * Whether a label after the value that a slash joins to a second label ("(Account / Contract)") brings both labels
     * to the evidence. Default on.
     */
    public static void slashedLabelAfterValue(boolean on) {
        slashedLabelAfterValue = on;
    }

    /**
     * The label after the value and the label a slash joins to it ("Account / Contract", "Account/ Contract", "Account
     * /Contract"), both as found after the value: a caption that names two things labels the value with both, so a label
     * naming another thing as well is never proof alone and a person decides (the same caption on the line above is read
     * the same way). Null when no second label follows the slash, or when a number follows it in its cell (the words then
     * start the next field); a number in another column of the row does not count.
     */
    private static Found slashJoined(PageWords page, List<PageWord> right, int j, int end, Phrase phrase) {
        int second;
        if (right.get(end).text().endsWith("/")) second = end + 1;
        else if (end + 1 < right.size() && right.get(end + 1).text().equals("/")) second = end + 2;
        else if (end + 1 < right.size() && right.get(end + 1).text().startsWith("/")) second = end + 1;
        else return null;
        if (second >= right.size()) return null;
        Phrase other = phraseStartingAt(right, second);
        if (other == null || other.misreadOnly()) return null;
        int secondEnd = second + other.words().size() - 1;
        for (int k = secondEnd + 1; k < right.size() && !cellGap(page, right.get(k - 1), right.get(k)); k++) {
            if (right.get(k).hasDigit()) return null;
        }
        boolean bracket = right.get(0).text().startsWith("(") && right.get(secondEnd).text().contains(")");
        LabelPlace place = bracket ? LabelPlace.AFTER_IN_BRACKETS : LabelPlace.AFTER_ON_ROW;
        return new Found(List.of(new Match(right.subList(j, end + 1), place, phrase.kinds()),
                new Match(right.subList(second, secondEnd + 1), place, other.kinds())), false);
    }

    /**
     * The words right of {@code last} on its row, reading left to right, followed word by word as in rowLeftOf, and
     * ordered by left edges as there (a value's or word's stretched box must not hide the word after it).
     */
    private static List<PageWord> rowRightOf(PageWords page, PageWord last, Set<PageWord> inValue) {
        List<PageWord> candidates = page.words().stream()
                .filter(w -> !inValue.contains(w) && w.left() > last.left())
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        return walkRow(candidates, last, false);
    }

    /**
     * The row followed word by word from {@code from}, through {@code candidates} in walk order (leftward: by left edge,
     * right to left). Task 0176 (the v6d-26 leak): words stacked in the same columns, overlapping across but not on one
     * row with each other, can't both be on this row: of a stack, the word whose centre is nearest the row joins and the
     * others are left out. On v6d-26's skewed paystub OCR boxed the row above's "Employee" two lines tall; it just met
     * the centre rule and came before the value's own label "SSN" (its left edge 0.002 further right), and the walk then
     * followed the wrong row. Words on one row that overlap (a stretched OCR box, LV-268) are no stack.
     */
    private static List<PageWord> walkRow(List<PageWord> candidates, PageWord from, boolean leftward) {
        List<PageWord> row = new ArrayList<>();
        Set<PageWord> passed = new HashSet<>();
        PageWord current = from;
        for (int i = 0; i < candidates.size(); i++) {
            PageWord w = candidates.get(i);
            boolean beyond = leftward ? w.left() < current.left() : w.left() > current.left();
            if (passed.contains(w) || !beyond || !PageRows.sameRow(w, current)) continue;
            PageWord best = w;
            for (int j = i + 1; j < candidates.size(); j++) {
                PageWord other = candidates.get(j);
                if (passed.contains(other) || !across(other, w) || PageRows.sameRow(other, w)) continue;
                passed.add(other);
                boolean otherBeyond = leftward ? other.left() < current.left() : other.left() > current.left();
                if (otherBeyond && PageRows.sameRow(other, current) && centreGap(other, current) < centreGap(best, current)) {
                    best = other;
                }
            }
            passed.add(w);
            row.add(best);
            // Task 0189 (v6d-25, real-16): a mark with no letter or digit (a table border "|", a slash) joins the row but
            // is never the word the next one is held against: OCR boxes a border thin and off the row's centre, and the
            // label beyond it ("ABA / Routing |", "Social Security No. |", "Date of Birth" past a border of the row below)
            // was then no longer on its row.
            if (best.text().chars().anyMatch(Character::isLetterOrDigit)) current = best;
        }
        return row;
    }

    /** Task 0176: the two boxes share some width. */
    private static boolean across(PageWord a, PageWord b) {
        return a.left() < b.left() + b.width() && b.left() < a.left() + a.width();
    }

    private static double centreGap(PageWord a, PageWord b) {
        return Math.abs((a.top() + a.height() / 2) - (b.top() + b.height() / 2));
    }

    /**
     * Task 0167: the value is the first number on its page (numbers on the page's first row, a running header, aside):
     * the top of the page, where a label at the foot of the page before may go on.
     */
    private static boolean firstNumberOnPage(PageWords page, List<PageWord> value) {
        List<PageWord> words = page.words();
        if (words.isEmpty()) return false;
        PageWord top = words.get(0);
        for (PageWord w : words) {
            if (value.contains(w)) return true;
            if (w.hasDigit() && !PageRows.sameRow(w, top)) return false;
        }
        return false;
    }

    /**
     * Task 0167: the last label on the page before owns the value when it is the kind's label and no value of the kind
     * follows it on that page ("The borrower's date of birth follows" / next page "04/05/1961"). Nothing else crosses.
     */
    private static Found previousPageFoot(EntityType kind, PageWords previousPage) {
        List<PageWord> words = previousPage.words();
        for (int i = words.size() - 1; i >= 0; i--) {
            Phrase phrase = phraseEndingAt(words, i);
            if (phrase == null || phrase.misreadOnly()) continue;
            if (!phrase.kinds().contains(kind)) return new Found(List.of(), false);
            for (int k = i + 1; k < words.size(); k++) {
                if (sameKindValue(kind, words.get(k))) return new Found(List.of(), false);
                if (kind == EntityType.DATE_OF_BIRTH && k + 2 < words.size()
                        && date(joined(words.subList(k, k + 3))) != null) {
                    return new Found(List.of(), false);
                }
            }
            List<PageWord> label = words.subList(i - phrase.words().size() + 1, i + 1);
            return new Found(List.of(new Match(label, LabelPlace.PREVIOUS_PAGE, phrase.kinds())), false);
        }
        return new Found(List.of(), false);
    }

    /** The caption on the row directly above, or the column header further up (E10), the cells between holding values. */
    private static Found above(EntityType kind, PageWords page, List<PageWord> value) {
        PageWord first = value.get(0);
        double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(first.left());
        double x1 = value.stream().mapToDouble(PageWord::right).max().orElse(first.right());
        double skew = page.boxesKnown() ? first.height() * 0.5 : 0; // a scan's tilt moves a column a little
        Set<PageWord> inValue = new HashSet<>(value);
        List<PageWord> aboveWords = page.words().stream()
                .filter(w -> !inValue.contains(w) && !PageRows.sameRow(w, first) && w.centre() < first.top())
                .sorted(Comparator.comparingDouble(PageWord::centre).reversed()).toList();
        Set<PageWord> seen = new HashSet<>();
        int rowIndex = 0;
        int emptyCells = 0;
        boolean crossedLabelledRow = false;
        for (PageWord anchor : aboveWords) {
            if (seen.contains(anchor)) continue;
            List<PageWord> row = aboveWords.stream().filter(w -> !seen.contains(w) && PageRows.sameRow(w, anchor))
                    .sorted(Comparator.comparingDouble(PageWord::left)).toList();
            seen.addAll(row);
            List<Match> labels = choose(page, hitsIn(page, row, rowIndex == 0 ? LabelPlace.LINE_ABOVE
                    : LabelPlace.COLUMN_HEADER), first, x0 - skew, x1 + skew);
            // Task 0325 (a): a label word inside running text further up ("..., born March 9, 1985, acknowledges") heads
            // no column, so it labels no value below it.
            if (rowIndex > 0) labels = labels.stream().filter(m -> !inRunningText(page, row, m.words())).toList();
            if (columnHeaderWords) labels = withHeaderWord(kind, page, row, rowIndex, labels, x0 - skew, x1 + skew);
            // Task 0189 (real-21): past a value with its own label on its row ("DL V661-160-28-721-3" on an ID card), the
            // words further up are no header of a column of values: a label of something else there ("DRIVER LICENSE",
            // the card's title) claims nothing. A label of the value's own kind still counts, so no own label is lost.
            if (crossedLabelledRow) labels = labels.stream().filter(m -> m.kinds().contains(kind)).toList();
            if (!labels.isEmpty()) return new Found(labels, false);
            List<PageWord> cell = cellOver(page, row, x0 - skew, x1 + skew);
            if (cell.isEmpty()) {
                // An empty cell in the column; past two in a row the value has no column above it.
                if (++emptyCells > MAX_EMPTY_CELLS) return new Found(List.of(), false);
                rowIndex++;
                continue;
            }
            emptyCells = 0;
            boolean values = cell.stream().allMatch(w -> w.hasDigit() || KindLabels.filler(w));
            if (!values) return new Found(List.of(), false);
            if (labelledOnItsRow(row, cell.get(0))) crossedLabelledRow = true;
            rowIndex++;
        }
        return new Found(List.of(), false);
    }

    /**
     * {@code securedoc.detection.column-header-words.enabled} (default off): in {@link #above}, a header word of the
     * value's own kind ({@link KindLabels#HEADER_ONLY}: "Score") in the cell over the value's column labels it, as a
     * full label there would. It only ever adds a label of the value's own kind, so it never takes a value away from
     * another rule; the walk up the column, and where it stops, stay {@link #above}'s.
     */
    private static volatile boolean columnHeaderWords =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.COLUMN_HEADER_WORDS_DEFAULT);

    /** Switches it (the detection service's wiring at start; tests set and reset it). */
    public static void columnHeaderWords(boolean on) {
        columnHeaderWords = on;
    }

    /**
     * The labels found on this row of the column, with the value's own header word added when the cell over the value
     * holds one and no digit (a cell with a digit is a value of the column, not its header). A header word inside running
     * text further up heads no column.
     */
    private static List<Match> withHeaderWord(EntityType kind, PageWords page, List<PageWord> row, int rowIndex,
                                              List<Match> labels, double x0, double x1) {
        List<List<String>> headerWords = KindLabels.HEADER_ONLY.getOrDefault(kind, List.of());
        if (headerWords.isEmpty() || labels.stream().anyMatch(m -> m.kinds().contains(kind))) return labels;
        List<PageWord> cell = cellOver(page, row, x0, x1);
        if (cell.isEmpty() || cell.stream().anyMatch(PageWord::hasDigit)) return labels;
        for (List<String> phrase : headerWords) {
            for (int i = 0; i + phrase.size() <= cell.size(); i++) {
                boolean same = true;
                for (int k = 0; k < phrase.size() && same; k++) same = matchesAt(k, phrase.get(k), cell.get(i + k));
                if (!same) continue;
                List<PageWord> header = List.copyOf(cell.subList(i, i + phrase.size()));
                if (rowIndex > 0 && inRunningText(page, row, header)) return labels;
                List<Match> with = new ArrayList<>(labels);
                with.add(new Match(header, rowIndex == 0 ? LabelPlace.LINE_ABOVE : LabelPlace.COLUMN_HEADER,
                        java.util.EnumSet.of(kind)));
                return with;
            }
        }
        return labels;
    }

    /**
     * Task 0191: the captions a signature block prints under its lines. They label only from below (a separate list, so a
     * row's label before a value is read as before); none names a sensitive kind.
     */
    private static final List<List<String>> CAPTIONS_BELOW = List.of(List.of("date"), List.of("date", "signed"),
            List.of("signature"), List.of("signature", "date"), List.of("print", "name"), List.of("printed", "name"),
            List.of("name"), List.of("title"));

    /** Task 0191: the label phrase made of exactly these words, or null. */
    private static Phrase phraseSpanning(List<PageWord> words) {
        for (Phrase phrase : KindLabels.ALL) {
            if (phrase.words().size() != words.size() || phrase.misreadOnly()) continue;
            boolean same = true;
            for (int k = 0; k < words.size() && same; k++) same = matchesAt(k, phrase.words().get(k), words.get(k));
            if (same) return phrase;
        }
        return null;
    }

    /** Task 0191: a caption may stand at most this many value heights below the value's bottom. */
    static final double CAPTION_BELOW_GAP = 1.5;

    /**
     * Task 0191 (v6d-16): a value that starts its own cell, nothing labelling it on its row or above, written on a line
     * whose caption is printed directly below it: the nearest row under the value, no more than {@link
     * #CAPTION_BELOW_GAP} value heights down, whose cell over the value holds a label and nothing else. A label of a kind
     * ("Date of Birth") is the value's own or another kind's; a signature block's caption ({@link #CAPTIONS_BELOW}: "Date",
     * "Date signed") is a label of something else, so a date on that line is a signing date. A cell with anything more (a
     * value, the next field's label with its value) is no caption.
     */
    private static Found below(PageWords page, List<PageWord> value) {
        if (!page.boxesKnown()) return new Found(List.of(), false);
        PageWord first = value.get(0);
        double x0 = value.stream().mapToDouble(PageWord::left).min().orElse(first.left());
        double x1 = value.stream().mapToDouble(PageWord::right).max().orElse(first.right());
        double bottom = value.stream().mapToDouble(PageWord::bottom).max().orElse(first.bottom());
        double height = value.stream().mapToDouble(PageWord::height).max().orElse(first.height());
        double skew = first.height() * 0.5;
        Set<PageWord> inValue = new HashSet<>(value);
        PageWord anchor = page.words().stream()
                .filter(w -> !inValue.contains(w) && !PageRows.sameRow(w, first) && w.centre() > bottom)
                .filter(w -> Math.min(w.right(), x1 + skew) > Math.max(w.left(), x0 - skew))
                .min(Comparator.comparingDouble(PageWord::top)).orElse(null);
        if (anchor == null || anchor.top() - bottom > CAPTION_BELOW_GAP * height) return new Found(List.of(), false);
        List<PageWord> row = page.words().stream().filter(w -> !inValue.contains(w) && PageRows.sameRow(w, anchor))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        List<PageWord> cell = cellOver(page, row, x0 - skew, x1 + skew).stream()
                .filter(w -> !w.text().equals("|")).toList();
        if (cell.isEmpty() || cell.stream().anyMatch(PageWord::hasDigit)) return new Found(List.of(), false);
        Phrase phrase = phraseSpanning(cell);
        if (phrase != null) {
            return new Found(List.of(new Match(cell, LabelPlace.CAPTION_BELOW, phrase.kinds())), false);
        }
        if (cell.size() == 1 && (phrase = gluedPhrase(cell.get(0))) != null) {
            return new Found(List.of(new Match(cell, LabelPlace.CAPTION_BELOW, phrase.kinds())), false);
        }
        List<String> keys = cell.stream().map(KindLabels::key).toList();
        if (CAPTIONS_BELOW.contains(keys)) {
            return new Found(List.of(new Match(cell, LabelPlace.CAPTION_BELOW, java.util.EnumSet.noneOf(EntityType.class))),
                    false);
        }
        return new Found(List.of(), false);
    }

    /**
     * Task 0189: a label ends right before {@code first} on its row, with only filler or a table border between (as
     * {@link #sameRowBefore} reads a row).
     */
    private static boolean labelledOnItsRow(List<PageWord> row, PageWord first) {
        List<PageWord> left = row.subList(0, row.indexOf(first));
        for (int i = left.size() - 1; i >= 0; i--) {
            if (phraseEndingAt(left, i) != null || gluedPhrase(left.get(i)) != null) return true;
            PageWord w = left.get(i);
            if (!w.text().equals("|") && !KindLabels.filler(w)) return false;
        }
        return false;
    }



    /** Task 0368: the widest gap, in the value's heights, between a value and a label after it on its row. */
    static final double NEAR_LABEL_HEIGHTS = 3;






    /**
     * Task 0387 part 2: the line right above the value (at most 1.5 of its heights up), read to its end: a label phrase of
     * this value's own kind ending it, with only filler after it, starting right of the value (a label over the value is
     * {@link #above}'s), labels the value. Only the value's own kind: a label of something else there claims nothing.
     */
    private static Found wrappedFromLineAbove(EntityType kind, PageWords page, List<PageWord> value) {
        PageWord first = value.get(0);
        Set<PageWord> inValue = new HashSet<>(value);
        PageWord nearest = page.words().stream()
                .filter(w -> !inValue.contains(w) && !PageRows.sameRow(w, first) && w.centre() < first.top()
                        && first.top() - w.bottom() < WRAP_GAP_HEIGHTS * first.height())
                .max(Comparator.comparingDouble(PageWord::centre)).orElse(null);
        if (nearest == null) return new Found(List.of(), false);
        List<PageWord> row = page.words().stream().filter(w -> !inValue.contains(w) && PageRows.sameRow(w, nearest))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        int i = row.size() - 1;
        while (i >= 0 && KindLabels.filler(row.get(i)) && !row.get(i).hasDigit()) i--;
        if (i < 0) return new Found(List.of(), false);
        Phrase phrase = phraseEndingAt(row, i);
        if (phrase == null || phrase.misreadOnly() || !phrase.kinds().contains(kind)) return new Found(List.of(), false);
        int start = i - phrase.words().size() + 1;
        if (row.get(start).left() <= value.get(value.size() - 1).right()) return new Found(List.of(), false);
        return new Found(List.of(new Match(row.subList(start, i + 1), LabelPlace.LINE_ABOVE, phrase.kinds())), false);
    }



    /**
     * W10 (ts1w-02's DE disclosure, a dot-matrix scan: "... driver licence DL" ending one line, "P <licence>" the next,
     * the "P" most likely a misread "#"): wrapped-label needs nothing left of the value on its row, but
     * one single letter there is no obstacle; a mark ("|", "#", ":"), a digit or a longer word still is. The letter is
     * never part of the value. Replay (2,622 page traces): of the 3 rows with one character before a value under a
     * label-ending row, only this one has a letter (the other two, a routing number and a company ID, have "|").
     */
    /** Only filler words ("in", "is") left of a value on its row: the rest of a label phrase wrapped onto the row. */
    static boolean onlyFiller(List<PageWord> left) {
        return !left.isEmpty() && left.size() <= 2 && left.stream().allMatch(w -> KindLabels.filler(w) && !w.hasDigit());
    }

    static boolean nothingOrAStrayLetter(List<PageWord> left) {
        if (left.isEmpty()) return true;
        if (left.size() != 1) return false;
        String t = left.get(0).text().strip();
        return t.length() == 1 && Character.isLetter(t.charAt(0));
    }



    /** W10: a turned word has at least this many letters or digits (as the burn's {@code TURNED_MIN_CHARACTERS}). */
    static final int TURNED_MIN_CHARACTERS = 3;
    /** W10: and a box at least this much taller than wide, in page fractions (as the burn's {@code TURNED_RATIO}). */
    static final double TURNED_RATIO = 1.5;

    /**
     * W10 (ts1w-13's NV disclosure, the final check's fresh OCR of the delivered page): a value printed turned in the margin
     * is no part of the text flow, so no line above wraps onto it. Its box's height is its length, so the line above sat
     * within {@link #WRAP_GAP_HEIGHTS}, and "Savings" ending that line at the far right labelled an authorization code.
     * A value is turned when one of its words has {@link #TURNED_MIN_CHARACTERS} letters or digits and a box
     * {@link #TURNED_RATIO} times taller than wide. Replay (rounds 195552, 204314, 212528): of the LINE_ABOVE covers, only
     * this must-not stands turned; every true one is upright.
     */
    static boolean turned(List<PageWord> value) {
        for (PageWord w : value) {
            if (w.text().replaceAll("[^\\p{L}\\p{N}]", "").length() >= TURNED_MIN_CHARACTERS
                    && w.height() >= TURNED_RATIO * w.width()) {
                return true;
            }
        }
        return false;
    }

    /** Task 0387 part 2: the widest gap, in the value's heights, between the wrapped line and the value's line. */
    static final double WRAP_GAP_HEIGHTS = 1.5;

    /** Task 0368: {@code next} starts more than {@link #NEAR_LABEL_HEIGHTS} of {@code last}'s heights past its right edge. */
    static boolean farRight(PageWord last, PageWord next) {
        return next.left() - (last.left() + last.width()) > NEAR_LABEL_HEIGHTS * last.height();
    }


    /** Task 0325 (a): a run of this many words or more around a label, holding an ordinary word, is running text. */
    static final int RUNNING_TEXT_WORDS = 6;

    /**
     * Task 0325 (a): the label stands inside running text: the words around it at a word space (up to 1.5 times the row's
     * smallest gap, or 1.2 word heights; a typed page's spaces are a whole character wide) make a run of {@link
     * #RUNNING_TEXT_WORDS} or more that holds an ordinary word: lower case, three letters or more, in no label of the row
     * ("acknowledges", "receipt"). A header row's words are labels ("Account number", "Date of birth") or stand apart.
     */
    static boolean inRunningText(PageWords page, List<PageWord> row, List<PageWord> label) {
        if (label.isEmpty() || !page.boxesKnown()) return false;
        int a = row.indexOf(label.get(0));
        int b = row.indexOf(label.get(label.size() - 1));
        if (a < 0 || b < a) return false;
        double smallest = Double.MAX_VALUE;
        for (int i = 1; i < row.size(); i++) {
            double gap = row.get(i).left() - row.get(i - 1).right();
            if (gap > 0) smallest = Math.min(smallest, gap);
        }
        double height = row.stream().mapToDouble(PageWord::height).max().orElse(0);
        double space = Math.max(smallest == Double.MAX_VALUE ? 0 : smallest * 1.5, height * 1.2);
        int from = a;
        while (from > 0 && row.get(from).left() - row.get(from - 1).right() <= space) from--;
        int to = b;
        while (to < row.size() - 1 && row.get(to + 1).left() - row.get(to).right() <= space) to++;
        List<PageWord> run = row.subList(from, to + 1);
        if (run.size() < RUNNING_TEXT_WORDS) return false;
        Set<PageWord> inLabels = new HashSet<>();
        for (Hit h : hitsIn(page, run, LabelPlace.COLUMN_HEADER)) inLabels.addAll(h.label().words());
        for (PageWord w : run) {
            if (inLabels.contains(w) || label.contains(w)) continue;
            String t = w.text().replaceAll("[^\\p{L}]", "");
            if (t.length() >= 3 && t.equals(w.text().replaceAll("[,.;:]$", "")) && t.equals(t.toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** The words of {@code row} over the span {@code x0}-{@code x1}, grown by the words standing close beside them. */
    private static List<PageWord> cellOver(PageWords page, List<PageWord> row, double x0, double x1) {
        List<PageWord> cell = new ArrayList<>();
        for (PageWord w : row) {
            if (Math.min(w.right(), x1) > Math.max(w.left(), x0)) cell.add(w);
        }
        if (cell.isEmpty()) return cell;
        int from = row.indexOf(cell.get(0));
        int to = row.indexOf(cell.get(cell.size() - 1));
        while (from > 0 && !cellGap(page, row.get(from - 1), row.get(from)) && !row.get(from - 1).text().equals("|")) from--;
        while (to < row.size() - 1 && !cellGap(page, row.get(to), row.get(to + 1)) && !row.get(to + 1).text().equals("|")) to++;
        return row.subList(from, to + 1);
    }

    /** A gap wider than the space between two words of one phrase: the words stand in different cells. */
    private static boolean cellGap(PageWords page, PageWord leftWord, PageWord rightWord) {
        double gap = rightWord.left() - leftWord.right();
        return page.boxesKnown() ? gap > Math.max(leftWord.height(), rightWord.height()) * 1.2 : gap >= 2;
    }



    /** W10: the words that name another field of the same document after a number's label ("DL State", "Licence Class"). */
    static final Set<String> FIELD_WORDS = Set.of("state", "class", "exp", "expires", "expiration", "expiry", "issued",
            "issue", "iss", "type", "restrictions", "restriction", "restr", "endorsements", "category");

    /**
     * W10 (ts1w-13, rounds 20261214-173538 to -183320: "HI (DL State)" over "(808) 555-…  (Home Phone)"): the "DL" of a
     * licence's state caption labelled the phone's last seven digits below it as a licence. With the switch on, a label
     * phrase whose next word in its cell is one of {@link #FIELD_WORDS} is that field's caption and labels no number.
     * Replay (all 14 Dec traces): it changes that one cover; the page's true licence keeps its "(DL #)" label.
     */
    static boolean fieldWordAfter(PageWords page, List<PageWord> row, int j) {
        if (j <= 0 || j >= row.size() || cellGap(page, row.get(j - 1), row.get(j))) return false;
        return FIELD_WORDS.contains(KindLabels.key(row.get(j)));
    }

    /** A label found in a row, with its left and right edge. */
    private record Hit(Match label, double left, double right) {
    }

    /** The labels in a row, reading left to right, the longest phrase at each word. */
    private static List<Hit> hitsIn(PageWords page, List<PageWord> row, LabelPlace place) {
        List<Hit> hits = new ArrayList<>();
        int i = 0;
        while (i < row.size()) {
            Phrase match = null;
            for (Phrase phrase : KindLabels.ALL) {
                int n = phrase.words().size();
                if (i + n > row.size()) continue;
                boolean same = true;
                for (int k = 0; k < n && same; k++) same = matchesAt(k, phrase.words().get(k), row.get(i + k));
                if (same) {
                    match = phrase;
                    break;
                }
            }
            if (match == null && licenceWordHere(page, row.get(i))) {
                match = new Phrase(List.of(KindLabels.key(row.get(i))), Set.of(EntityType.DRIVERS_LICENSE_NUMBER));
            }
            if (match == null) match = vouchedLabel(page, row, i);
            if (match == null) {
                i++;
                continue;
            }
            int n = match.words().size();
            LabelPlace at = i > 0 && KindLabels.fieldCode(KindLabels.key(row.get(i - 1)))
                    || KindLabels.gluedFieldCode(row.get(i), match.words().get(0)) ? LabelPlace.ID_FIELD_CODE : place;
            if (match.misreadOnly() && at != LabelPlace.ID_FIELD_CODE) {
                i++;
                continue;
            }
            List<PageWord> words = row.subList(i, i + n);
            if (fieldWordAfter(page, row, i + n)) {
                i += n;
                continue;
            }
            if (endsItsCell(page, row, i + n, true)) {
                hits.add(new Hit(new Match(words, at, match.kinds()), words.get(0).left(), words.get(n - 1).right()));
            }
            i += n;
        }
        return hits;
    }

    /**
     * True when the words of {@code row} from {@code from} up to the next cell gap are filler, words in brackets or the
     * start of another label: a caption ends with its label ("Date of Birth (mm/dd/yyyy)"); "EIN applied for" is no
     * caption. With {@code labelMayFollow} false the caption must stand alone in its cell: another label's word after it
     * ("Credit Card Payment Authorization", where "payment" labels a date) makes it a title. With the identity document
     * forms on, a slash right after the label ends its caption too: what follows is the same caption in another language
     * ("Passport No./Passeport N°").
     */
    private static boolean endsItsCell(PageWords page, List<PageWord> row, int from, boolean labelMayFollow) {
        for (int j = from; j < row.size(); j++) {
            if (cellGap(page, row.get(j - 1), row.get(j))) return true;
            PageWord w = row.get(j);
            if (w.text().equals("|")) return true;
            if (j == from && labelMayFollow && idDateForms && afterSlash(page, w)) return true;
            if (KindLabels.filler(w)) continue;
            return labelMayFollow && startsALabel(row, j);
        }
        return true;
    }

    /** The word stands right after a slash in the page's text (a part of a slash-glued word). */
    private static boolean afterSlash(PageWords page, PageWord w) {
        return w.start() > 0 && w.start() <= page.text().length() && page.text().charAt(w.start() - 1) == '/';
    }

    private static boolean startsALabel(List<PageWord> row, int j) {
        for (Phrase phrase : KindLabels.ALL) {
            int n = phrase.words().size();
            if (j + n > row.size()) continue;
            boolean same = true;
            for (int k = 0; k < n && same; k++) same = matchesAt(k, phrase.words().get(k), row.get(j + k));
            if (same) return true;
        }
        return false;
    }

    /**
     * The labels of a row above that stand over the value: those over its span (box pages); on a page known only as
     * text, where character columns don't line up, a header row's labels go with the value row's values in order when
     * there are as many of each. Two different labels over one value both count (TWO_LABELS_CLAIM).
     */
    private static List<Match> choose(PageWords page, List<Hit> hits, PageWord first, double x0, double x1) {
        if (hits.isEmpty()) return List.of();
        if (!page.boxesKnown()) {
            List<PageWord> values = page.words().stream().filter(w -> PageRows.sameRow(w, first) && w.hasDigit())
                    .sorted(Comparator.comparingDouble(PageWord::left)).toList();
            int k = values.indexOf(first);
            if (hits.size() > 1 && hits.size() == values.size() && k >= 0) return List.of(hits.get(k).label());
        }
        List<Match> over = new ArrayList<>();
        for (Hit h : hits) {
            if (Math.min(h.right(), x1) > Math.max(h.left(), x0)) over.add(h.label());
        }
        return over;
    }

    /** The longest label phrase whose last word is {@code words[i]}. */
    private static Phrase phraseStartingAt(List<PageWord> words, int j) {
        for (Phrase phrase : KindLabels.ALL) {
            int n = phrase.words().size();
            if (j + n > words.size()) continue;
            boolean same = true;
            for (int k = 0; k < n && same; k++) {
                same = matchesAt(k, phrase.words().get(k), words.get(j + k));
            }
            if (same) return phrase;
        }
        return null;
    }

    /** Word {@code k} of a phrase: the first may carry an ID card's field code glued to it (task 0177, "5DD"). */
    private static boolean matchesAt(int k, String labelWord, PageWord w) {
        return k == 0 ? KindLabels.matchesFirst(labelWord, w) : KindLabels.matches(labelWord, w);
    }

    private static Phrase phraseEndingAt(List<PageWord> words, int i) {
        for (Phrase phrase : KindLabels.ALL) {
            int n = phrase.words().size();
            if (i - n + 1 < 0) continue;
            boolean same = true;
            for (int k = 0; k < n && same; k++) {
                same = matchesAt(k, phrase.words().get(k), words.get(i - n + 1 + k));
            }
            if (same) return phrase;
        }
        return null;
    }

    /**
     * Task 0189 (v6d-23): a label of several words that OCR read as one word, its spaces lost ("SSN(orITIN)" for "SSN (or
     * ITIN)"): the word's letters and digits, marks taken out, spell the whole phrase and nothing else. The phrase keeps
     * its own kinds. Null when no phrase of two or more words is spelt so.
     */
    static Phrase gluedPhrase(PageWord w) {
        String k = w.text().toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        if (k.isEmpty()) return null;
        for (Phrase phrase : KindLabels.ALL) {
            if (phrase.words().size() < 2 || phrase.misreadOnly()) continue;
            String spelt = String.join("", phrase.words()).replaceAll("[^\\p{L}\\p{N}]", "");
            if (spelt.equals(k)) return phrase;
        }
        return null;
    }

    /** Another value of the same kind on the row: one label may stand for a row of values. */
    /**
     * W10 (design chat 11:52, spent labels; ts1w-13's credit application, round 20261214-155145): a label that already
     * owns a value of its kind on its own row ("A1234567 DL") is no line-above, caption or column-header label of a value
     * on another row (the phone's "555-0142" on the row below). A header row with no value of its kind ("Account" over a
     * two-row table) still labels every row under it.
     */
    private static Found withoutSpent(PageWords page, List<PageWord> value, Found found) {
        Set<PageWord> inValue = new HashSet<>(value);
        List<Match> kept = new ArrayList<>();
        for (Match m : found.labels) {
            if (!(m.place() == LabelPlace.LINE_ABOVE || m.place() == LabelPlace.CAPTION_BELOW
                    || m.place() == LabelPlace.COLUMN_HEADER) || !spentOnItsRow(page, m, inValue)) {
                kept.add(m);
            }
        }
        return kept.size() == found.labels.size() ? found : new Found(kept, found.cellStart());
    }

    /**
     * The label's own value beside it on its row: the next word after the label, or the word before it (filler words
     * between skipped), is a value of a kind the label names ("A1234567 DL", "DL: A1234567"). A number elsewhere in the
     * label's sentence ("The claim number was 123456789. My SSN is" / next line the SSN) does not spend it.
     */
    private static boolean spentOnItsRow(PageWords page, Match m, Set<PageWord> inValue) {
        if (m.words().isEmpty() || m.kinds() == null) return false;
        if (finalCoverSpends && coverBeside(m)) return true;
        PageWord first = m.words().get(0);
        Set<PageWord> label = new HashSet<>(m.words());
        List<PageWord> row = page.words().stream()
                .filter(w -> !inValue.contains(w) && (label.contains(w) || PageRows.sameRow(w, first)))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        int start = row.indexOf(first);
        int end = row.indexOf(m.words().get(m.words().size() - 1));
        if (start < 0 || end < 0) return false;
        for (int i = end + 1; i < row.size(); i++) {
            if (label.contains(row.get(i)) || KindLabels.filler(row.get(i))) continue;
            // Check 1 cause 4 (switch): a value across a column gap (task 0368's far-right test) does not spend the label.
            if (ownsKind(m, row.get(i)) && !farRight(row.get(i - 1), row.get(i))) return true;
            break;
        }
        for (int i = start - 1; i >= 0; i--) {
            if (label.contains(row.get(i)) || KindLabels.filler(row.get(i))) continue;
            return ownsKind(m, row.get(i)) && !farRight(row.get(i), row.get(i + 1));
        }
        return false;
    }

    private static boolean ownsKind(Match m, PageWord w) {
        for (EntityType k : m.kinds()) if (sameKindValue(k, w)) return true;
        return false;
    }



    /**
     * Check 1, work10c cause 2 ({@code securedoc.detection.final-cover-spends.enabled}, default off; design chat 15 Dec
     * 06:03, C's (a)-(c)). The final check reads the finished page, where a covered value is gone: its label then looks
     * free and, as a column header, reached a rewards number two rows below (ts1w-28, ts1w-51 ACH pages; false CVV holds).
     * With the switch on, a cover of one of the label's own kinds on the label's row, starting within the near distance
     * ({@link #NEAR_LABEL_HEIGHTS}, task 0368) right after the label or ending right before it, spends the label.
     * Only the covers the final check is given count: the find step's and a person's ({@link #withCovers}); nothing
     * outside the final check sets them. PoC (docs/final-cover-spends): 641 final-check readings, 0 true values no longer
     * held, both false CVV holds gone.
     */
    private static volatile boolean finalCoverSpends;

    /** Cause 2: switches it (the detection service's wiring at start; tests set and reset it). */
    public static void finalCoverSpends(boolean on) {
        finalCoverSpends = on;
    }

    /**
     * {@code securedoc.detection.above-caption-only.enabled} (default on since round 24): in {@link #sameRowBefore}, a label of another
     * kind far left of the value gives way to an own-kind label above only when that label stands alone in its cell,
     * nothing but filler after it ("Security code" over a CVV). A title that runs on ("Credit Card Payment
     * Authorization", centred over a two-column form) names the page, not the value: its "Credit Card" took a contract
     * number from its own "Account / Contract" caption.
     */
    private static volatile boolean aboveCaptionOnly;

    /** Switches it (the detection service's wiring at start; tests set and reset it). */
    public static void aboveCaptionOnly(boolean on) {
        aboveCaptionOnly = on;
    }

    /** The label stands alone in its cell on its row ({@link #endsItsCell}, no other label after it). */
    private static boolean standsAlone(PageWords page, List<PageWord> label) {
        PageWord last = label.get(label.size() - 1);
        List<PageWord> row = page.words().stream().filter(w -> PageRows.sameRow(w, last))
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        return endsItsCell(page, row, row.indexOf(last) + 1, false);
    }

    /** Cause 2: a cover on the finished page: its page, kind and box (page fractions, as the words'). */
    public record Cover(int page, EntityType kind, double left, double top, double width, double height) {
    }

    private static final ThreadLocal<List<Cover>> COVERS = new ThreadLocal<>();
    private static final ThreadLocal<Integer> READING_PAGE = new ThreadLocal<>();

    /** Cause 2: runs {@code read} with these covers known (the final check's search); none outside it. */
    public static <T> T withCovers(List<Cover> covers, java.util.function.Supplier<T> read) {
        List<Cover> before = COVERS.get();
        COVERS.set(covers == null ? List.of() : List.copyOf(covers));
        // Check 1 phase 1 (C's look 09:10, defence in depth): the final check is never the find step, even when called
        // from inside one; the phase-1 label switches stay off for its body.
        Boolean findStep = FIND_STEP.get();
        FIND_STEP.remove();
        try {
            return read.get();
        } finally {
            if (before == null) COVERS.remove(); else COVERS.set(before);
            if (findStep == null) FIND_STEP.remove(); else FIND_STEP.set(findStep);
            READING_PAGE.remove(); // C's look 06:20: a pooled thread keeps no stale page number
        }
    }

    /** Cause 2: the page the rule reader is reading now (the reader sets it before each page). */
    public static void readingPage(int page) {
        READING_PAGE.set(page);
    }

    private static boolean coverBeside(Match m) {
        List<Cover> covers = COVERS.get();
        Integer pageNumber = READING_PAGE.get();
        if (covers == null || covers.isEmpty() || pageNumber == null) return false;
        PageWord first = m.words().get(0);
        PageWord last = m.words().get(m.words().size() - 1);
        double mid = first.top() + first.height() / 2;
        for (Cover c : covers) {
            if (c.page() != pageNumber || !m.kinds().contains(c.kind())) continue;
            if (Math.abs(c.top() + c.height() / 2 - mid) > Math.max(first.height(), c.height()) / 2) continue;
            double near = NEAR_LABEL_HEIGHTS * last.height();
            double after = c.left() - (last.left() + last.width());
            double before = first.left() - (c.left() + c.width());
            if ((after >= -last.height() && after <= near) || (before >= -first.height() && before <= near)) {
                PHRASE_LOG.info("FINAL_COVER_SPENT kind={} label={}", c.kind(), joined(m.words()));
                return true;
            }
        }
        return false;
    }




    private static boolean sameKindValue(EntityType kind, PageWord w) {
        if (!w.hasDigit()) return false;
        String text = w.text().replaceAll("[,;]$", "");
        if (kind == EntityType.DATE_OF_BIRTH) return date(text) != null;
        ValueShape shape = shapeOf(kind, text, LocalDate.MAX);
        return shape == ValueShape.STRONG || shape == ValueShape.VALID;
    }

    private static FoundLabel label(List<PageWord> words, LabelPlace place, EntityType kind) {
        return new FoundLabel(joined(words).replaceAll("[\\s:#.\\-]+$", "").replaceAll("^[(]", "").replace(")", ""),
                place, kind);
    }

    private static String joined(List<PageWord> words) {
        StringBuilder b = new StringBuilder();
        for (PageWord w : words) {
            if (!b.isEmpty()) b.append(' ');
            b.append(w.text());
        }
        return b.toString();
    }
}
