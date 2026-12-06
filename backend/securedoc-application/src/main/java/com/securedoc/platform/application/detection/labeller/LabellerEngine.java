package com.securedoc.platform.application.detection.labeller;

import java.util.Locale;

/**
 * Task 0259: the internal switch {@code securedoc.labeller.engine}. OFF (the default): the labeller is not asked.
 * SHADOW: it labels each page beside the rules and only counts are logged; no finding changes. Any other value refuses
 * to start (fail closed).
 */
public enum LabellerEngine {
    OFF,
    SHADOW;

    public static LabellerEngine parse(String value) {
        if (value == null || value.isBlank()) return OFF;
        try {
            return valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("securedoc.labeller.engine must be OFF or SHADOW");
        }
    }
}
