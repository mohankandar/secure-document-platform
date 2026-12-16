package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Two batches find one value at one place: the merged item takes the stricter outcome, never the higher score. */
class PageBatchUnionTest {

    private static final BoundingBox BOX = BoundingBox.of(0.10, 0.10, 0.20, 0.02);
    private static final FindingPlacement COVER = FindingPlacement.automatic(FindingPlacement.Reader.PDF_TEXT,
            FindingPlacement.Method.PATTERN, FindingPlacement.How.READER_WORDS);
    private static final FindingPlacement PERSON = FindingPlacement.forPerson(FindingPlacement.Reader.PDF_TEXT,
            FindingPlacement.Method.PATTERN, FindingPlacement.How.READER_WORDS, "OTHER_LABEL_CLAIMS");

    @Test
    void aReasonForAPersonWinsOverAHigherScoredCover() {
        PageBatchFindings.Candidate merged = merged(candidate(0.95, BOX, COVER), candidate(0.70, BOX, PERSON));
        assertEquals("OTHER_LABEL_CLAIMS", merged.placement().reason());
        assertEquals(0.95, merged.confidence(), "the higher number stays, for the log only");
        merged = merged(candidate(0.70, BOX, PERSON), candidate(0.95, BOX, COVER));
        assertEquals("OTHER_LABEL_CLAIMS", merged.placement().reason(), "in either order");
    }

    @Test
    void aMergedItemForAPersonKeepsTheBoxEitherHas() {
        PageBatchFindings.Candidate merged = merged(candidate(0.95, null, COVER), candidate(0.70, BOX, PERSON));
        assertNotNull(merged.location().boundingBox(), "the cover after review needs its place");
    }

    @Test
    void aMergedCoverNeedsBothBoxes() {
        PageBatchFindings.Candidate merged = merged(candidate(0.95, null, COVER), candidate(0.90, BOX, COVER));
        assertNull(merged.location().boundingBox(), "never a cover of only part of the value: a person looks");
    }

    private static PageBatchFindings.Candidate merged(PageBatchFindings.Candidate first,
                                                      PageBatchFindings.Candidate second) {
        UUID job = UUID.randomUUID();
        List<PageBatchFindings.Candidate> out = PageBatchFindings.merge(
                List.of(new PageBatch(job, 1, 1), new PageBatch(job, 1, 1)),
                List.of(new PageBatchFindings.Result("stamp", 0, List.of(first), List.of()),
                        new PageBatchFindings.Result("stamp", 0, List.of(second), List.of())));
        assertEquals(1, out.size());
        return out.get(0);
    }

    private static PageBatchFindings.Candidate candidate(double score, BoundingBox box, FindingPlacement placement) {
        FindingLocation place = box == null ? FindingLocation.textOnly(1, 10, 21) : FindingLocation.withBounds(1, 10, 21, box);
        return new PageBatchFindings.Candidate(EntityType.SSN, place, score, DetectorSource.of("reader", "1"),
                FindingOrigin.of(DetectionPath.TEXT, List.of()), placement);
    }
}
