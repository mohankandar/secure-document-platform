package com.securedoc.platform.domain.casefield.check;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0107 (owner 2026-11-26): do a case's entered field values appear in the text LexaVault read from its documents?
 * The check is per case: one document with the value is enough, a document without it is normal. A look-alike (one or two
 * characters different or two swapped in a number or id, OCR-confusable characters, one letter different in a name)
 * anywhere in the case holds it, and so does a value no document contains. Plain matching only, never AI, never a
 * correction. Values are compared in memory; a result names no value except the look-alike found, for the Review screen.
 */
public final class CaseFieldTextCheck {

    /** How a field's value is compared with the text. */
    public enum Kind {
        /** Digits only; dashes, dots, slashes and single spaces in the text are ignored. */
        DIGITS,
        /** Letters and digits; separators and letter case are ignored. */
        IDENTIFIER,
        /** Words (names, addresses): letter case, accents, order, punctuation and one-letter words are ignored. */
        WORDS,
        /**
         * Task 0268 part 6: a person's name, compared in its own place by {@link NameComparison} (switch
         * {@code securedoc.casefields.name-comparison}; with it off a name is {@link #WORDS}). Anywhere else on a page,
         * as WORDS.
         */
        NAME,
        /** A date, in any common written form (US month-first for numbers). */
        DATE,
        /** An amount, in any common form. */
        MONEY,
        /** Not printed in documents (a list code, or marked so by the admin): never checked. */
        NOT_CHECKED
    }

    /**
     * A field's outcome for the case. Task 0156 (owner 30 Nov, D19): new checks give MATCHES, DIFFERENT, CLOSE_UNCONFIRMED,
     * NOT_PRINTED, NOT_READ or NOT_CHECKED ({@link CaseFieldDocumentCheck}); LOOKS_ALIKE and NOT_FOUND are only read from
     * checks recorded before it.
     */
    public enum Outcome {
        MATCHES, LOOKS_ALIKE, NOT_FOUND, NOT_CHECKED,
        /** Task 0156: a document shows another value in the identifier's own place. Holds the case. */
        DIFFERENT,
        /** Task 0156: a scan one character off that nothing confirms (the safeguard). Holds the case. */
        CLOSE_UNCONFIRMED,
        /** Task 0156: no document prints the field. Never a mismatch. */
        NOT_PRINTED,
        /** Task 0156: no document's text could be read: nothing was compared, so a person looks (fail closed). */
        NOT_READ,
        /**
         * Task 0268: the field is required at export and the case has no value. Always holds: a person uses the value
         * found in the documents or enters it; nothing is filled in on its own.
         */
        MISSING;

        /** Whether this outcome holds the case for a person. */
        public boolean holds() {
            return this == LOOKS_ALIKE || this == NOT_FOUND || this == DIFFERENT || this == CLOSE_UNCONFIRMED
                    || this == NOT_READ || this == MISSING;
        }
    }

    /** One case field: its key, how it is compared and its entered values (more than one for a multi-value field). */
    public record Field(String key, Kind kind, List<String> values) {
        public Field {
            Objects.requireNonNull(key);
            Objects.requireNonNull(kind);
            values = values == null ? List.of() : values.stream().filter(v -> v != null && !v.isBlank()).toList();
        }

        @Override
        public String toString() {
            return "Field[" + key + ", " + kind + ", " + values.size() + " value(s)]";
        }
    }

    /** The text of one document, page by page (page 1 first). */
    public record DocumentText(UUID documentId, List<String> pages) {
        public DocumentText {
            Objects.requireNonNull(documentId);
            pages = pages == null ? List.of() : List.copyOf(pages);
        }

        @Override
        public String toString() {
            return "DocumentText[" + documentId + ", " + pages.size() + " page(s)]";
        }
    }

    /** Where a look-alike was found. */
    public record Place(UUID documentId, int page) { }

    /**
     * One field's outcome. {@code foundText} is the look-alike as printed (the first one), for the Review screen only; it
     * is never in {@link #toString()}, so a log line can't carry it.
     */
    public record FieldResult(String key, Outcome outcome, int documentsWithValue, int documentsRead, List<Place> places,
                              String foundText) {
        public FieldResult {
            places = List.copyOf(places);
        }

        public int lookAlikeDocuments() {
            return (int) places.stream().map(Place::documentId).distinct().count();
        }

        @Override
        public String toString() {
            return "FieldResult[" + key + ", " + outcome + ", " + documentsWithValue + "/" + documentsRead + " document(s), "
                    + places.size() + " look-alike place(s)]";
        }
    }

    public record Result(List<FieldResult> fields) {
        public Result {
            fields = List.copyOf(fields);
        }

        /** A look-alike or a value found nowhere: a person decides before export. */
        public boolean held() {
            return fields.stream().anyMatch(f -> f.outcome() == Outcome.LOOKS_ALIKE || f.outcome() == Outcome.NOT_FOUND);
        }
    }

    private CaseFieldTextCheck() { }

    public static Result check(List<Field> fields, List<DocumentText> documents) {
        List<FieldResult> results = new ArrayList<>();
        for (Field field : fields) {
            results.add(checkField(field, fields, documents));
        }
        return new Result(results);
    }

    private static FieldResult checkField(Field field, List<Field> all, List<DocumentText> documents) {
        if (field.kind() == Kind.NOT_CHECKED || field.values().isEmpty()) {
            return new FieldResult(field.key(), Outcome.NOT_CHECKED, 0, documents.size(), List.of(), null);
        }
        Others others = Others.of(field, all);
        Set<UUID> withValue = new LinkedHashSet<>();
        List<Place> places = new ArrayList<>();
        String found = null;
        boolean everyValueFound = true;
        for (String value : field.values()) {
            Matcher_ matcher = Matcher_.of(field.kind(), value, others);
            if (matcher == null) {
                continue; // a value that can't be read as its kind (e.g. a date that is no date): nothing to compare
            }
            boolean valueFound = false;
            for (DocumentText document : documents) {
                for (int p = 0; p < document.pages().size(); p++) {
                    String page = document.pages().get(p);
                    if (page == null || page.isBlank()) continue;
                    Scan scan = matcher.scan(page);
                    if (scan.exact()) {
                        valueFound = true;
                        withValue.add(document.documentId());
                    }
                    if (scan.lookAlike() != null) {
                        Place place = new Place(document.documentId(), p + 1);
                        if (!places.contains(place)) places.add(place);
                        if (found == null) found = scan.lookAlike();
                    }
                }
            }
            if (!valueFound) everyValueFound = false;
        }
        Outcome outcome;
        if (!places.isEmpty()) {
            outcome = Outcome.LOOKS_ALIKE;
        } else if (everyValueFound && !withValue.isEmpty()) {
            outcome = Outcome.MATCHES;
        } else {
            outcome = Outcome.NOT_FOUND;
        }
        return new FieldResult(field.key(), outcome, withValue.size(), documents.size(), places,
                outcome == Outcome.LOOKS_ALIKE ? found : null);
    }

    /**
     * Task 0156: whether a value of this kind is on the page, by this check's own matching (names in any order, dates in
     * any written form, amounts in any form). Null when the value can't be read as its kind.
     */
    static Boolean appears(Kind kind, String value, String page) {
        Matcher_ matcher = Matcher_.of(kind, value, new Others(Set.of(), Set.of()));
        if (matcher == null) return null;
        return page != null && !page.isBlank() && matcher.scan(page).exact();
    }

    /** What a page showed for one value: the exact value, and the first look-alike as printed. */
    private record Scan(boolean exact, String lookAlike) { }

    /** The other fields' values: a value of another field is never a look-alike of this one. */
    private record Others(Set<String> alphanumerics, Set<String> words) {
        static Others of(Field field, List<Field> all) {
            Set<String> alnum = new HashSet<>();
            Set<String> words = new HashSet<>();
            for (Field other : all) {
                if (other == field) continue;
                for (String v : other.values()) {
                    alnum.add(alphanumeric(v));
                    alnum.add(digits(v));
                    words.addAll(CaseFieldTextCheck.words(v));
                }
            }
            alnum.remove("");
            return new Others(Set.copyOf(alnum), Set.copyOf(words));
        }
    }

    private interface Matcher_ {
        Scan scan(String page);

        static Matcher_ of(Kind kind, String value, Others others) {
            return switch (kind) {
                case DIGITS -> {
                    String d = digits(value);
                    yield d.isEmpty() ? null : new Characters(d, true, others);
                }
                case IDENTIFIER -> {
                    String a = alphanumeric(value);
                    yield a.isEmpty() ? null : new Characters(a, false, others);
                }
                case WORDS, NAME -> {
                    List<String> w = words(value);
                    yield w.isEmpty() ? null : new Words(w, others);
                }
                case DATE -> {
                    LocalDate date = Dates.parseEntered(value);
                    yield date == null ? null : page -> new Scan(Dates.inText(page).contains(date), null);
                }
                case MONEY -> {
                    BigDecimal amount = Money.parseEntered(value);
                    yield amount == null ? null : page -> new Scan(Money.inText(page).stream()
                            .anyMatch(a -> a.compareTo(amount) == 0), null);
                }
                case NOT_CHECKED -> null;
            };
        }
    }

    // ---- numbers and ids -------------------------------------------------------------------------------------------

    /** Digits joined by single dashes, dots, slashes or spaces: "779-001-127-009", "7790 0112 7009". */
    private static final Pattern DIGIT_RUN = Pattern.compile("\\d+(?:[ \\-./]\\d+)*");
    /** Letters and digits joined by single separators: "AB-12345-X". */
    private static final Pattern ALNUM_RUN = Pattern.compile("[\\p{L}\\d]+(?:[ \\-./][\\p{L}\\d]+)*");
    /** One printed token, for OCR-confusable characters inside a number: "77900112700O". */
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\d|]+");
    private static final Pattern GROUP = Pattern.compile("[\\p{L}\\d|]+");
    private static final Map<Character, Character> CONFUSABLE = Map.ofEntries(
            Map.entry('O', '0'), Map.entry('D', '0'), Map.entry('Q', '0'),
            Map.entry('I', '1'), Map.entry('L', '1'), Map.entry('|', '1'),
            Map.entry('S', '5'), Map.entry('B', '8'), Map.entry('Z', '2'), Map.entry('G', '6'));

    /** Exact and look-alike matching of a number or an id, on whole groups of the text (never inside a longer number). */
    private record Characters(String target, boolean digitsOnly, Others others) implements Matcher_ {
        @Override
        public Scan scan(String page) {
            boolean exact = false;
            String alike = null;
            Pattern runs = digitsOnly ? DIGIT_RUN : ALNUM_RUN;
            Matcher run = runs.matcher(page);
            while (run.find()) {
                List<int[]> groups = new ArrayList<>();
                Matcher g = GROUP.matcher(run.group());
                while (g.find()) groups.add(new int[]{run.start() + g.start(), run.start() + g.end()});
                for (int i = 0; i < groups.size(); i++) {
                    StringBuilder joined = new StringBuilder();
                    for (int j = i; j < groups.size(); j++) {
                        joined.append(page, groups.get(j)[0], groups.get(j)[1]);
                        String candidate = joined.toString().toUpperCase(Locale.ROOT);
                        if (candidate.length() > target.length()) break;
                        if (candidate.length() < target.length()) continue;
                        if (candidate.equals(target)) {
                            exact = true;
                        } else if (alike == null && isAlike(candidate) && !others.alphanumerics().contains(candidate)) {
                            alike = page.substring(groups.get(i)[0], groups.get(j)[1]);
                        }
                    }
                }
            }
            if (alike == null) {
                // A number with OCR-confusable characters (O for 0, l for 1 ...) is no digit run: read it as a token.
                Matcher token = TOKEN.matcher(page);
                while (token.find() && alike == null) {
                    String raw = token.group();
                    String upper = raw.toUpperCase(Locale.ROOT);
                    if (upper.length() != target.length() || upper.equals(target)) continue;
                    if (digitsOnly && raw.chars().filter(Character::isDigit).count() < target.length() - 2) continue;
                    if (fold(upper).equals(fold(target)) && !others.alphanumerics().contains(upper)) alike = raw;
                }
            }
            return new Scan(exact, alike);
        }

        private boolean isAlike(String candidate) {
            if (!digitsOnly && hasDigit(target) && !hasDigit(candidate)) return false;
            if (fold(candidate).equals(fold(target))) return true;
            return sameLengthAlike(candidate, target);
        }
    }

    /**
     * Same length, one or two characters different (only one for 5 to 7 characters; shorter values match only exactly), or
     * two neighbouring characters swapped.
     */
    static boolean sameLengthAlike(String a, String b) {
        if (a.length() != b.length() || a.length() < 5) return false;
        int maxDifferent = a.length() >= 8 ? 2 : 1;
        List<Integer> different = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            if (a.charAt(i) != b.charAt(i)) {
                different.add(i);
                if (different.size() > 2) return false;
            }
        }
        if (different.isEmpty()) return false;
        if (different.size() <= maxDifferent) return true;
        int i = different.get(0);
        return different.size() == 2 && different.get(1) == i + 1
                && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i);
    }

    private static String fold(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) out.append(CONFUSABLE.getOrDefault(c, c));
        return out.toString();
    }

    private static boolean hasDigit(String s) {
        return s.chars().anyMatch(Character::isDigit);
    }

    static String digits(String value) {
        return value.replaceAll("\\D", "");
    }

    static String alphanumeric(String value) {
        return stripAccents(value).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    // ---- names and words -------------------------------------------------------------------------------------------

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}]+");

    private static String stripAccents(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    /** Lower case, no accents, words of two letters or more (an initial is left out). */
    static List<String> words(String value) {
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(stripAccents(value).toLowerCase(Locale.ROOT));
        while (m.find()) {
            if (m.group().length() >= 2) out.add(m.group());
        }
        return out;
    }

    /**
     * Every word on the same page (order free, so "Last, First" matches "First Last"). A look-alike is a capitalised word
     * one letter from a word of the value (five letters or more), that is no word of the value or of another field.
     */
    private record Words(List<String> target, Others others) implements Matcher_ {
        @Override
        public Scan scan(String page) {
            Set<String> present = new HashSet<>();
            String alike = null;
            Matcher m = WORD.matcher(page);
            while (m.find()) {
                String raw = m.group();
                String word = stripAccents(raw).toLowerCase(Locale.ROOT);
                present.add(word);
                if (alike != null || !Character.isUpperCase(raw.charAt(0)) || target.contains(word)
                        || others.words().contains(word)) {
                    continue;
                }
                for (String t : target) {
                    if (t.length() >= 5 && editDistanceIsOne(word, t)) {
                        alike = raw;
                        break;
                    }
                }
            }
            return new Scan(present.containsAll(target), alike);
        }
    }

    /** One letter added, removed, changed, or two neighbours swapped. */
    static boolean editDistanceIsOne(String a, String b) {
        if (a.equals(b) || Math.abs(a.length() - b.length()) > 1) return false;
        if (a.length() == b.length()) {
            int first = -1, count = 0;
            for (int i = 0; i < a.length(); i++) {
                if (a.charAt(i) != b.charAt(i)) {
                    if (count++ == 0) first = i;
                }
            }
            if (count == 1) return true;
            return count == 2 && first + 1 < a.length() && a.charAt(first) == b.charAt(first + 1)
                    && a.charAt(first + 1) == b.charAt(first) && a.substring(first + 2).equals(b.substring(first + 2));
        }
        String longer = a.length() > b.length() ? a : b;
        String shorter = a.length() > b.length() ? b : a;
        for (int i = 0; i < longer.length(); i++) {
            if ((longer.substring(0, i) + longer.substring(i + 1)).equals(shorter)) return true;
        }
        return false;
    }

    // ---- dates -----------------------------------------------------------------------------------------------------

    static final class Dates {
        private static final String MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?"
                + "|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
        private static final Pattern NUMERIC_US = Pattern.compile("(?<!\\d)(\\d{1,2})[/\\-.](\\d{1,2})[/\\-.](\\d{4})(?!\\d)");
        private static final Pattern ISO = Pattern.compile("(?<!\\d)(\\d{4})-(\\d{1,2})-(\\d{1,2})(?!\\d)");
        private static final Pattern MONTH_FIRST = Pattern.compile(
                "\\b" + MONTH + "\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})(?!\\d)", Pattern.CASE_INSENSITIVE);
        private static final Pattern DAY_FIRST = Pattern.compile(
                "(?<!\\d)(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?" + MONTH + "\\.?,?\\s+(\\d{4})(?!\\d)",
                Pattern.CASE_INSENSITIVE);
        private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep",
                "oct", "nov", "dec");

        private Dates() { }

        static LocalDate parseEntered(String value) {
            Set<LocalDate> dates = inText(value.trim());
            return dates.size() == 1 ? dates.iterator().next() : null;
        }

        static Set<LocalDate> inText(String text) {
            Set<LocalDate> out = new HashSet<>();
            Matcher m = ISO.matcher(text);
            while (m.find()) add(out, m.group(1), m.group(2), m.group(3));
            m = NUMERIC_US.matcher(text);
            while (m.find()) add(out, m.group(3), m.group(1), m.group(2));
            m = MONTH_FIRST.matcher(text);
            while (m.find()) add(out, m.group(3), month(m.group(1)), m.group(2));
            m = DAY_FIRST.matcher(text);
            while (m.find()) add(out, m.group(3), month(m.group(2)), m.group(1));
            return out;
        }

        private static String month(String name) {
            return String.valueOf(MONTHS.indexOf(name.substring(0, 3).toLowerCase(Locale.ROOT)) + 1);
        }

        private static void add(Set<LocalDate> out, String year, String month, String day) {
            try {
                out.add(LocalDate.of(Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day)));
            } catch (DateTimeException | NumberFormatException notADate) {
                // 13/45/2026 is no date
            }
        }
    }

    // ---- money -----------------------------------------------------------------------------------------------------

    static final class Money {
        private static final Pattern AMOUNT = Pattern.compile(
                "(?<![\\d.,])(\\d{1,3}(?:,\\d{3})+|\\d+)(\\.\\d{1,2})?(?![\\d,]|\\.\\d)");

        private Money() { }

        static BigDecimal parseEntered(String value) {
            List<BigDecimal> amounts = inText(value.trim());
            return amounts.size() == 1 ? amounts.get(0) : null;
        }

        static List<BigDecimal> inText(String text) {
            List<BigDecimal> out = new ArrayList<>();
            Matcher m = AMOUNT.matcher(text);
            while (m.find()) {
                String number = m.group(1).replace(",", "") + (m.group(2) == null ? "" : m.group(2));
                out.add(new BigDecimal(number));
            }
            return out;
        }
    }
}
