package com.securedoc.platform.domain.document;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileSizeLimitTest {

    private static final long MB = 1024L * 1024L;

    @Test
    void theDefaultIs250MbAndTheMostAnInstallationMayAllowIs2Gb() {
        assertEquals(250 * MB, FileSizeLimit.DEFAULT.bytes());
        assertEquals("250 MB", FileSizeLimit.DEFAULT.shown());
        assertEquals("2 GB", new FileSizeLimit(CaseLimits.MAX_BYTES_PER_FILE).shown());
        assertThrows(IllegalArgumentException.class, () -> new FileSizeLimit(CaseLimits.MAX_BYTES_PER_FILE + 1));
        assertThrows(IllegalArgumentException.class, () -> new FileSizeLimit(0));
    }

    @Test
    void aFileAtTheLimitIsTakenAndOneByteMoreIsRefused() {
        assertFalse(FileSizeLimit.DEFAULT.refuses(250 * MB));
        assertTrue(FileSizeLimit.DEFAULT.refuses(250 * MB + 1));
    }

    @Test
    void aSourceKeepsItsOwnLowerLimitAndNeverGoesAboveTheInstallations() {
        assertEquals(50 * MB, FileSizeLimit.DEFAULT.forSource(50 * MB));
        assertEquals(250 * MB, FileSizeLimit.DEFAULT.forSource(CaseLimits.MAX_BYTES_PER_FILE), "a scanner's 2 GB reads as 250 MB");
        assertEquals(CaseLimits.MAX_BYTES_PER_FILE,
                new FileSizeLimit(CaseLimits.MAX_BYTES_PER_FILE).forSource(CaseLimits.MAX_BYTES_PER_FILE),
                "with the cap raised, a scanner's 2 GB holds again");
    }
}
