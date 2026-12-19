package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.reading.ReadingEngine;

/**
 * On a striped scan the standard reader loses words rather than grading them low: the words it keeps read confidently,
 * so the page's mean confidence stays high while values are lost. What is left is letter ink that no word explains
 * (the page's unread letter share: letter-shaped ink only, so slanted rules, scan edges and shading on a skewed scan
 * do not count). When that ink is at least half of the page's letter ink, the page goes to a person whole: its reading
 * cannot be trusted. A page whose ink was never checked is held when its words read with less than
 * {@link #UNCHECKED_HELD_BELOW} mean confidence (fail closed), so a clean page whose ink check failed is not held for
 * nothing. It never covers anything.
 */
public final class InkOverWords {

    /** The page check's cause: a poor reading, to check by hand. */
    public static final String REASON = DoubtfulReadings.REASON;
    public static final String DETECTOR = "ink-over-words-check";

    /**
     * The unread letter share from which the reading is not trusted. Made-up striped pages that lost their values sit at
     * 0.74 to 1.00; made-up forms whose words all read, straight or skewed, with rules or a signature, at 0.
     */
    static final double UNREAD_SHARE_FROM = 0.5;

    /** A page whose ink was never checked is held when its mean word confidence is below this. */
    static final double UNCHECKED_HELD_BELOW = 0.90;

    private static volatile boolean on =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.INK_OVER_WORDS_TO_PERSON_DEFAULT);

    private InkOverWords() {
    }

    /** Whether a page whose unread ink outweighs its words goes to a person. */
    public static boolean on() {
        return on;
    }

    static void on(boolean value) {
        on = value;
    }

    /**
     * Read by the standard reader, some words read, and the unread letter ink is at least half; or the ink was never
     * checked and the words read poorly.
     */
    static boolean held(PageText page) {
        if (!weighed(page)) return false;
        double share = share(page);
        return Double.isNaN(share) ? page.sourceConfidence() < UNCHECKED_HELD_BELOW : share >= UNREAD_SHARE_FROM;
    }

    /** The page is this net's to weigh: read by the standard reader, with some words read. */
    static boolean weighed(PageText page) {
        return page != null && page.source() == ExtractionSource.OCR && page.reader() == ReadingEngine.STANDARD
                && !page.text().isBlank();
    }

    /** The page's unread letter share; NaN when the ink was never checked. */
    static double share(PageText page) {
        Double share = page.unreadLetterShare();
        return share == null ? Double.NaN : share;
    }
}
