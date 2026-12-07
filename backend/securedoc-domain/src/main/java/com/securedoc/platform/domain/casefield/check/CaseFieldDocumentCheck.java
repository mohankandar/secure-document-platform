package com.securedoc.platform.domain.casefield.check;

import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0156 (owner 30 Nov 2026 13:09-13:14, 16:58; defects D19 and D20): the case-field check, new design. Its purpose is
 * to catch a document that belongs to a <b>different</b> contract: a case is held only on a clear difference, never on a
 * reading problem.
 * <p>Each document gets a result per checked field:
 * <ul>
 *   <li><b>Matches</b>: the entered value is anywhere in the document (separators ignored, OCR look-alikes allowed, pieces
 *       joined). Other numbers on the page don't count against it (a traded contract's old number is ignored).</li>
 *   <li><b>Close</b> (OCR pages only): the value read in the field's own place is one character off.</li>
 *   <li><b>Different</b>: the field's own place shows another value: on typed text any difference, on an OCR page two
 *       characters or more.</li>
 *   <li><b>Not printed</b>: the document doesn't carry the field. Never a mismatch.</li>
 * </ul>
 * The field's own place is the value after its label (the field's display name, matched loosely: "Contract No.",
 * "Contract #", "CONTRACT NUMBER", "No.6100…"), on the same line or directly under it. Only numbers and ids have an own
 * place; names, dates and amounts give Matches or Not printed (design chat, Q1).
 * <p>The case holds when a document is Different, or when a Close is not confirmed (the safeguard: contract numbers
 * are issued in sequence, so one digit off may be a neighbouring contract). A Close of any field is confirmed by a typed
 * document of the case that Matches it, or by another checked field that Matches exactly on the same document (task 0257,
 * owner 13:45, design chat 14:38; before, a Close of a field other than the Primary or the only checked one passed). Plain matching only, never AI, never a correction;
 * values stay in memory and no {@code toString} carries one.
 */
public final class CaseFieldDocumentCheck {

    /** One document's result for one field. */
    public enum Result { MATCHES, CLOSE, DIFFERENT, NOT_PRINTED, NOT_READ }

    /** Task 0257: a value of the same length this many characters off counts as Close from these lengths on. */
    static final int CLOSE_ONE_FROM = LooseValues.LOOSE_FROM;
    static final int CLOSE_TWO_FROM = 8;

    /** Where the deciding text came from: the PDF's own text, or OCR (a scan or image page). */
    public enum Source { TYPED, OCR }

    /** One case field: its key, label (display name), kind, entered values, and whether it is the Primary field. */
    public record Field(String key, String label, Kind kind, List<String> values, boolean primary) {
        public Field {
            Objects.requireNonNull(key);
            Objects.requireNonNull(kind);
            label = label == null ? "" : label;
            values = values == null ? List.of() : values.stream().filter(v -> v != null && !v.isBlank()).toList();
        }

        boolean checked() {
            return kind != Kind.NOT_CHECKED && !values.isEmpty();
        }

        boolean identifier() {
            return kind == Kind.DIGITS || kind == Kind.IDENTIFIER;
        }

        @Override
        public String toString() {
            return "Field[" + key + ", " + kind + ", " + values.size() + " value(s)" + (primary ? ", primary" : "") + "]";
        }
    }

    /** One page's text and whether OCR read it. */
    public record Page(String text, boolean ocr) {
        @Override
        public String toString() {
            return "Page[" + (ocr ? "OCR" : "typed") + "]";
        }
    }

    /** A document's pages, page 1 first. No pages: its text could not be read. */
    public record DocumentPages(UUID documentId, List<Page> pages) {
        public DocumentPages {
            Objects.requireNonNull(documentId);
            pages = pages == null ? List.of() : List.copyOf(pages);
        }

        @Override
        public String toString() {
            return "DocumentPages[" + documentId + ", " + pages.size() + " page(s)]";
        }
    }

    /**
     * One document's result for one field. {@code page} is the page that decided (1 first), null for Not printed;
     * {@code found} is the value as printed in the own place (Close, Different), for the Review screen only: never in
     * {@link #toString()}.
     */
    public record DocumentResult(UUID documentId, String fieldKey, Result result, Source source, Integer page,
                                 String found) {
        @Override
        public String toString() {
            return "DocumentResult[" + documentId + ", " + fieldKey + ", " + result
                    + (source == null ? "" : ", " + source) + (page == null ? "" : ", page " + page) + "]";
        }
    }

    /** One field's outcome for the case, and each document's result. */
    public record FieldOutcome(String key, Outcome outcome, List<DocumentResult> documents) {
        public FieldOutcome {
            documents = List.copyOf(documents);
        }

        @Override
        public String toString() {
            return "FieldOutcome[" + key + ", " + outcome + ", " + documents.size() + " document(s)]";
        }
    }

    public record Checked(List<FieldOutcome> fields) {
        public Checked {
            fields = List.copyOf(fields);
        }

        /** A document is Different, or a Close is not confirmed, or nothing could be read: a person decides. */
        public boolean held() {
            return fields.stream().anyMatch(f -> f.outcome().holds());
        }

        public List<DocumentResult> documents() {
            return fields.stream().flatMap(f -> f.documents().stream()).toList();
        }
    }

    private CaseFieldDocumentCheck() {
    }

    /** Task 0257 (owner 6 Dec 13:45, Q1): how a Close is treated is D19's fixed rule; there is no setting. */
    public static Checked check(List<Field> fields, List<DocumentPages> documents, Map<UUID, List<DocumentPages>> other) {
        Map<String, List<DocumentResult>> perField = new LinkedHashMap<>();
        for (Field field : fields) {
            if (!field.checked()) continue;
            List<DocumentResult> results = new ArrayList<>();
            for (DocumentPages document : documents) results.add(eitherReader(field, fields, document, other)); // 0269a
            perField.put(field.key(), results);
        }
        List<FieldOutcome> outcomes = new ArrayList<>();
        for (Field field : fields) {
            if (!field.checked()) {
                outcomes.add(new FieldOutcome(field.key(), Outcome.NOT_CHECKED, List.of()));
                continue;
            }
            List<DocumentResult> results = perField.get(field.key());
            outcomes.add(new FieldOutcome(field.key(), decide(field, results, perField), results));
        }
        return new Checked(outcomes);
    }

    /**
     * Task 0268: a field required at export that the case has no value for. Each document's own place for the field (after
     * its label) is read, numbers and ids only; a value read there is a DIFFERENT result carrying it (the existing results,
     * so nothing new is stored), else NOT_PRINTED, or NOT_READ when the document's text could not be read. Names, dates,
     * amounts and plain text have no own place and are not looked for: a person enters them. The outcome is always
     * MISSING. {@code expected} is the value's length from the field's rules, or -1 when they set none.
     */
    public static FieldOutcome lookFor(Field field, List<Field> all, int expected, List<DocumentPages> documents) {
        Set<String> others = otherValues(field, all);
        List<DocumentResult> results = new ArrayList<>();
        for (DocumentPages document : documents) {
            UUID id = document.documentId();
            if (document.pages().stream().allMatch(p -> p.text() == null || p.text().isBlank())) {
                results.add(new DocumentResult(id, field.key(), Result.NOT_READ, null, null, null));
                continue;
            }
            DocumentResult found = null;
            for (int p = 0; field.identifier() && found == null && p < document.pages().size(); p++) {
                Page page = document.pages().get(p);
                for (String read : OwnPlace.values(field, page.text(), expected)) {
                    if (others.contains(LooseValues.folded(LooseValues.normalized(read)))) continue;
                    found = new DocumentResult(id, field.key(), Result.DIFFERENT, source(page), p + 1, read);
                    break;
                }
            }
            results.add(found != null ? found : new DocumentResult(id, field.key(), Result.NOT_PRINTED, null, null, null));
        }
        return new FieldOutcome(field.key(), Outcome.MISSING, results);
    }

    /** The case's outcome for one field, from its documents' results. */
    private static Outcome decide(Field field, List<DocumentResult> results, Map<String, List<DocumentResult>> perField) {
        if (results.stream().anyMatch(r -> r.result() == Result.DIFFERENT)) return Outcome.DIFFERENT;
        // Task 0268 part 6: a name one or two letters off goes to a person (typed or scanned), never matched on its own.
        if (field.kind() == Kind.NAME && results.stream().anyMatch(r -> r.result() == Result.CLOSE)) {
            return Outcome.CLOSE_UNCONFIRMED;
        }
        // Task 0257 (owner 13:45, design chat 14:38): every Close needs a confirmation, whichever field it is: a typed
        // document of the case that Matches the field, or another checked field that Matches on the same document.
        // Otherwise a person decides.
        boolean typedMatch = results.stream().anyMatch(r -> r.result() == Result.MATCHES && r.source() == Source.TYPED);
        for (DocumentResult close : results) {
            if (close.result() != Result.CLOSE || typedMatch) continue;
            boolean confirmed = perField.entrySet().stream()
                    .filter(e -> !e.getKey().equals(field.key()))
                    .flatMap(e -> e.getValue().stream())
                    .anyMatch(r -> r.documentId().equals(close.documentId()) && r.result() == Result.MATCHES);
            if (!confirmed) return Outcome.CLOSE_UNCONFIRMED;
        }
        if (results.stream().anyMatch(r -> r.result() == Result.MATCHES || r.result() == Result.CLOSE)) {
            return Outcome.MATCHES;
        }
        // Nothing found: not printed, unless no document could be read at all (then nothing was compared).
        if (results.stream().allMatch(r -> r.result() == Result.NOT_READ)) return Outcome.NOT_READ;
        return Outcome.NOT_PRINTED;
    }

    /** One document's result for one field. */
    static DocumentResult read(Field field, List<Field> all, DocumentPages document) {
        UUID id = document.documentId();
        if (document.pages().stream().allMatch(p -> p.text() == null || p.text().isBlank())) {
            return new DocumentResult(id, field.key(), Result.NOT_READ, null, null, null);
        }
        if (field.kind() == Kind.NAME) return readName(field, document);
        if (!field.identifier()) {
            for (int p = 0; p < document.pages().size(); p++) {
                Page page = document.pages().get(p);
                for (String value : field.values()) {
                    if (Boolean.TRUE.equals(CaseFieldTextCheck.appears(field.kind(), value, page.text()))) {
                        return new DocumentResult(id, field.key(), Result.MATCHES, source(page), p + 1, null);
                    }
                }
            }
            return new DocumentResult(id, field.key(), Result.NOT_PRINTED, null, null, null);
        }

        Set<String> targets = new LinkedHashSet<>();
        for (String v : field.values()) {
            String t = LooseValues.normalized(field.kind() == Kind.DIGITS ? v.replaceAll("\\D", "") : v);
            if (!t.isEmpty()) targets.add(t);
        }
        if (targets.isEmpty()) return new DocumentResult(id, field.key(), Result.NOT_PRINTED, null, null, null);
        // Matches: the value anywhere in the document, whatever separates its pieces (task 0257, "value first").
        for (int p = 0; p < document.pages().size(); p++) {
            Page page = document.pages().get(p);
            if (page.text() != null && LooseValues.placesAcrossAnySeparator(page.text(), targets, 0).stream()
                    .anyMatch(x -> x.different() == 0)) {
                return new DocumentResult(id, field.key(), Result.MATCHES, source(page), p + 1, null);
            }
        }
        // The field's own place: what stands after its label. Task 0257: every own place of the document is read before
        // deciding. A label with a qualifier naming another contract ("Traded-In Contract No.") counts only when the
        // document has no own place under the plain label, as before (fail closed: a traded-in number alone still holds).
        Set<String> others = otherValues(field, all);
        List<OwnRead> reads = new ArrayList<>();
        for (int p = 0; p < document.pages().size(); p++) {
            for (OwnPlace.Read read : OwnPlace.reads(field, document.pages().get(p).text())) {
                if (others.contains(LooseValues.folded(LooseValues.normalized(read.value())))) continue; // another field's
                reads.add(new OwnRead(read, p));
            }
        }
        boolean plainLabel = reads.stream().anyMatch(r -> !r.read().qualified());
        DocumentResult close = null;
        DocumentResult same = null;
        DocumentResult different = null;
        for (OwnRead r : reads) {
            if (plainLabel && r.read().qualified()) continue;
            Page page = document.pages().get(r.page());
            String read = r.read().value();
            String normalized = LooseValues.normalized(read);
            int distance = Integer.MAX_VALUE;
            for (String t : targets) distance = Math.min(distance, LooseValues.distance(normalized, t));
            if (distance == 0) {
                if (same == null) same = new DocumentResult(id, field.key(), Result.MATCHES, source(page), r.page() + 1, null);
            } else if (distance == 1 && page.ocr()) {
                if (close == null) close = new DocumentResult(id, field.key(), Result.CLOSE, Source.OCR, r.page() + 1, read);
            } else if (different == null) {
                different = new DocumentResult(id, field.key(), Result.DIFFERENT, source(page), r.page() + 1, read);
            }
        }
        // Another value in the field's own place holds, whatever else the document shows (fail closed).
        if (different != null) return different;
        if (same != null) return same;
        if (close != null) return close;
        // Task 0257 (owner 11:33, step 2): nothing in the field's own place, but a value of the same length one character
        // off (from six characters) or two off (from eight) is printed anywhere: Close, for the Close rule to decide.
        // Only here, so an own place that differs still holds and nothing that held before passes.
        for (int p = 0; p < document.pages().size(); p++) {
            Page page = document.pages().get(p);
            if (page.text() == null) continue;
            for (LooseValues.Place place : LooseValues.placesAcrossAnySeparator(page.text(), targets, 2)) {
                int n = place.value().length();
                if ((place.different() == 1 && n >= CLOSE_ONE_FROM) || (place.different() == 2 && n >= CLOSE_TWO_FROM)) {
                    return new DocumentResult(id, field.key(), Result.CLOSE, source(page), p + 1,
                            page.text().substring(place.start(), place.end()));
                }
            }
        }
        return new DocumentResult(id, field.key(), Result.NOT_PRINTED, null, null, null);
    }

    /**
     * Task 0268 part 6: a name is read in its own place (after its label) and compared by {@link NameComparison}: the
     * same name is MATCHES, one or two letters off CLOSE (with what was read), else DIFFERENT. Several entered values are
     * several owners, in order. With no own place on any page, the name is looked for anywhere as before (WORDS).
     */
    static DocumentResult readName(Field field, DocumentPages document) {
        UUID id = document.documentId();
        String entered = String.join(" and ", field.values());
        DocumentResult close = null;
        DocumentResult same = null;
        for (int p = 0; p < document.pages().size(); p++) {
            Page page = document.pages().get(p);
            for (String read : OwnPlace.names(field, page.text())) {
                switch (NameComparison.compare(entered, read)) {
                    case MATCHES -> {
                        if (same == null) same = new DocumentResult(id, field.key(), Result.MATCHES, source(page), p + 1, null);
                    }
                    case CLOSE -> {
                        if (close == null) close = new DocumentResult(id, field.key(), Result.CLOSE, source(page), p + 1, read);
                    }
                    case DIFFERENT -> {
                        return new DocumentResult(id, field.key(), Result.DIFFERENT, source(page), p + 1, read);
                    }
                }
            }
        }
        if (same != null) return same;
        if (close != null) return close;
        for (int p = 0; p < document.pages().size(); p++) {
            Page page = document.pages().get(p);
            for (String value : field.values()) {
                if (Boolean.TRUE.equals(CaseFieldTextCheck.appears(Kind.WORDS, value, page.text()))) {
                    return new DocumentResult(id, field.key(), Result.MATCHES, source(page), p + 1, null);
                }
            }
        }
        return new DocumentResult(id, field.key(), Result.NOT_PRINTED, null, null, null);
    }

    /** An own place's read value and the page it is on (0 first). */
    private record OwnRead(OwnPlace.Read read, int page) {
        @Override
        public String toString() {
            return "OwnRead[page " + (page + 1) + (read.qualified() ? ", qualified" : "") + "]";
        }
    }

    private static Source source(Page page) {
        return page.ocr() ? Source.OCR : Source.TYPED;
    }

    /** Other fields' values (folded): a value of another field read after a label is never this field's. */
    private static Set<String> otherValues(Field field, List<Field> all) {
        Set<String> out = new HashSet<>();
        for (Field other : all) {
            if (other == field) continue;
            for (String v : other.values()) {
                String n = LooseValues.normalized(v);
                if (n.length() >= 4) out.add(LooseValues.folded(n));
            }
        }
        return out;
    }

    /**
     * The values printed in a field's own place on a page: after a label made of the field's display name (case and
     * punctuation ignored; "Number", "No.", "No", "#", "Nbr", "Num" and "ID" are one word, and a trailing one may be
     * left out when a value with a digit follows), on the same line or, when
     * nothing follows it there, at the start of the next line. A value read there must look like the field's values
     * (a number for a number, close to its length): a sentence that names the label is not a place.
     */
    static final class OwnPlace {
        private static final Set<String> NUMBER_WORDS = Set.of("number", "no", "nbr", "num", "id", "#");
        private static final String NUMBER = "(?:number|nbr|num|no\\.?|id|#)";
        private static final Pattern LABEL_WORD = Pattern.compile("[\\p{L}\\d]+|#");
        private static final Pattern DIGIT_PIECE = Pattern.compile("[0-9OoDQIl|SBZG]*[0-9][0-9OoDQIl|SBZG]*");
        private static final Pattern ID_PIECE = Pattern.compile("[\\p{L}\\d]+");
        private static final int LENGTH_SLACK = 3;

        private OwnPlace() {
        }

        static Pattern label(String displayName) {
            List<String> parts = new ArrayList<>();
            Matcher m = LABEL_WORD.matcher(displayName == null ? "" : displayName);
            while (m.find()) {
                String w = m.group();
                parts.add(NUMBER_WORDS.contains(w.toLowerCase(java.util.Locale.ROOT)) ? NUMBER : Pattern.quote(w));
            }
            if (parts.isEmpty()) return null;
            String words;
            if (parts.size() > 1 && parts.get(parts.size() - 1).equals(NUMBER)) {
                // A trailing number word may be left out ("Account / Contract 734-…" is the contract's place); group 1
                // tells whether it was there.
                words = String.join("[\\s.:_\\-]*", parts.subList(0, parts.size() - 1))
                        + "(?:[\\s.:_\\-]*(" + NUMBER + "))?";
            } else {
                words = String.join("[\\s.:_\\-]*", parts);
            }
            // "No" never starts a longer word ("Notes"); a value may follow it at once ("No.6100").
            return Pattern.compile("(?<![\\p{L}\\d])" + words + "(?!\\p{L})",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }

        /** Without its number word, a label's value must hold a digit ("Contract 734-…", not "Contract Holder Smith"). */
        private static boolean shortLabel(Matcher m) {
            return m.groupCount() >= 1 && m.group(1) == null;
        }

        /**
         * Task 0257: words before a label that make it another contract's ("Traded-In Contract No.", "Previous Contract
         * #"), on the label's line, ending at most one word before it; each starts a word ("Hold" is no "old").
         */
        private static final Pattern QUALIFIER = Pattern.compile(
                "(?<![\\p{L}\\d])(?:traded[\\s\\-]*in|trade[\\s\\-]*in|previous|prior|old|former|original|co)[\\s\\-]*(?:\\S+\\s+)?$",
                Pattern.CASE_INSENSITIVE);

        /** A value read in an own place, and whether its label carries a qualifier (task 0257). */
        record Read(String value, boolean qualified) {
            @Override
            public String toString() {
                return "Read[" + (qualified ? "qualified" : "plain") + "]";
            }
        }

        static List<String> values(Field field, String text) {
            return reads(field, text).stream().map(Read::value).toList();
        }

        /** Task 0268: {@code expected} below 0 takes a value of any length (a missing field whose rules set none). */
        static List<String> values(Field field, String text, int expected) {
            return reads(field, text, expected).stream().map(Read::value).toList();
        }

        /** Whether the label at {@code start} has a qualifier before it on its line. */
        static boolean qualified(String text, int start) {
            int lineStart = text.lastIndexOf('\n', start - 1) + 1;
            String before = text.substring(lineStart, start);
            return QUALIFIER.matcher(before).find();
        }

        static List<Read> reads(Field field, String text) {
            int expected = field.values().stream()
                    .mapToInt(v -> LooseValues.normalized(field.kind() == Kind.DIGITS ? v.replaceAll("\\D", "") : v).length())
                    .max().orElse(0);
            return reads(field, text, expected);
        }

        /** Task 0268: {@code expected} below 0 takes a value of any length. */
        static List<Read> reads(Field field, String text, int expected) {
            List<Read> out = new ArrayList<>();
            if (text == null || text.isBlank()) return out;
            Pattern label = label(field.label());
            if (label == null) return out;
            Matcher m = label.matcher(text);
            while (m.find()) {
                int lineEnd = text.indexOf('\n', m.end());
                String rest = text.substring(m.end(), lineEnd < 0 ? text.length() : lineEnd);
                String read = run(field.kind(), rest);
                if (read.isEmpty() && rest.isBlank() && lineEnd >= 0) {
                    // Directly under the label: the next line that has something on it.
                    int start = lineEnd + 1;
                    while (start < text.length()) {
                        int end = text.indexOf('\n', start);
                        String line = text.substring(start, end < 0 ? text.length() : end);
                        if (!line.isBlank()) {
                            read = run(field.kind(), line);
                            break;
                        }
                        if (end < 0) break;
                        start = end + 1;
                    }
                }
                if (!read.isEmpty() && shortLabel(m) && !read.matches(".*\\d.*")) continue;
                if (!read.isEmpty() && (expected < 0
                        || Math.abs(LooseValues.normalized(read).length() - expected) <= LENGTH_SLACK)) {
                    out.add(new Read(read, qualified(text, m.start())));
                }
            }
            return out;
        }

        /**
         * Task 0268 part 6: the names printed in a name field's own place: after its label, the rest of the line (or the
         * next line with something on it), up to a tab, a "|" or a wider gap (the next column). Letters only: a value with
         * a digit is not a name.
         */
        static List<String> names(Field field, String text) {
            List<String> out = new ArrayList<>();
            if (text == null || text.isBlank()) return out;
            Pattern label = label(field.label());
            if (label == null) return out;
            Matcher m = label.matcher(text);
            while (m.find()) {
                int lineEnd = text.indexOf('\n', m.end());
                String read = name(text.substring(m.end(), lineEnd < 0 ? text.length() : lineEnd));
                if (read.isEmpty() && lineEnd >= 0 && text.substring(m.end(), lineEnd).isBlank()) {
                    int start = lineEnd + 1;
                    while (start < text.length()) {
                        int end = text.indexOf('\n', start);
                        String line = text.substring(start, end < 0 ? text.length() : end);
                        if (!line.isBlank()) {
                            read = name(line);
                            break;
                        }
                        if (end < 0) break;
                        start = end + 1;
                    }
                }
                if (!read.isEmpty() && read.chars().anyMatch(Character::isLetter) && read.chars().noneMatch(Character::isDigit)) {
                    out.add(read);
                }
            }
            return out;
        }

        private static final Pattern COLUMN_GAP = Pattern.compile("\\t|\\||\\s{3,}");

        static String name(String rest) {
            int i = 0;
            while (i < rest.length() && (Character.isWhitespace(rest.charAt(i)) || ":#=-–.".indexOf(rest.charAt(i)) >= 0)) i++;
            String line = rest.substring(i);
            Matcher gap = COLUMN_GAP.matcher(line);
            return (gap.find() ? line.substring(0, gap.start()) : line).strip();
        }

        /**
         * The value at the start of a line's rest (after ":", "#", "-" and spaces): pieces joined by single spaces, dashes,
         * dots or slashes. A number's pieces hold a digit (OCR look-alikes allowed); an id's next piece after a space holds
         * a digit, so a following word is not taken in.
         */
        static String run(Kind kind, String rest) {
            int i = 0;
            while (i < rest.length() && (Character.isWhitespace(rest.charAt(i)) || ":#=-–.".indexOf(rest.charAt(i)) >= 0)) i++;
            Pattern piece = kind == Kind.DIGITS ? DIGIT_PIECE : ID_PIECE;
            StringBuilder read = new StringBuilder();
            int at = i;
            while (at < rest.length()) {
                int end = at;
                while (end < rest.length() && (Character.isLetterOrDigit(rest.charAt(end)) || rest.charAt(end) == '|')) end++;
                String p = rest.substring(at, end);
                if (p.isEmpty() || !piece.matcher(p).matches()) break;
                boolean afterSpace = read.length() > 0 && rest.charAt(at - 1) == ' ';
                if (afterSpace && kind != Kind.DIGITS && !p.matches(".*\\d.*")) break;
                read.append(rest, read.length() == 0 ? at : at - 1, end);
                if (end >= rest.length()) break;
                char joiner = rest.charAt(end);
                if (" -./".indexOf(joiner) < 0) break;
                if (end + 1 < rest.length() && (rest.charAt(end + 1) == ' ' || " -./".indexOf(rest.charAt(end + 1)) >= 0)) break;
                at = end + 1;
            }
            return read.toString().trim();
        }
    }

    // ---- Task 0269a (owner 6 Dec 22:30; design chat 22:36) ---------------------------------------------------------------

    /** As {@link #check(List, List, Map)} with no other reading: the document as LexaVault read it. */
    public static Checked check(List<Field> fields, List<DocumentPages> documents) {
        return check(fields, documents, Map.of());
    }

    /**
     * Task 0269a: one document's result for one field, and when it does not Match, the same document as each other reader
     * read it ({@code other}, by document id): the first of those that Matches the field (the exact value, by the same
     * value-first rule) stands instead, since a misread can't make the exact case value by chance. Otherwise the first
     * result stands as it was: another reading never makes a result Close or Different.
     */
    static DocumentResult eitherReader(Field field, List<Field> all, DocumentPages document,
                                       Map<UUID, List<DocumentPages>> other) {
        DocumentResult first = read(field, all, document);
        if (first.result() == Result.MATCHES || other == null) return first;
        for (DocumentPages reading : other.getOrDefault(document.documentId(), List.of())) {
            DocumentResult again = read(field, all, reading);
            if (again.result() == Result.MATCHES) return again;
        }
        return first;
    }

    /** Task 0269a: one document's result for one field as {@code document} reads it (for the screen's reads). */
    public static DocumentResult readOne(Field field, List<Field> all, DocumentPages document) {
        return read(field, all, document);
    }
}
