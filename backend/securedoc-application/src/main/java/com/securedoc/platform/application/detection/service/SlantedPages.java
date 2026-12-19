package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;

/**
 * A page with text set at a slant (a stamp, a value written or printed across the page at an angle) goes to a person.
 * The reading splits such text into rows or fragments, so no rule can find a value in it; a person sees the page
 * instead. It never covers anything. The sign is the reading's {@link VisualRegionType#SLANTED_TEXT} regions, made
 * only while this is on.
 */
public final class SlantedPages {

    public static final String REASON = "SLANTED_TEXT_TO_PERSON";
    public static final String DETECTOR = "slanted-text-check";

    private static volatile boolean on =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SLANTED_TEXT_TO_PERSON_DEFAULT);

    private SlantedPages() {
    }

    /** Whether slanted text is looked for, and its page sent to a person (default on). */
    public static boolean on() {
        return on;
    }

    static void on(boolean value) {
        on = value;
    }

    /** The page holds text at a slant. */
    static boolean slanted(PageText page) {
        return page != null && page.visualRegions().stream().anyMatch(r -> r.type() == VisualRegionType.SLANTED_TEXT);
    }
}
