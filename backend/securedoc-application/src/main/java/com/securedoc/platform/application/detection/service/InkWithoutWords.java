package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;

/**
 * A scanned page with ink on it where the text reader read no words goes to a person, whole page. Nothing on it was
 * searched, so no rule's silence there is proof. A scan judged blank by its share of dark pixels can still hold a short
 * handwritten number or a faint stamp; the reader's ink check (form lines and table rules apart) tells it from a truly
 * blank page, which passes. A page whose ink was never checked is held (fail closed). It never covers anything.
 */
public final class InkWithoutWords {

    /** The page check's cause: the text on the page could not be read. */
    public static final String REASON = "TEXT_NOT_READABLE";
    public static final String DETECTOR = "ink-without-words-check";

    private static volatile boolean on =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.INK_WITHOUT_WORDS_TO_PERSON_DEFAULT);

    private InkWithoutWords() {
    }

    /** Whether a scanned page with ink and no words read goes to a person. */
    public static boolean on() {
        return on;
    }

    static void on(boolean value) {
        on = value;
    }

    /** The page was read by OCR, no words were read, and it has ink that no word explains, or its ink is unknown. */
    static boolean held(PageText page) {
        if (page == null || page.source() != ExtractionSource.OCR || !page.text().isBlank()) return false;
        boolean checked = page.visualRegions().stream().anyMatch(r -> r.type() == VisualRegionType.INK_CHECKED);
        boolean ink = page.visualRegions().stream().anyMatch(r -> r.type() == VisualRegionType.UNEXPLAINED_INK);
        return ink || !checked;
    }
}
