package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0327b: the machine-readable zone check's two settings and their one default, read by detection
 * ({@code LocalRuleBasedDetectionAdapter}), by the redaction service's final check (the redaction bean) and by
 * STARTUP_SETTINGS. Before this each had its own copy of the default, and the redaction bean's said off while
 * detection's said on (round 14's known gap). On by default since task 0327 (the owner's word, 10 Dec).
 */
public final class MrzCheckSetting {

    /** Task 0291: the zone check ({@code securedoc.detection.mrz-check.enabled}). */
    public static final String KEY = "securedoc.detection.mrz-check.enabled";
    /** Task 0302: its OCR-tolerant reading ({@code securedoc.detection.mrz-check.ocr-tolerant.enabled}). */
    public static final String OCR_TOLERANT_KEY = "securedoc.detection.mrz-check.ocr-tolerant.enabled";
    /** The one default of both. */
    public static final String DEFAULT = "true";

    /** For {@code @Value}: the zone check, with the default. */
    public static final String VALUE = "${" + KEY + ":" + DEFAULT + "}";
    /** For {@code @Value}: its OCR-tolerant reading, with the default. */
    public static final String OCR_TOLERANT_VALUE = "${" + OCR_TOLERANT_KEY + ":" + DEFAULT + "}";

    private MrzCheckSetting() {
    }
}
