package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.EntityType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The page checks the nets add on their own (a doubtful reading, ink with no words read, unread ink over words) run before the vision step adds
 * its checks. One page check per page: a net's check gives way to any other page check on the same page, which names
 * the more particular cause. Other findings are kept as they are.
 */
final class PageCheckNets {

    private PageCheckNets() {
    }

    static List<PageBatchFindings.Candidate> oneCheckPerPage(List<PageBatchFindings.Candidate> found) {
        Set<Integer> otherChecks = new HashSet<>();
        for (PageBatchFindings.Candidate c : found) {
            if (c.type() == EntityType.UNREAD_PAGE && !isNet(c)) otherChecks.add(c.location().pageNumber());
        }
        List<PageBatchFindings.Candidate> out = new ArrayList<>(found.size());
        for (PageBatchFindings.Candidate c : found) {
            if (c.type() == EntityType.UNREAD_PAGE && isNet(c) && otherChecks.contains(c.location().pageNumber())) {
                continue;
            }
            out.add(c);
        }
        return out;
    }

    /** By its detector: the ink net's cause is the vision step's own "text not readable". */
    private static boolean isNet(PageBatchFindings.Candidate c) {
        String detector = c.source() == null ? null : c.source().detectorName();
        return DoubtfulReadings.DETECTOR.equals(detector) || InkWithoutWords.DETECTOR.equals(detector)
                || InkOverWords.DETECTOR.equals(detector)
                || (c.placement() != null && DoubtfulReadings.REASON.equals(c.placement().reason()));
    }
}
