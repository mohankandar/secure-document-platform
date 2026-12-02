package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingPlacement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Task 0168 part 3 (owner 2 Dec 07:51-08:10): the AI and vision proposals whose label the rules do not know
 * ({@link FindingPlacement#LABEL_NOT_RECOGNISED}).
 * <ul>
 *   <li>3.2: when one page has {@link #PAGE_ITEM} or more, they become one page item: each keeps its box and carries
 *   {@link FindingPlacement#LABELS_NOT_RECOGNISED_ON_PAGE}, so a person decides the page once.</li>
 *   <li>3.3: one log line per entity, kind and label spelling: {@code LABEL_NOT_RECOGNISED tenant= kind= words= count=}.
 *   Label words only, never a value ({@code words=none} when no label was read).</li>
 * </ul>
 */
final class LabelsNotRecognised {

    /** This many or more on one page are one page item (owner, 3.2). */
    static final int PAGE_ITEM = 3;

    private static final Logger log = LoggerFactory.getLogger(LabelsNotRecognised.class);

    private LabelsNotRecognised() {
    }

    static boolean isOne(Finding finding) {
        FindingPlacement p = finding.placement();
        return p != null && (FindingPlacement.LABEL_NOT_RECOGNISED.equals(p.reason())
                || FindingPlacement.LABELS_NOT_RECOGNISED_ON_PAGE.equals(p.reason()));
    }

    /** Groups each page's proposals (3.2) and logs the label spellings (3.3). Returns how many pages became one item. */
    static int markAndLog(List<Finding> findings, String tenant) {
        Map<Integer, List<Finding>> byPage = new TreeMap<>();
        for (Finding f : findings) {
            if (f.placement() != null && FindingPlacement.LABEL_NOT_RECOGNISED.equals(f.placement().reason())) {
                byPage.computeIfAbsent(f.location().pageNumber(), n -> new ArrayList<>()).add(f);
            }
        }
        int pages = 0;
        for (List<Finding> page : byPage.values()) {
            if (page.size() < PAGE_ITEM) continue;
            pages++;
            for (Finding f : page) {
                FindingPlacement p = f.placement();
                f.applyPlacement(new FindingPlacement(p.reader(), p.method(), p.how(),
                        FindingPlacement.LABELS_NOT_RECOGNISED_ON_PAGE, p.placedBy(), p.placedAt(), p.labelWords()));
            }
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Finding f : findings) {
            if (!isOne(f)) continue;
            String words = spelling(f.placement().labelWords());
            counts.merge(f.entityType() + "\u0000" + (words == null ? "none" : words), 1, Integer::sum);
        }
        counts.forEach((key, count) -> {
            String[] kw = key.split("\u0000", 2);
            log.info("LABEL_NOT_RECOGNISED tenant={} kind={} words=\"{}\" count={}", tenant, kw[0], kw[1], count);
        });
        return pages;
    }

    /** {@link LabelSpelling#normalise}. */
    static String spelling(String labelWords) {
        return LabelSpelling.normalise(labelWords);
    }
}
