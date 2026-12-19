package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Task 0162: a page's words with their places, the input of {@link OwnLabelRule}. Two builders give one model:
 * {@link #fromPageText} from read words with boxes (OCR, typed pages with spans), {@link #fromText} from plain page
 * text, where each text line is a row and the character column is the x position. In memory only.
 */
public final class PageWords {

    private static final Pattern WORD = Pattern.compile("\\S+");

    private final String text;
    private final List<PageWord> words;
    private final boolean boxesKnown;

    private PageWords(String text, List<PageWord> words, boolean boxesKnown) {
        this.text = text == null ? "" : text;
        List<PageWord> split = hashSplit(hyphenSplit(OwnLabelRule.idDateForms() ? slashSplit(words) : words));
        List<PageWord> glued = gluedLabelValue ? gluedSplit(split) : split;
        this.words = List.copyOf(OwnLabelRule.titleNumberOn() ? numberWordSplit(glued) : glued);
        this.boxesKnown = boxesKnown;
    }

    private static volatile boolean gluedLabelValue =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.GLUED_LABEL_VALUE_DEFAULT);

    /**
     * Whether a label glued to its value by a colon or semicolon, with no space ("CVV2:482", "DOB:03/14/1962"), is
     * read as the label and the value. Default off.
     */
    public static void gluedLabelValue(boolean on) {
        gluedLabelValue = on;
    }

    public static boolean gluedLabelValue() {
        return gluedLabelValue;
    }

    /** Letters (a digit may follow the first letter: "CVV2"), then ":" or ";", then the rest. */
    private static final Pattern GLUED = Pattern.compile("(\\p{L}[\\p{L}\\p{N}]*[:;])(\\S+)");

    /**
     * A scan or fax can close the space after a label's colon, so "CVV2: 482" is read as one word "CVV2:482" and no
     * label is found next to the value. Such a word is read as the label with its colon and the value, each with its
     * share of the box, only when the part before the colon is a word of a language-pack label phrase and the part
     * after it holds a digit. Any other word stays as read.
     */
    static List<PageWord> gluedSplit(List<PageWord> words) {
        List<PageWord> out = new ArrayList<>(words.size());
        for (PageWord w : words) {
            String t = w.text();
            Matcher m = GLUED.matcher(t);
            if (!m.matches() || m.group(2).chars().noneMatch(Character::isDigit)) {
                out.add(w);
                continue;
            }
            String label = m.group(1);
            String key = label.substring(0, label.length() - 1).toLowerCase(java.util.Locale.ROOT);
            if (!PACK_WORDS.contains(key)) {
                out.add(w);
                continue;
            }
            int cut = m.end(1);
            double share = t.length();
            out.add(new PageWord(label, w.start(), w.start() + cut, w.left(), w.top(), w.width() * cut / share,
                    w.height(), w.confidence()));
            out.add(new PageWord(m.group(2), w.start() + cut, w.end(), w.left() + w.width() * cut / share, w.top(),
                    w.width() * (t.length() - cut) / share, w.height(), w.confidence()));
        }
        return out;
    }





    /** A number word ("No", "Nbr", "Num", "Number") with a ".", ":" or "#" after it, then the rest of the word. */
    private static final Pattern NUMBER_WORD_GLUED =
            Pattern.compile("(?i)((?:no|nr|nbr|num|number)[.:#])(\\S+)");

    /**
     * OCR often reads a bold "NO. S1234567" as one word, "NO.S1234567", so nothing names the number before it. Such a
     * word is read as the number word with its mark and the value, each with its share of the box, only when the part
     * after the mark holds a digit. Any other word stays as read.
     */
    static List<PageWord> numberWordSplit(List<PageWord> words) {
        List<PageWord> out = new ArrayList<>(words.size());
        for (PageWord w : words) {
            String t = w.text();
            Matcher m = NUMBER_WORD_GLUED.matcher(t);
            if (!m.matches() || m.group(2).chars().noneMatch(Character::isDigit)) {
                out.add(w);
                continue;
            }
            int cut = m.end(1);
            double share = t.length();
            out.add(new PageWord(m.group(1), w.start(), w.start() + cut, w.left(), w.top(), w.width() * cut / share,
                    w.height(), w.confidence()));
            out.add(new PageWord(m.group(2), w.start() + cut, w.end(), w.left() + w.width() * cut / share, w.top(),
                    w.width() * (t.length() - cut) / share, w.height(), w.confidence()));
        }
        return out;
    }

    /** A capitalised abbreviation with a glued "#" read as a letter (E, I, H) or a glued "NO", a stop or colon after. */
    private static final java.util.regex.Pattern HASH_MISREAD =
            java.util.regex.Pattern.compile("([B-DF-HJ-NP-TV-Z]{3,4})(E|I|H|NO)([.:#]?)");

    /**
     * Check 1 cause 3 (design chat 15 Dec 00:47; 10b's handwritten credit app and a purchase's "Co-Owner SSNE"): OCR reads
     * the label "SSN#" as "SSNE" or "SSNI" and "SSN No" as "SSNNO", so no label is found. Such a word is read as the
     * label word with its "#" ("SSN#", the same box), or as the label word and "No", each with its share of the box, only when the label word is one of the pack's
     * one-word labels of 3-4 capitals **with no vowel** (SSN, DLN, CVV, RTN, PPT: none of them plus a letter is an
     * English word, unlike PIN/PINE, POP/POPE or BORN/BORNE), and the whole word is not itself a pack word ("DLI",
     * "DLNO" already label as written). Nothing else changes.
     */
    static List<PageWord> hashSplit(List<PageWord> words) {
        List<PageWord> out = new ArrayList<>(words.size());
        for (PageWord w : words) {
            String t = w.text();
            Matcher m = HASH_MISREAD.matcher(t);
            if (!m.matches() || !ONE_WORD_LABELS.contains(m.group(1).toLowerCase(java.util.Locale.ROOT))
                    || PACK_WORDS.contains(KindLabels.key(w))) {
                out.add(w);
                continue;
            }
            if (!"NO".equals(m.group(2))) {
                // "SSNE" is "SSN#": one word as before, its "#" restored (KindLabels.key drops it).
                out.add(new PageWord(m.group(1) + "#" + m.group(3), w.start(), w.end(), w.left(), w.top(), w.width(),
                        w.height(), w.confidence()));
                continue;
            }
            int cut = m.end(1);
            double share = t.length();
            out.add(new PageWord(m.group(1), w.start(), w.start() + cut, w.left(), w.top(),
                    w.width() * cut / share, w.height(), w.confidence()));
            out.add(new PageWord("No" + m.group(3), w.start() + cut, w.end(), w.left() + w.width() * cut / share, w.top(),
                    w.width() * (t.length() - cut) / share, w.height(), w.confidence()));
        }
        return out;
    }

    /** The pack's labels of one word, as written (lower case). */
    private static final java.util.Set<String> ONE_WORD_LABELS = KindLabels.ALL.stream()
            .filter(p -> p.words().size() == 1).map(p -> p.words().get(0))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private static final java.util.regex.Pattern LETTERS_HYPHENED = java.util.regex.Pattern.compile("\\p{L}+(?:-\\p{L}+)+");
    private static final java.util.regex.Pattern LETTERS = java.util.regex.Pattern.compile("\\p{L}+");

    /**
     * W10 (ts1w-39's faxed points contract, round 20261214-170208): the column header "Social-Security #" is one word,
     * so no label phrase ("social security") matched it and another label claimed the SSN. A word of letters joined by
     * hyphens is read as its parts, each with its share of the word's box, only when (C's look 12:55) the word is not
     * itself a word of a language-pack phrase ("d-o-b", "dl-no", "pre-screen" keep matching as written) and its parts
     * hold a label phrase ("co-borrower" stays one word for every other rule). A word with any digit is never split.
     */
    static List<PageWord> hyphenSplit(List<PageWord> words) {
        List<PageWord> out = new ArrayList<>(words.size());
        for (PageWord w : words) {
            String key = KindLabels.key(w);
            if (!LETTERS_HYPHENED.matcher(key).matches() || PACK_WORDS.contains(key)) {
                out.add(w);
                continue;
            }
            List<String> parts = new ArrayList<>();
            Matcher letters = LETTERS.matcher(key);
            while (letters.find()) parts.add(letters.group());
            if (!holdsPhrase(parts)) {
                out.add(w);
                continue;
            }
            String t = w.text();
            Matcher part = LETTERS.matcher(t);
            double share = t.length();
            while (part.find()) {
                out.add(new PageWord(part.group(), w.start() + part.start(), w.start() + part.end(),
                        w.left() + w.width() * part.start() / share, w.top(),
                        w.width() * (part.end() - part.start()) / share, w.height(), w.confidence()));
            }
        }
        return out;
    }

    /** A part between slashes: letters, hyphens inside ("Pass-Nr"), a closing full stop ("No."). */
    private static final Pattern SLASH_PART = Pattern.compile("\\p{L}+(?:-\\p{L}+)*\\.?");
    private static final Pattern PARTS_SLASHED =
            Pattern.compile(SLASH_PART.pattern() + "(?:/" + SLASH_PART.pattern() + ")+[.:]?");

    /**
     * A label of several languages read with its slashes glued to the words ("NACIMIENTO/DATE OF BIRTH/DATE DE
     * NAISSANCE" read as "NACIMIENTO/DATE", "OF", "BIRTH/DATE"; "Pass-Nr./Passport No./Passeport N°" read as
     * "Pass-Nr/Passport", "No./Passeport"): such a word is read as its parts, each with its share of the box, when one
     * of them is a word of four letters or more of a date of birth's or an identity document's caption ("DATE",
     * "BIRTH", "PASSPORT", "VALID"), or when its first part ends such a caption's label phrase with the words just
     * before it ("Passport" then "No."). A part keeps its hyphens and its closing full stop. Other slashed words stay
     * whole: short joining words ("and/or"), and another kind's slashed label or a part ending one ("SSN/ITIN" is one
     * label of the SSN; "Individual Taxpayer" then "ID/NIF" stays as read).
     */
    static List<PageWord> slashSplit(List<PageWord> words) {
        List<PageWord> out = new ArrayList<>(words.size());
        for (PageWord w : words) {
            String t = w.text();
            if (!PARTS_SLASHED.matcher(t).matches()) {
                out.add(w);
                continue;
            }
            List<int[]> parts = new ArrayList<>();
            Matcher part = SLASH_PART.matcher(t);
            while (part.find()) parts.add(new int[] {part.start(), part.end()});
            boolean labelWord = parts.stream().anyMatch(p -> {
                String k = t.substring(p[0], p[1]).replace(".", "").toLowerCase(java.util.Locale.ROOT);
                return k.length() >= 4 && ID_CAPTION_WORDS.contains(k);
            });
            String first = t.substring(parts.get(0)[0], parts.get(0)[1]).replace(".", "")
                    .toLowerCase(java.util.Locale.ROOT);
            if (!labelWord && !endsIdCaptionPhrase(out, first)) {
                out.add(w);
                continue;
            }
            double share = t.length();
            for (int[] p : parts) {
                out.add(new PageWord(t.substring(p[0], p[1]), w.start() + p[0], w.start() + p[1],
                        w.left() + w.width() * p[0] / share, w.top(), w.width() * (p[1] - p[0]) / share, w.height(),
                        w.confidence()));
            }
        }
        return out;
    }

    /**
     * {@code last} ends a label phrase of two words or more of a date of birth's or an identity document's caption,
     * whose other words are the last ones of {@code before}. Another kind's phrase never splits a word: its parts are
     * no caption of several languages.
     */
    private static boolean endsIdCaptionPhrase(List<PageWord> before, String last) {
        for (KindLabels.Phrase phrase : KindLabels.ALL) {
            List<String> pw = phrase.words();
            int n = pw.size();
            if (n < 2 || phrase.misreadOnly() || n - 1 > before.size() || !pw.get(n - 1).equals(last)) continue;
            if (phrase.kinds().stream().noneMatch(ID_CAPTION_KINDS::contains)) continue;
            boolean same = true;
            for (int k = 0; k < n - 1 && same; k++) {
                same = KindLabels.matches(pw.get(k), before.get(before.size() - (n - 1) + k));
            }
            if (same) return true;
        }
        return false;
    }

    /** Every word of every label phrase of the language pack, as written (hyphened ones whole). */
    private static final java.util.Set<String> PACK_WORDS = KindLabels.ALL.stream()
            .flatMap(p -> p.words().stream()).collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** The kinds an identity document's captions name: its holder's date of birth and its own number. */
    private static final Set<EntityType> ID_CAPTION_KINDS = EnumSet.of(EntityType.DATE_OF_BIRTH,
            EntityType.PASSPORT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.NATIONAL_ID_NUMBER);

    /** The words of those kinds' labels and of the date roles an identity document prints (issued, valid until). */
    private static final Set<String> ID_CAPTION_WORDS = Stream.concat(
                    KindLabels.ALL.stream().filter(p -> p.kinds().stream().anyMatch(ID_CAPTION_KINDS::contains))
                            .flatMap(p -> p.words().stream()),
                    LanguagePack.DATE_ROLE.stream().flatMap(List::stream))
            .collect(Collectors.toUnmodifiableSet());

    /** The parts hold one of the pack's label phrases, word for word. */
    private static boolean holdsPhrase(List<String> parts) {
        for (KindLabels.Phrase phrase : KindLabels.ALL) {
            List<String> pw = phrase.words();
            for (int i = 0; i + pw.size() <= parts.size(); i++) {
                if (parts.subList(i, i + pw.size()).equals(pw)) return true;
            }
        }
        return false;
    }

    /** Task 0324: words already placed (a turned line set upright, {@link TurnedLine}). */
    static PageWords placed(String text, List<PageWord> words) {
        return new PageWords(text, words, true);
    }

    /** Plain text: line i is row i (top i, height 1), a word's character column is its left edge. */
    public static PageWords fromText(String text) {
        String t = text == null ? "" : text;
        List<PageWord> words = new ArrayList<>();
        int lineStart = 0;
        int row = 0;
        while (lineStart <= t.length()) {
            int lineEnd = t.indexOf('\n', lineStart);
            if (lineEnd < 0) lineEnd = t.length();
            Matcher m = WORD.matcher(t).region(lineStart, lineEnd);
            while (m.find()) {
                words.add(new PageWord(m.group(), m.start(), m.end(), m.start() - lineStart, row,
                        m.end() - m.start(), 1, 1.0));
            }
            row++;
            lineStart = lineEnd + 1;
        }
        return new PageWords(t, words, false);
    }

    /** Words with boxes need at least this share of the page's words, or the page is read as plain text. */
    private static final double MIN_PLACED_SHARE = 0.9;

    /**
     * Read words with boxes. A word is the text between spaces; its box is the union of the parts of the spans inside
     * it (typed pages give one span per character, OCR one per word, a form field one for its whole value: a span is cut
     * by its characters). No spans, or too few words placed: as plain text.
     */
    public static PageWords fromPageText(PageText page) {
        if (page == null) return fromText("");
        String t = page.text();
        if (page.spans().isEmpty()) return fromText(t);
        List<TextSpan> spans = page.spans().stream()
                .filter(s -> s.startOffset() >= 0 && s.endOffset() <= t.length() && s.endOffset() > s.startOffset())
                .sorted(Comparator.comparingInt(TextSpan::startOffset)).toList();
        List<PageWord> words = new ArrayList<>();
        int total = 0;
        int from = 0;
        Matcher m = WORD.matcher(t);
        while (m.find()) {
            total++;
            while (from < spans.size() && spans.get(from).endOffset() <= m.start()) from++;
            double left = Double.MAX_VALUE;
            double top = Double.MAX_VALUE;
            double right = -Double.MAX_VALUE;
            double bottom = -Double.MAX_VALUE;
            double confidence = 1.0;
            for (int i = from; i < spans.size() && spans.get(i).startOffset() < m.end(); i++) {
                TextSpan s = spans.get(i);
                int a = Math.max(s.startOffset(), m.start());
                int b = Math.min(s.endOffset(), m.end());
                if (b <= a) continue;
                int length = s.endOffset() - s.startOffset();
                double x0 = s.left() + s.width() * (a - s.startOffset()) / length;
                double x1 = s.left() + s.width() * (b - s.startOffset()) / length;
                left = Math.min(left, x0);
                right = Math.max(right, x1);
                top = Math.min(top, s.top());
                bottom = Math.max(bottom, s.top() + s.height());
                confidence = Math.min(confidence, s.confidence());
            }
            if (right > left && bottom > top) {
                words.add(new PageWord(m.group(), m.start(), m.end(), left, top, right - left, bottom - top, confidence));
            }
        }
        if (total == 0 || words.size() < total * MIN_PLACED_SHARE) return fromText(t);
        // Task 0209: one reading per place (a page's own text added after OCR's reads its words again).
        return new PageWords(t, OneReading.fold(words, PageWord::text, PageWord::left, PageWord::top, PageWord::width,
                PageWord::height), true);
    }

    public String text() {
        return text;
    }

    public List<PageWord> words() {
        return words;
    }

    /** True when the words carry real boxes (read pages); false for plain text (rows are text lines). */
    public boolean boxesKnown() {
        return boxesKnown;
    }

    private java.util.Set<String> keys;

    /** The page's words as labels compare them, once. */
    java.util.Set<String> keys() {
        if (keys == null) {
            java.util.Set<String> k = new java.util.HashSet<>();
            for (PageWord w : words) {
                String key = KindLabels.key(w);
                k.add(key);
                if (key.chars().anyMatch(Character::isLetter)) {
                    k.add(KindLabels.lettersFor(key, 'i'));
                    k.add(KindLabels.lettersFor(key, 'l'));
                    if (KindLabels.letterPairs) k.add(KindLabels.pairsFor(key));
                }
            }
            keys = k;
        }
        return keys;
    }

    /** The words that share characters with {@code place} (text) or whose centre lies in it (box), in text order. */
    public List<PageWord> wordsAt(ValuePlace place) {
        List<PageWord> found = new ArrayList<>();
        for (PageWord w : words) {
            if (place.isBox()) {
                double cx = w.left() + w.width() / 2;
                double cy = w.centre();
                if (cx >= place.left() && cx <= place.left() + place.width()
                        && cy >= place.top() && cy <= place.top() + place.height()) {
                    found.add(w);
                }
            } else if (w.start() < place.end() && place.start() < w.end()) {
                found.add(w);
            }
        }
        return found;
    }

    @Override
    public String toString() {
        return "PageWords[words=" + words.size() + ", boxes=" + boxesKnown + "]";
    }
}
