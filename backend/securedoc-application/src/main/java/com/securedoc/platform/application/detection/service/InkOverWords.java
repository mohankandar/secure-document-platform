package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.application.reading.ReadingEngine;

/**
 * On a striped scan the standard reader loses words rather than grading them low: the words it keeps read confidently,
 * so the page's mean confidence stays high while values are lost. What is left is ink that no word explains (the
 * reader's ink check, form lines and table rules apart). When that ink is at least half of the ink and the words read,
 * the page goes to a person whole: its reading cannot be trusted. A signature beside a fully read form stays far
 * below. A page whose ink was never checked is held when its words read with less than {@link #UNCHECKED_HELD_BELOW}
 * mean confidence (fail closed), so a clean page whose ink check failed is not held for nothing. It never covers anything.
 */
public final class InkOverWords {

    /** The page check's cause: a poor reading, to check by hand. */
    public static final String REASON = DoubtfulReadings.REASON;
    public static final String DETECTOR = "ink-over-words-check";

    /**
     * The share of unread ink from which the reading is not trusted. Made-up striped pages that lost their values sit at
     * 0.67 and 0.98; a made-up form with a signature, whose values all read, at 0.32.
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
     * Read by the standard reader, some words read, and their unread ink is at least half; or the ink was never checked
     * and the words read poorly.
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

    /** Unread ink as a share of that ink and the read words' boxes; NaN when the ink was never checked. */
    static double share(PageText page) {
        boolean checked = false;
        double unread = 0;
        for (VisualRegion r : page.visualRegions()) {
            if (r.type() == VisualRegionType.INK_CHECKED) checked = true;
            if (r.type() == VisualRegionType.UNEXPLAINED_INK) unread += r.width() * r.height();
        }
        if (!checked) return Double.NaN;
        double read = 0;
        for (TextSpan s : page.spans()) {
            if (page.text().substring(s.startOffset(), s.endOffset()).chars().anyMatch(Character::isLetterOrDigit)) {
                read += s.width() * s.height();
            }
        }
        return unread + read == 0 ? 0 : unread / (unread + read);
    }
}
