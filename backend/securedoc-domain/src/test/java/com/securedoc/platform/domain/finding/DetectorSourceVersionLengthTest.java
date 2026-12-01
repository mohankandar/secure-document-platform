package com.securedoc.platform.domain.finding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0150 (D21): a version longer than findings.detector_version is refused here, not by the database. */
class DetectorSourceVersionLengthTest {

    @Test
    void aVersionOfExactlyTheColumnWidthIsKept() {
        String version = "v".repeat(DetectorSource.MAX_VERSION_LENGTH);
        assertEquals(version, new DetectorSource("ai", version).version());
    }

    @Test
    void aLongerVersionIsRefused() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> new DetectorSource("ai", "v".repeat(DetectorSource.MAX_VERSION_LENGTH + 1)));
        assertTrue(refused.getMessage().contains("120"));
    }

    @Test
    void noVersionIsAllowed() {
        assertNull(DetectorSource.of("rules").version());
    }

    @Test
    void fittedLeavesAShortVersionAsItIs() {
        assertEquals("1.5.0", DetectorSource.fitted("1.5.0"));
        assertNull(DetectorSource.fitted(null));
    }

    @Test
    void fittedCutsALongVersionToTheWidthWithAMark() {
        String fitted = DetectorSource.fitted("x".repeat(500));
        assertEquals(DetectorSource.MAX_VERSION_LENGTH, fitted.length());
        assertTrue(fitted.endsWith(DetectorSource.CUT_MARK));
        assertEquals(fitted, new DetectorSource("final-check", fitted).version());
        assertEquals("abc~", DetectorSource.fitted("abcdef", 4));
    }
}
