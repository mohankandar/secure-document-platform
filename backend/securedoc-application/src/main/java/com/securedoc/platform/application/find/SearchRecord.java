package com.securedoc.platform.application.find;

import com.securedoc.platform.application.record.RecordJson;

import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What searched a document: the engines (readers, prompts, kinds list, models) and the settings in force (the entity's
 * policy and the install's switches), each a name and a short word. Kept as a record about the work, so it outlives the
 * document's files. Never a value, a file name, a URL, a key or a secret: a name or word that could be one is refused.
 */
public record SearchRecord(SortedMap<String, String> engines, SortedMap<String, String> settings) {

    /** The layout of {@link #enginesJson()} and {@link #settingsJson()}. */
    public static final int FORMAT_VERSION = 1;

    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9._-]{0,63}");
    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9._:+,\\-]{1,200}");

    public SearchRecord {
        engines = checked(engines, "engines");
        settings = checked(settings, "settings");
    }

    public static SearchRecord of(Map<String, String> engines, Map<String, String> settings) {
        return new SearchRecord(new TreeMap<>(Objects.requireNonNull(engines)),
                new TreeMap<>(Objects.requireNonNull(settings)));
    }

    public String enginesJson() {
        return json(engines);
    }

    public String settingsJson() {
        return json(settings);
    }

    private static SortedMap<String, String> checked(SortedMap<String, String> entries, String what) {
        Objects.requireNonNull(entries, what);
        TreeMap<String, String> copy = new TreeMap<>();
        entries.forEach((name, word) -> {
            if (name == null || !NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("A search record's " + what + " name is not a plain name");
            }
            if (word == null || !WORD.matcher(word).matches() || word.contains("//")) {
                throw new IllegalArgumentException("A search record's " + what + " entry '" + name
                        + "' is not a short plain word");
            }
            copy.put(name, word);
        });
        return java.util.Collections.unmodifiableSortedMap(copy);
    }

    private static String json(SortedMap<String, String> entries) {
        RecordJson json = new RecordJson();
        json.open();
        entries.forEach(json::field);
        json.close('}');
        return json.toString();
    }
}
