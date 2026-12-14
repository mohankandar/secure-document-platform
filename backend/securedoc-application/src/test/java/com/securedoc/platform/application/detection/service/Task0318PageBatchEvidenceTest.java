package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.CandidateEvidence;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Task 0318: a candidate's evidence record is kept in a page batch's file; two batches' union keeps one. */
class Task0318PageBatchEvidenceTest {

    private static final CandidateEvidence E = CandidateEvidence.UNKNOWN.withShape(CandidateEvidence.Shape.MATCHED)
            .withProof(CandidateEvidence.Proof.PASSED, "ssn-rules");

    private static PageBatchFindings.Candidate at(int start, int end, CandidateEvidence e, double confidence) {
        return new PageBatchFindings.Candidate(EntityType.SSN, FindingLocation.textOnly(1, start, end), confidence,
                DetectorSource.of("rules", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()), null, null, null, e);
    }

    @Test
    void theEvidenceIsWrittenAndReadBack() throws Exception {
        var out = new ByteArrayOutputStream();
        PageBatchFindings.write(new DataOutputStream(out), new PageBatchFindings.Result("stamp", 0,
                List.of(at(0, 11, E, 0.9), at(20, 31, null, 0.9)), List.of()));
        var read = PageBatchFindings.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray())));
        assertEquals(E, read.candidates().get(0).evidence());
        assertNull(read.candidates().get(1).evidence());
    }

    @Test
    void theSurerOfTwoOverlappingCandidatesKeepsItsEvidence() {
        var merged = PageBatchFindings.merge(List.of(new com.securedoc.platform.application.pipeline.PageBatch(java.util.UUID.randomUUID(), 1, 1),
                new com.securedoc.platform.application.pipeline.PageBatch(java.util.UUID.randomUUID(), 1, 1)), List.of(
                new PageBatchFindings.Result("s", 0, List.of(at(0, 11, null, 0.7)), List.of()),
                new PageBatchFindings.Result("s", 0, List.of(at(0, 11, E, 0.9)), List.of())));
        assertEquals(1, merged.size());
        assertEquals(E, merged.get(0).evidence());
    }
}
