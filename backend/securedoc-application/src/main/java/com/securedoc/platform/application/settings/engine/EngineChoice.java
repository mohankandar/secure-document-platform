package com.securedoc.platform.application.settings.engine;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Task 0351 (owner 13 Dec 10:54, design note {@code docs/work/0351-engine-settings-design.md}): the engine's real
 * choices, the parts that can be swapped. They are kept in engine profiles (changelog 126) and shown on Platform
 * Operations' "Engine settings". Never a trial switch, never a safety check (the burn check, the manager's checklist and
 * the ID code-line check are always on and are not here).
 *
 * <p>{@link #key()} is the stable name stored in a profile; it never changes once shipped. A choice with
 * {@link #fixedValues()} takes only those values; the two AI models take a model the AI server offers.
 */
public enum EngineChoice {

    /** The scan text reader. One value today; read-only until a second reader is proven (design note (c)). */
    SCAN_READER("scan-reader", List.of(EngineChoice.DOCTR), EngineChoice.DOCTR, false),
    /** The sideways reader. One value today; read-only (design note (c)). */
    SIDEWAYS_READER("sideways-reader", List.of(EngineChoice.TESSERACT), EngineChoice.TESSERACT, false),
    /** The picture AI model: a model the picture AI server offers (design note (d)). */
    PICTURE_AI_MODEL("picture-ai-model", List.of(), "", true),
    /** The text AI model: a model the text AI server offers (design note (d)). */
    TEXT_AI_MODEL("text-ai-model", List.of(), "", true),
    /** Docling page understanding. */
    DOCLING("docling", List.of(EngineChoice.ON, EngineChoice.OFF), EngineChoice.OFF, true),
    /** The clerk (until proven). */
    CLERK("clerk", List.of(EngineChoice.ON, EngineChoice.OFF), EngineChoice.OFF, true),
    /** The manager's picture re-read. "off" only under a licence for tests (checked where a change is saved). */
    MANAGER_REREAD("manager-reread", List.of(EngineChoice.FULL_READ, EngineChoice.FLAGGED_ITEMS, EngineChoice.OFF),
            EngineChoice.FULL_READ, true);

    public static final String ON = "on";
    public static final String OFF = "off";
    public static final String DOCTR = "doctr";
    public static final String TESSERACT = "tesseract";
    public static final String FULL_READ = "full-read";
    public static final String FLAGGED_ITEMS = "flagged-items";

    private final String key;
    private final List<String> fixedValues;
    private final String defaultValue;
    private final boolean changeable;

    EngineChoice(String key, List<String> fixedValues, String defaultValue, boolean changeable) {
        this.key = key;
        this.fixedValues = fixedValues;
        this.defaultValue = defaultValue;
        this.changeable = changeable;
    }

    /** The stable name stored in a profile. */
    public String key() {
        return key;
    }

    /** The values this choice takes; empty for a model (the AI server's list decides). */
    public List<String> fixedValues() {
        return fixedValues;
    }

    /** The product's default; empty for a model (the install's model is the default). */
    public String defaultValue() {
        return defaultValue;
    }

    /** Whether Platform Operations may change it now (the two readers: not until a second one is proven). */
    public boolean changeable() {
        return changeable;
    }

    /** Whether the value is a model name (checked against the AI server's list, not a fixed list). */
    public boolean isModel() {
        return this == PICTURE_AI_MODEL || this == TEXT_AI_MODEL;
    }

    /** The choice stored under {@code key}; empty for a name this release does not know. */
    public static Optional<EngineChoice> ofKey(String key) {
        if (key == null) return Optional.empty();
        String k = key.strip().toLowerCase(Locale.ROOT);
        for (EngineChoice c : values()) if (c.key.equals(k)) return Optional.of(c);
        return Optional.empty();
    }
}
