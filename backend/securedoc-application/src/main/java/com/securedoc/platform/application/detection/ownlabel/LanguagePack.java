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

    /** The card field codes that give a date its role (4a issue, 4b expiry), only on a card's page. */
    static final List<List<String>> CARD_DATE_ROLE_CODE = load("card-date-role-code");

    private LanguagePack() {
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

    /** True when the words, in order, contain a card title's phrase ("CARTEIRA NACIONAL DE HABILITACAO"). */
    public static boolean namesCard(String text) {
        return contains(words(text), CARD_TITLE);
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
        List<List<String>> phrases = new ArrayList<>();
        for (Properties p : packs()) {
            String list = p.getProperty(key);
            if (list == null) continue;
            for (String phrase : list.split("\\|")) {
                String t = phrase.strip();
                if (t.isEmpty()) continue;
                if (!t.equals(t.toLowerCase(Locale.ROOT)) || t.contains("  ")) {
                    throw new IllegalStateException("Language pack " + key + ": phrase not lower case with single spaces");
                }
                phrases.add(List.of(t.split(" ")));
            }
        }
        return List.copyOf(phrases);
    }

    /** Task 0317: a kind's own label phrases ({@code kind.<KEY>.words-for}), every language's; empty when none. */
    public static List<List<String>> kindLabels(String kindKey) {
        return asWritten("kind." + kindKey + ".words-for");
    }

    /**
     * Task 0317: a text of the pack (a kind's name or "what it finds", a group's name) in {@code language}, else in
     * English; empty when neither has it. Texts are shown as written.
     */
    public static java.util.Optional<String> text(String key, String language) {
        String lang = language == null ? "en" : language.strip().toLowerCase(Locale.ROOT);
        List<Properties> packs = packs();
        int at = LANGUAGES.indexOf(lang);
        if (at >= 0 && packs.get(at).getProperty(key) != null) return java.util.Optional.of(packs.get(at).getProperty(key).strip());
        String en = packs.get(LANGUAGES.indexOf("en")).getProperty(key);
        return en == null ? java.util.Optional.empty() : java.util.Optional.of(en.strip());
    }

    /** Task 0317: every key the packs hold (for the check that a kind's labels name a kind of the list). */
    static java.util.Set<String> keys() {
        java.util.Set<String> keys = new java.util.TreeSet<>();
        packs().forEach(p -> keys.addAll(p.stringPropertyNames()));
        return keys;
    }

    private static List<Properties> packs() {
        List<Properties> packs = new ArrayList<>();
        for (String language : LANGUAGES) {
            String resource = "/detection/labels/" + language + ".properties";
            try (InputStream in = LanguagePack.class.getResourceAsStream(resource)) {
                if (in == null) throw new IllegalStateException("Language pack resource missing: " + resource);
                Properties p = new Properties();
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                packs.add(p);
            } catch (IOException e) {
                throw new UncheckedIOException("Language pack resource unreadable: " + resource, e);
            }
        }
        return packs;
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
