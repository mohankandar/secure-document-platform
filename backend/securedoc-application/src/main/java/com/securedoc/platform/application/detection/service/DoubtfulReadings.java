package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.reading.ReadingEngine;

/**
 * A page the text reader read with a low mean word confidence goes to a person, whole page. Stripes, smudges and faint
 * scans garble the words, so the rules may find nothing on a page that holds a value: their silence there is no proof.
 * A person sees the page instead. It never covers anything. Only pages read by OCR are graded; a text layer is not.
 */
public final class DoubtfulReadings {

    public static final String REASON = "READING_DOUBTFUL";
    public static final String DETECTOR = "reading-doubt-check";

    /**
     * Below this mean word confidence a page read by the reading service is doubtful. A clean scan reads at 0.95 and
     * above; on a striped scan a card number is already read wrong at about 0.85, and nothing is read whole below 0.6.
     */
    static final double DOUBTFUL_BELOW_SERVICE = 0.90;

    /**
     * The same for a page read by the standard reader, which grades on its own scale: a clean made-up page reads at
     * about 0.93. Kept at the service's line until a net for striped pages on this reader stands ({@link InkOverWords}):
     * this reader loses striped words rather than grading them low.
     */
    static final double DOUBTFUL_BELOW_STANDARD = 0.90;

    private static volatile boolean on =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.DOUBTFUL_READING_TO_PERSON_DEFAULT);

    private DoubtfulReadings() {
    }

    /** Whether a page read with doubtful confidence goes to a person. */
    public static boolean on() {
        return on;
    }

    static void on(boolean value) {
        on = value;
    }

    /**
     * The page was read by OCR, some words were read, and their mean confidence is below the line of the reader
     * that read it ({@link #lineFor}). A page
     * with no words read is not a doubtful reading: a blank page passes, and a page OCR could not read at all has its own
     * page check (the vision step's, or {@link InkWithoutWords}).
     */
    static boolean doubtful(PageText page) {
        return page != null && page.source() == ExtractionSource.OCR && !page.text().isBlank()
                && page.sourceConfidence() < lineFor(page.reader());
    }

    /** Each reader's own line: the page is judged by the reader that read it. */
    static double lineFor(ReadingEngine reader) {
        return reader == ReadingEngine.PYTHON ? DOUBTFUL_BELOW_SERVICE : DOUBTFUL_BELOW_STANDARD;
    }
}
