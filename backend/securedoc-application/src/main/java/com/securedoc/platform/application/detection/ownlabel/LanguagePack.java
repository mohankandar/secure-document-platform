package com.securedoc.platform.application.detection.ownlabel;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Task 0313 (design chat 9 Dec 13:00, Q1): the language pack's first lists, one resource a language under
 * {@code detection/labels/} ({@link #LANGUAGES}). A list is the union of every language's phrases for its key. Words are
 * compared as {@link #normal} makes them: lower case, accents and the marks around a word dropped ("Válido" = "valido",
 * "No." = "no"), so OCR that loses an accent still matches. A missing or unreadable resource, or a list with no phrase,
 * stops the class from loading (fail closed: a switch never runs on an empty list). {@code KindLabels}' lists move here
 * later with the language-pack work.
 */
public final class LanguagePack {

    /** The languages read, in this order. */
    static final List<String> LANGUAGES = List.of("en", "es", "pt", "de", "nl");

    /** An SSN-shaped value whose only label beside it is one of these is a business's own number. */
    static final List<List<String>> BUSINESS_IDENTIFIER = load("business-identifier");

    /** A date's role other than birth: issue, expiry, validity. */
    static final List<List<String>> DATE_ROLE = load("date-role");

    /** Words naming an ID-1 card (a driving licence, an ID card) in its title. */
    static final List<List<String>> CARD_TITLE = load("card-title");

    /** Owner 14 Dec 08:51: words naming an identity document (a passport, an ID card) in its title, with {@link #CARD_TITLE}. */
    static final List<List<String>> ID_PAGE_TITLE = load("id-page-title");

    /** The card field codes that give a date its role (4a issue, 4b expiry), only on a card's page. */
    static final List<List<String>> CARD_DATE_ROLE_CODE = load("card-date-role-code");

    /** W10 cause 2: words that say a number near them is a payment card ("Cardholder copy", "Good thru", "Visa"). */
    static final List<List<String>> CARD_CONTEXT = load("card-context");

    /** W10 (ssn-named-kind-quote): the tax-ID words a quote must not hold besides the SSN and ITIN labels. */
    static final List<List<String>> TAX_ID_WORD = load("tax-id-word");

    /** Single words naming a business's own number, a veto near a value ({@code BusinessIdentifierLabels}). */
    private static final List<String> BUSINESS_WORD = load("business-word").stream().map(p -> String.join(" ", p)).toList();

    private LanguagePack() {
    }

    /** The business words, in the pack's order. */
    public static List<String> businessWords() {
        return BUSINESS_WORD;
    }

    /** W10 (ssn-named-kind-quote): the words, in order, hold a business identifier's phrase anywhere. */
    public static boolean containsBusinessIdentifier(String text) {
        return contains(words(text), BUSINESS_IDENTIFIER);
    }

    /** W10 (ssn-named-kind-quote, design chat 15:23): the longest business-identifier phrase the words hold, as the pack has it. */
    public static java.util.Optional<String> businessIdentifierIn(String text) {
        List<String> w = words(text);
        List<String> longest = null;
        for (List<String> phrase : BUSINESS_IDENTIFIER) {
            if (Collections.indexOfSubList(w, phrase) >= 0 && (longest == null || phrase.size() > longest.size())) longest = phrase;
        }
        return java.util.Optional.ofNullable(longest).map(p -> String.join(" ", p));
    }

    /** W10 (ssn-named-kind-quote): the words hold an SSN or ITIN label phrase, or a tax-ID word ({@code tax-id-word}). */
    public static boolean namesSsnOrTaxId(String text) {
        List<String> w = words(text);
        if (contains(w, TAX_ID_WORD)) return true;
        for (String kind : List.of("SSN", "ITIN")) {
            for (List<String> phrase : kindLabels(kind)) {
                List<String> p = words(String.join(" ", phrase));
                if (!p.isEmpty() && Collections.indexOfSubList(w, p) >= 0) return true;
            }
        }
        return false;
    }

    /** True when the label as printed ends with a business identifier's phrase, a filler such as "No." or "#" after it allowed. */
    public static boolean isBusinessIdentifier(String labelWords) {
        return endsWithPhrase(words(labelWords), BUSINESS_IDENTIFIER);
    }

    /** True when the label as printed ends with a date role's phrase ("Date of expiration", "Válido hasta /"). */
    public static boolean isDateRole(String labelWords) {
        return endsWithPhrase(words(labelWords), DATE_ROLE);
    }

    /** True when the words, in order, hold a date role's phrase anywhere ("Válido hasta / Gültig bis / Geldig tot"). */
    public static boolean containsDateRole(String text) {
        return contains(words(text), DATE_ROLE);
    }

    /** A card title's phrases that name a driving licence ("driver license"), not an ID card's. */
    private static final List<List<String>> LICENCE_TITLE = CARD_TITLE.stream()
            .filter(p -> p.stream().anyMatch(w -> w.startsWith("licen"))).toList();

    /** True when the words, in order, contain a title that names a driving licence ("TENNESSEE DRIVER LICENSE"). */
    public static boolean namesDrivingLicence(String text) {
        return contains(words(text), LICENCE_TITLE);
    }

    /** A title stands at a line's start: at most this many words before its phrase ("STATE OF TENNESSEE DRIVER LICENSE"). */
    public static final int TITLE_WORDS_BEFORE = 3;

    /**
     * True when one of the page's lines is a title that names a driving licence ("TENNESSEE DRIVER LICENSE"), not a
     * field's label that names one ("Driver's license no. D123…" on a form: a value or a number word follows it).
     */
    public static boolean titledDrivingLicence(String pageText) {
        if (pageText == null) return false;
        for (String line : pageText.split("\\R")) {
            if (namesDrivingLicence(line) && isIdTitle(line, TITLE_WORDS_BEFORE)) return true;
        }
        return false;
    }

    /** True when the words, in order, contain a card title's phrase ("CARTEIRA NACIONAL DE HABILITACAO"). */
    public static boolean namesCard(String text) {
        return contains(words(text), CARD_TITLE);
    }

    /**
     * Owner 14 Dec 08:51 (ID pages to a person): the line is an identity document's title. It holds a card or ID title's
     * phrase with at most {@code maxBefore} words before it, and no value: no digit, no "#" or ":", and no number word
     * after the phrase ("Driver's License No.", "Driver License: D123…" on a form are field labels, not titles).
     */
    public static boolean isIdTitle(String line, int maxBefore) {
        if (line == null || line.indexOf('#') >= 0 || line.indexOf(':') >= 0) return false;
        List<String> w = words(line);
        for (List<List<String>> list : List.of(CARD_TITLE, ID_PAGE_TITLE)) {
            for (List<String> phrase : list) {
                int at = Collections.indexOfSubList(w, phrase);
                if (at < 0 || at > maxBefore) continue;
                List<String> before = w.subList(0, at);
                // A number or another field's label before it ("Date of birth | Driver's license"): a table's header.
                if (before.stream().anyMatch(x -> x.chars().anyMatch(Character::isDigit))) continue;
                if (holdsFieldLabel(before)) continue;
                List<String> after = w.subList(at + phrase.size(), w.size());
                if (after.stream().noneMatch(x -> TRAILING_FILLER.contains(x) || x.chars().anyMatch(Character::isDigit))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Every kind's own label phrases ({@code kind.<KEY>.words-for}), as the pack compares words. */
    private static volatile List<List<String>> fieldLabels;

    private static boolean holdsFieldLabel(List<String> words) {
        if (words.isEmpty()) return false;
        List<List<String>> labels = fieldLabels;
        if (labels == null) {
            List<List<String>> all = new ArrayList<>();
            for (String key : keys()) {
                if (key.startsWith("kind.") && key.endsWith(".words-for")) all.addAll(load(key));
            }
            fieldLabels = labels = List.copyOf(all);
        }
        return contains(words, labels);
    }

    /** W10 cause 3: a date-of-birth label phrase ({@code kind.DATE_OF_BIRTH.words-for}) anywhere in the words. */
    public static boolean namesBirth(String text) {
        List<List<String>> phrases = birthLabels;
        if (phrases == null) {
            List<List<String>> folded = new ArrayList<>();
            for (List<String> phrase : kindLabels("DATE_OF_BIRTH")) {
                List<String> w = words(String.join(" ", phrase));
                if (!w.isEmpty()) folded.add(w);
            }
            birthLabels = phrases = List.copyOf(folded);
        }
        return contains(words(text), phrases);
    }

    private static volatile List<List<String>> birthLabels;

    /**
     * W10 cause 2: the card-context phrase (as the pack writes it) on the value's lines or within two lines above or below,
     * or null. Only the phrase is returned, never the line: the line may hold other values. (Moved here from the rules
     * reader for ts1w-05, so a proposal reads it the same way.)
     */
    public static String cardWordNear(String text, int start, int end) {
        String[] lines = text.split("\n", -1);
        int first = lineOf(text, start);
        int last = lineOf(text, Math.max(start, end - 1));
        for (int i = Math.max(0, first - 2); i <= Math.min(lines.length - 1, last + 2); i++) {
            java.util.Optional<String> phrase = cardContextPhrase(lines[i]);
            if (phrase.isPresent()) return phrase.get();
        }
        return null;
    }

    private static int lineOf(String text, int offset) {
        int n = 0;
        for (int i = 0; i < Math.min(offset, text.length()); i++) {
            if (text.charAt(i) == '\n') n++;
        }
        return n;
    }

    /** The first card-context phrase the words hold, in order and whole (as the pack compares them), or empty. */
    public static java.util.Optional<String> cardContextPhrase(String text) {
        List<String> w = words(text);
        for (List<String> phrase : CARD_CONTEXT) {
            if (Collections.indexOfSubList(w, phrase) >= 0) return java.util.Optional.of(String.join(" ", phrase));
        }
        return java.util.Optional.empty();
    }

    private static boolean contains(List<String> words, List<List<String>> phrases) {
        for (List<String> phrase : phrases) {
            if (Collections.indexOfSubList(words, phrase) >= 0) return true;
        }
        return false;
    }

    /** True when {@code word} is a card field code that gives a date its role ("4a", "4b"). */
    public static boolean isCardDateRoleCode(String word) {
        List<String> w = words(word);
        return w.size() == 1 && CARD_DATE_ROLE_CODE.stream().anyMatch(p -> p.equals(w));
    }

    /** A word as the pack compares it: lower case, accents dropped, marks around it dropped. */
    static String normal(String word) {
        String n = Normalizer.normalize(word.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.replace('’', '\'').replaceAll("^[^\\p{L}\\p{N}']+|[^\\p{L}\\p{N}']+$", "");
    }

    /** The words of {@code text} as the pack compares them, empty ones (a mark alone) left out. */
    static List<String> words(String text) {
        if (text == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String w : text.trim().split("[\\s/]+")) {
            String n = normal(w);
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    private static final java.util.Set<String> TRAILING_FILLER = java.util.Set.of("no", "nr", "num", "number", "nbr", "n");

    private static boolean endsWithPhrase(List<String> words, List<List<String>> phrases) {
        List<String> w = new ArrayList<>(words);
        while (!w.isEmpty() && TRAILING_FILLER.contains(w.get(w.size() - 1))) {
            if (matchesEnd(w, phrases)) return true;
            w.remove(w.size() - 1);
        }
        return matchesEnd(w, phrases);
    }

    private static boolean matchesEnd(List<String> words, List<List<String>> phrases) {
        for (List<String> phrase : phrases) {
            int from = words.size() - phrase.size();
            if (from >= 0 && words.subList(from, words.size()).equals(phrase)) return true;
        }
        return false;
    }

    /**
     * Task 0317: a list's phrases as written (words split by one space, nothing folded: the label tables compare words
     * their own way), every language's in {@link #LANGUAGES} order, each in its file's order. Empty when no language
     * has the key.
     */
    static List<List<String>> asWritten(String key) {
        return LanguagePacks.builtIn().asWritten(key);
    }

    /** Task 0317: a kind's own label phrases ({@code kind.<KEY>.words-for}), every language's; empty when none. */
    public static List<List<String>> kindLabels(String kindKey) {
        return LanguagePacks.builtIn().kindLabels(kindKey);
    }

    /**
     * Task 0317: a text of the pack (a kind's name or "what it finds", a group's name) in {@code language}, else in
     * English; empty when neither has it. Texts are shown as written.
     */
    public static java.util.Optional<String> text(String key, String language) {
        return LanguagePacks.builtIn().text(key, language);
    }

    /** Task 0317: every key the packs hold (for the check that a kind's labels name a kind of the list). */
    static java.util.Set<String> keys() {
        return LanguagePacks.builtIn().keys();
    }

    static List<List<String>> load(String key) {
        List<List<String>> phrases = new ArrayList<>();
        for (String language : LANGUAGES) {
            String resource = "/detection/labels/" + language + ".properties";
            try (InputStream in = LanguagePack.class.getResourceAsStream(resource)) {
                if (in == null) throw new IllegalStateException("Language pack resource missing: " + resource);
                Properties p = new Properties();
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                String list = p.getProperty(key);
                if (list == null) continue;
                Arrays.stream(list.split("\\|")).map(LanguagePack::words).filter(w -> !w.isEmpty())
                        .forEach(phrases::add);
            } catch (IOException e) {
                throw new UncheckedIOException("Language pack resource unreadable: " + resource, e);
            }
        }
        if (phrases.isEmpty()) throw new IllegalStateException("Language pack list empty: " + key);
        // Longest first, so "date of expiration" is tried before "expiration".
        phrases.sort((a, b) -> b.size() - a.size());
        return List.copyOf(phrases.stream().map(List::copyOf).toList());
    }
}
