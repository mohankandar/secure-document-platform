package com.securedoc.platform.application.detection.ownlabel;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Task 0317: the language packs as a value: the shipped ones ({@link #builtIn()}, {@link LanguagePack#LANGUAGES}) and,
 * as data only, a further language ({@link #with}): a plug-in's or a test's. A kind's label phrases are every language's;
 * a text is the asked language's, else English's. A missing or unreadable pack, or a phrase not written lower case with
 * single spaces, is refused (fail closed).
 */
public final class LanguagePacks {

    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}");
    private static volatile LanguagePacks builtIn;

    private final List<String> languages;
    private final List<Properties> packs;

    private LanguagePacks(List<String> languages, List<Properties> packs) {
        this.languages = List.copyOf(languages);
        this.packs = List.copyOf(packs);
    }

    /** The packs shipped with this release, read once. */
    public static LanguagePacks builtIn() {
        LanguagePacks p = builtIn;
        if (p == null) {
            synchronized (LanguagePacks.class) {
                p = builtIn;
                if (p == null) {
                    List<Properties> read = new ArrayList<>();
                    for (String language : LanguagePack.LANGUAGES) read.add(load("/detection/labels/" + language + ".properties"));
                    p = new LanguagePacks(LanguagePack.LANGUAGES, read);
                    builtIn = p;
                }
            }
        }
        return p;
    }

    /** These packs and one more language, read from a class-path resource. A language already here is refused. */
    public LanguagePacks with(String language, String resource) {
        if (language == null || !LANGUAGE.matcher(language).matches()) throw new IllegalArgumentException("Not a language code");
        if (languages.contains(language)) throw new IllegalArgumentException("Language " + language + " is already read");
        Properties added = load(resource);
        for (String key : added.stringPropertyNames()) {
            if (key.endsWith(".words-for")) phrases(added.getProperty(key), key);
        }
        List<String> l = new ArrayList<>(languages);
        l.add(language);
        List<Properties> p = new ArrayList<>(packs);
        p.add(added);
        return new LanguagePacks(l, p);
    }

    public List<String> languages() {
        return languages;
    }

    /** A kind's own label phrases ({@code kind.<KEY>.words-for}), every language's in order; empty when none. */
    public List<List<String>> kindLabels(String kindKey) {
        return asWritten("kind." + kindKey + ".words-for");
    }

    /** A list's phrases as written (words split by one space), every language's, each in its file's order. */
    public List<List<String>> list(String key) {
        return asWritten(key);
    }

    List<List<String>> asWritten(String key) {
        List<List<String>> phrases = new ArrayList<>();
        for (Properties p : packs) {
            String list = p.getProperty(key);
            if (list != null) phrases.addAll(phrases(list, key));
        }
        return List.copyOf(phrases);
    }

    /** A text in {@code language}, else in English; empty when neither has it. */
    public Optional<String> text(String key, String language) {
        String lang = language == null ? "en" : language.strip().toLowerCase(Locale.ROOT);
        int at = languages.indexOf(lang);
        if (at >= 0 && packs.get(at).getProperty(key) != null) return Optional.of(packs.get(at).getProperty(key).strip());
        int en = languages.indexOf("en");
        String text = en < 0 ? null : packs.get(en).getProperty(key);
        return text == null ? Optional.empty() : Optional.of(text.strip());
    }

    /** Every key the packs hold. */
    Set<String> keys() {
        Set<String> keys = new TreeSet<>();
        packs.forEach(p -> keys.addAll(p.stringPropertyNames()));
        return keys;
    }

    private static List<List<String>> phrases(String list, String key) {
        List<List<String>> phrases = new ArrayList<>();
        for (String phrase : list.split("\\|")) {
            String t = phrase.strip();
            if (t.isEmpty()) continue;
            if (!t.equals(t.toLowerCase(Locale.ROOT)) || t.contains("  ")) {
                throw new IllegalStateException("Language pack " + key + ": phrase not lower case with single spaces");
            }
            phrases.add(List.of(t.split(" ")));
        }
        return phrases;
    }

    private static Properties load(String resource) {
        String path = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream in = LanguagePacks.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("Language pack resource missing: " + path);
            Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return p;
        } catch (IOException e) {
            throw new UncheckedIOException("Language pack resource unreadable: " + path, e);
        }
    }
}
