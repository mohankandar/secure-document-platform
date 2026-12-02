package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.ownlabel.KindLabels.Phrase;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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

    private static final Pattern SSN_324 = Pattern.compile("^(\\d{3})[-–. ](\\d{2})[-–. ](\\d{4})$");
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
        if (shape == ValueShape.MASKED) return Outcome.drop();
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
            return strong ? Outcome.person(ReasonCode.OTHER_LABEL_CLAIMS, evidence.otherLabel().words()) : Outcome.drop();
        }
        return strong ? Outcome.person(ReasonCode.STRONG_SHAPE_NO_LABEL, null) : Outcome.drop();
    }

    /** {@link #evidence} with the shape read from the text at {@code place}, then {@link #decide}. */
    public static Outcome evaluate(EntityType kind, PageWords page, ValuePlace place, LocalDate today) {
        List<PageWord> value = page.wordsAt(place);
        String text = place.isBox() ? joined(value) : page.text().substring(place.start(), place.end());
        boolean unsure = page.boxesKnown() && value.stream().anyMatch(w -> w.confidence() < UNSURE_WORD_CONFIDENCE);
        return decide(evidence(kind, shapeOf(kind, text, today), page, place, unsure));
    }

    // ---------------------------------------------------------------------------------------------------- the shape

    /** The shape of {@code valueText} for {@code kind}; {@link ValueShape#NONE} for a kind with no shape check. */
    public static ValueShape shapeOf(EntityType kind, String valueText, LocalDate today) {
        if (kind == null || valueText == null) return ValueShape.NONE;
        String t = valueText.strip().replaceAll("\\s+", " ");
        String digits = t.replaceAll("\\D", "");
        if ((kind == EntityType.SSN || kind == EntityType.CREDIT_CARD_NUMBER || kind == EntityType.BANK_ACCOUNT_NUMBER)
                && MASK.matcher(t).find() && digits.length() <= 4) {
            return ValueShape.MASKED;
        }
        return switch (kind) {
            case SSN -> ssn(t, digits);
            case ITIN -> digits.length() == 9 && digits.charAt(0) == '9' && itinGroup(digits.substring(3, 5))
                    ? ValueShape.VALID : ValueShape.NONE;
            case DATE_OF_BIRTH -> {
                LocalDate date = date(t);
                yield date != null && !date.isAfter(today) && !date.isBefore(today.minusYears(120))
                        ? ValueShape.VALID : ValueShape.NONE;
            }
            case CREDIT_CARD_NUMBER -> card(t, digits);
            case BANK_ROUTING_NUMBER -> digits.length() == 9 && t.matches("[0-9 -]+") && aba(digits)
                    ? ValueShape.STRONG : ValueShape.NONE;
            case BANK_ACCOUNT_NUMBER -> digits.length() >= 4 && digits.length() <= 17 && t.matches("[0-9 -]+")
                    ? ValueShape.VALID : ValueShape.NONE;
            case CREDIT_SCORE -> {
                if (!t.matches("\\d{3}")) yield ValueShape.NONE;
                int n = Integer.parseInt(t);
                yield n >= 300 && n <= 850 ? ValueShape.VALID : ValueShape.NONE;
            }
            case EIN -> EIN.matcher(t).matches() && digits.length() == 9 ? ValueShape.VALID : ValueShape.NONE;
            case DRIVERS_LICENSE_NUMBER -> {
                String compact = t.replaceAll("[^A-Za-z0-9]", "");
                long letters = compact.chars().filter(Character::isLetter).count();
                yield digits.length() >= 4 && compact.length() >= 5 && compact.length() <= 16 && letters <= 3
                        && date(t) == null ? ValueShape.VALID : ValueShape.NONE;
            }
            case PASSPORT_NUMBER -> PASSPORT.matcher(t.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT)).matches()
                    ? ValueShape.VALID : ValueShape.NONE;
            case CVV -> t.matches("\\d{3,4}") ? ValueShape.VALID : ValueShape.NONE;
            case PIN -> t.matches("\\d{4,6}") ? ValueShape.VALID : ValueShape.NONE;
            default -> ValueShape.NONE;
        };
    }

    private static ValueShape ssn(String t, String digits) {
        if (digits.length() != 9 || !t.matches("[0-9 .–-]+")) return ValueShape.NONE;
        Matcher m = SSN_324.matcher(t);
        boolean separated = m.matches();
        return separated && issuable(digits) && !neverValid(digits) ? ValueShape.STRONG : ValueShape.VALID;
    }

    /** SSA ranges: area not 000 or 666, group not 00, serial not 0000. Task 0138: 9xx is issuable (an ITIN). */
    public static boolean issuable(String digits) {
        String area = digits.substring(0, 3);
        return !area.equals("000") && !area.equals("666") && !digits.startsWith("00", 3) && !digits.endsWith("0000");
    }

    /** The two best-known numbers no person holds: the card sample and the 1938 wallet insert. */
    public static boolean neverValid(String digits) {
        return digits.equals("123456789") || digits.equals("078051120");
    }

    private static boolean itinGroup(String group) {
        int g = Integer.parseInt(group);
        return (g >= 50 && g <= 65) || (g >= 70 && g <= 88) || (g >= 90 && g <= 92) || (g >= 94 && g <= 99);
    }

    private static ValueShape card(String t, String digits) {
        if (digits.length() < 13 || digits.length() > 19 || !t.matches("[0-9 -]+")) return ValueShape.NONE;
        boolean luhn = luhn(digits);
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

    public static boolean luhn(String digits) {
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (twice) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    /** The ABA check digit of a 9-digit routing number (not all one digit). */
    public static boolean aba(String d) {
        if (d.length() != 9 || d.chars().distinct().count() == 1) return false;
        int sum = 3 * (n(d, 0) + n(d, 3) + n(d, 6)) + 7 * (n(d, 1) + n(d, 4) + n(d, 7)) + (n(d, 2) + n(d, 5) + n(d, 8));
        return sum % 10 == 0;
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
        return null;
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
     * What the page shows about the value at {@code place}: its own label and a competing label of something else, by
     * position (same row before, in brackets right after, the row directly above, the column header, an ID card's field
     * code), never by character distance.
     */
    public static Evidence evidence(EntityType kind, ValueShape shape, PageWords page, ValuePlace place,
                                    boolean charactersUnsure) {
        List<PageWord> value = page.wordsAt(place);
        if (value.isEmpty() || kind == null) return new Evidence(null, shape, null, charactersUnsure);
        Found found = sameRowBefore(kind, page, value);
        if (found.labels.isEmpty()) {
            Found after = bracketsAfter(page, value);
            if (!after.labels.isEmpty()) found = after;
        }
        if (found.labels.isEmpty() && found.cellStart) {
            found = above(page, value);
        }
        FoundLabel own = null;
        FoundLabel other = null;
        for (FoundLabel label : found.labels) {
            boolean isOwn = label.kind() == kind
                    || (kind == EntityType.CREDIT_CARD_NUMBER && shape == ValueShape.STRONG
                    && label.kind() == EntityType.BANK_ACCOUNT_NUMBER); // DET-14: a card labelled "Account Number"
            if (isOwn && own == null) own = label;
            else if (!isOwn && other == null) other = label;
        }
        return new Evidence(own, shape, other, charactersUnsure);
    }

    /** Labels found at one place; {@code cellStart}: nothing labels the value on its row and it starts its own cell. */
    private record Found(List<FoundLabel> labels, boolean cellStart) {
    }

    private static Found sameRowBefore(EntityType kind, PageWords page, List<PageWord> value) {
        PageWord first = value.get(0);
        Set<PageWord> inValue = new HashSet<>(value);
        List<PageWord> left = page.words().stream()
                .filter(w -> !inValue.contains(w) && PageRows.sameRow(w, first)
                        && w.left() + w.width() / 2 < first.left())
                .sorted(Comparator.comparingDouble(PageWord::left)).toList();
        boolean cellStart = left.isEmpty() || cellGap(page, left.get(left.size() - 1), first);
        int i = left.size() - 1;
        while (i >= 0) {
            Phrase phrase = phraseEndingAt(left, i);
            if (phrase != null) {
                int startIndex = i - phrase.words().size() + 1;
                LabelPlace place = startIndex > 0 && KindLabels.fieldCode(KindLabels.key(left.get(startIndex - 1)))
                        ? LabelPlace.ID_FIELD_CODE : LabelPlace.SAME_ROW_BEFORE;
                return new Found(List.of(label(left.subList(startIndex, i + 1), place, phrase.kind())), false);
            }
            PageWord w = left.get(i);
            if (KindLabels.FILLER.contains(KindLabels.key(w)) || sameKindValue(kind, w)) {
                i--;
                continue;
            }
            return new Found(List.of(), cellStart);
        }
        return new Found(List.of(), true);
    }

    private static Found bracketsAfter(PageWords page, List<PageWord> value) {
        PageWord last = value.get(value.size() - 1);
        Set<PageWord> inValue = new HashSet<>(value);
        List<PageWord> right = page.words().stream()
                .filter(w -> !inValue.contains(w) && PageRows.sameRow(w, last)
                        && w.left() + w.width() / 2 > last.right())
                .sorted(Comparator.comparingDouble(PageWord::left)).limit(4).toList();
        if (right.isEmpty() || !right.get(0).text().startsWith("(")) return new Found(List.of(), false);
        int close = -1;
        for (int i = 0; i < right.size(); i++) {
            if (right.get(i).text().contains(")")) {
                close = i;
                break;
            }
        }
        if (close < 0) return new Found(List.of(), false);
        List<PageWord> inside = right.subList(0, close + 1);
        Phrase phrase = phraseEndingAt(inside, inside.size() - 1);
        if (phrase == null || phrase.words().size() != inside.size()) return new Found(List.of(), false);
        return new Found(List.of(label(inside, LabelPlace.AFTER_IN_BRACKETS, phrase.kind())), false);
    }

    /** The caption on the row directly above, or the column header further up (E10), the cells between holding values. */
    private static Found above(PageWords page, List<PageWord> value) {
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
        for (PageWord anchor : aboveWords) {
            if (seen.contains(anchor)) continue;
            List<PageWord> row = aboveWords.stream().filter(w -> !seen.contains(w) && PageRows.sameRow(w, anchor))
                    .sorted(Comparator.comparingDouble(PageWord::left)).toList();
            seen.addAll(row);
            List<PageWord> cell = cellOver(page, row, x0 - skew, x1 + skew);
            if (cell.isEmpty()) {
                // An empty cell in the column; past two in a row the value has no column above it.
                if (++emptyCells > MAX_EMPTY_CELLS) return new Found(List.of(), false);
                rowIndex++;
                continue;
            }
            emptyCells = 0;
            List<FoundLabel> labels = labelsIn(cell, rowIndex == 0 ? LabelPlace.LINE_ABOVE : LabelPlace.COLUMN_HEADER);
            if (!labels.isEmpty()) return new Found(labels, false);
            boolean values = cell.stream().allMatch(w -> w.hasDigit() || KindLabels.FILLER.contains(KindLabels.key(w)));
            if (!values) return new Found(List.of(), false);
            rowIndex++;
        }
        return new Found(List.of(), false);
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
        while (from > 0 && !cellGap(page, row.get(from - 1), row.get(from))) from--;
        while (to < row.size() - 1 && !cellGap(page, row.get(to), row.get(to + 1))) to++;
        return row.subList(from, to + 1);
    }

    /** A gap wider than the space between two words of one phrase: the words stand in different cells. */
    private static boolean cellGap(PageWords page, PageWord leftWord, PageWord rightWord) {
        double gap = rightWord.left() - leftWord.right();
        return page.boxesKnown() ? gap > Math.max(leftWord.height(), rightWord.height()) * 1.2 : gap >= 2;
    }

    /** The labels in a cell, reading left to right, the longest phrase at each word. */
    private static List<FoundLabel> labelsIn(List<PageWord> cell, LabelPlace place) {
        List<FoundLabel> labels = new ArrayList<>();
        int i = 0;
        while (i < cell.size()) {
            Phrase match = null;
            for (Phrase phrase : KindLabels.ALL) {
                int n = phrase.words().size();
                if (i + n > cell.size()) continue;
                boolean same = true;
                for (int k = 0; k < n && same; k++) same = phrase.words().get(k).equals(KindLabels.key(cell.get(i + k)));
                if (same) {
                    match = phrase;
                    break;
                }
            }
            if (match == null) {
                i++;
                continue;
            }
            int n = match.words().size();
            LabelPlace at = i > 0 && KindLabels.fieldCode(KindLabels.key(cell.get(i - 1))) ? LabelPlace.ID_FIELD_CODE : place;
            labels.add(label(cell.subList(i, i + n), at, match.kind()));
            i += n;
        }
        return labels;
    }

    /** The longest label phrase whose last word is {@code words[i]}. */
    private static Phrase phraseEndingAt(List<PageWord> words, int i) {
        for (Phrase phrase : KindLabels.ALL) {
            int n = phrase.words().size();
            if (i - n + 1 < 0) continue;
            boolean same = true;
            for (int k = 0; k < n && same; k++) {
                same = phrase.words().get(k).equals(KindLabels.key(words.get(i - n + 1 + k)));
            }
            if (same) return phrase;
        }
        return null;
    }

    /** Another value of the same kind on the row: one label may stand for a row of values. */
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
