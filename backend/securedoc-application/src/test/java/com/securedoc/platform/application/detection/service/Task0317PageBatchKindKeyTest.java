package com.securedoc.platform.application.detection.service;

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

/** Task 0317: a data-only kind's key is kept in a page batch's file, and two kinds of key at one place stay two. */
class Task0317PageBatchKindKeyTest {

    private static PageBatchFindings.Candidate at(int start, int end, String key) {
        return new PageBatchFindings.Candidate(EntityType.CUSTOM, FindingLocation.textOnly(1, start, end), 0.9,
                DetectorSource.of("kinds-list-pattern", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()), null,
                null, key);
    }

    @Test
    void theKindKeyIsWrittenAndReadBack() throws Exception {
        var out = new ByteArrayOutputStream();
        PageBatchFindings.write(new DataOutputStream(out), new PageBatchFindings.Result("stamp", 0,
                List.of(at(0, 5, "MEDICAL_RECORD_NUMBER"), at(10, 15, null)), List.of()));
        var read = PageBatchFindings.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray())));
        assertEquals("MEDICAL_RECORD_NUMBER", read.candidates().get(0).kindKey());
        assertNull(read.candidates().get(1).kindKey());
    }

    @Test
    void differentKeysAtOnePlaceAreNotOneFinding() {
        var a = at(0, 5, "MEDICAL_RECORD_NUMBER");
        assertEquals(false, a.samePlace(at(2, 6, "TEST_CHECKED_REF")));
        assertEquals(true, a.samePlace(at(2, 6, "MEDICAL_RECORD_NUMBER")));
    }
}
