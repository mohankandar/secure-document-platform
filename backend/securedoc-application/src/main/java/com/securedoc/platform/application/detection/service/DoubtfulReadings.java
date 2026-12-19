package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.finding.EntityType;

import java.util.List;

/**
 * A page the text reader read with a low mean word confidence goes to a person, whole page. Stripes, smudges and faint
 * scans garble the words, so the rules may find nothing on a page that holds a value: their silence there is no proof.
 * A person sees the page instead. It never covers anything. Only pages read by OCR are graded; a text layer is not.
 */
public final class DoubtfulReadings {

    public static final String REASON = "READING_DOUBTFUL";
    public static final String DETECTOR = "reading-doubt-check";

    /**
     * Below this mean word confidence a page's reading is doubtful. A clean scan reads at 0.95 and above; on a striped
     * scan a card number is already read wrong at about 0.85, and nothing is read whole below 0.6.
     */
    static final double DOUBTFUL_BELOW = 0.90;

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
     * The page was read by OCR, some words were read, and their mean confidence is below {@link #DOUBTFUL_BELOW}. A page
     * with no words read is not a doubtful reading: a blank page passes, and a page OCR could not read at all has its own
     * page check on the vision path.
     */
    static boolean doubtful(PageText page) {
        return page != null && page.source() == ExtractionSource.OCR && !page.text().isBlank()
                && page.sourceConfidence() < DOUBTFUL_BELOW;
    }

    /**
     * One page check per page: a doubtful reading's gives way to any other page check on the same page (the vision
     * step's, added after this step ran), which names the more particular cause. Other findings are kept as they are.
     */
    static List<PageBatchFindings.Candidate> oneCheckPerPage(List<PageBatchFindings.Candidate> found) {
        java.util.Set<Integer> otherChecks = new java.util.HashSet<>();
        for (PageBatchFindings.Candidate c : found) {
            if (c.type() == EntityType.UNREAD_PAGE && !isDoubtful(c)) otherChecks.add(c.location().pageNumber());
        }
        List<PageBatchFindings.Candidate> out = new java.util.ArrayList<>(found.size());
        for (PageBatchFindings.Candidate c : found) {
            if (c.type() == EntityType.UNREAD_PAGE && isDoubtful(c) && otherChecks.contains(c.location().pageNumber())) {
                continue;
            }
            out.add(c);
        }
        return out;
    }

    private static boolean isDoubtful(PageBatchFindings.Candidate c) {
        return (c.placement() != null && REASON.equals(c.placement().reason()))
                || (c.source() != null && DETECTOR.equals(c.source().detectorName()));
    }
}
