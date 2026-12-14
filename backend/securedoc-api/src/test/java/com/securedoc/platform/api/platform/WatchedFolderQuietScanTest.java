package com.securedoc.platform.api.platform;

import com.securedoc.platform.api.dto.WatchedFolderScanResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0152: a scheduled scan writes WATCHED_FOLDER_SCAN_COMPLETED at INFO only when it did something or saw something
 * new. The same file waiting for its trigger scan after scan is DEBUG (it filled the console 199 times).
 */
class WatchedFolderQuietScanTest {

    private static WatchedFolderScanResponse scan(int discovered, int waiting, int accepted, int rejected, int duplicates) {
        return new WatchedFolderScanResponse(discovered, waiting, accepted, rejected, duplicates, WatchedFolderScanResponse.SCANNED);
    }

    @Test
    void anEmptyScheduledScanIsQuiet() {
        assertFalse(WatchedFolderScheduler.worthAnInfoLine("SCHEDULED", scan(0, 0, 0, 0, 0), null));
    }

    @Test
    void theSameFileWaitingForItsTriggerIsSaidOnceNotOnEveryScan() {
        WatchedFolderScanResponse waiting = scan(1, 1, 0, 0, 0);
        assertTrue(WatchedFolderScheduler.worthAnInfoLine("SCHEDULED", waiting, scan(0, 0, 0, 0, 0)), "new: said once");
        assertFalse(WatchedFolderScheduler.worthAnInfoLine("SCHEDULED", waiting, waiting), "unchanged: quiet");
        assertTrue(WatchedFolderScheduler.worthAnInfoLine("SCHEDULED", scan(2, 2, 0, 0, 0), waiting), "another file: said");
    }

    @Test
    void acceptedRejectedOrSkippedFilesAreAlwaysSaid() {
        WatchedFolderScanResponse before = scan(1, 0, 1, 0, 0);
        assertTrue(WatchedFolderScheduler.worthAnInfoLine("SCHEDULED", scan(1, 0, 1, 0, 0), before));
        assertTrue(WatchedFolderScheduler.worthAnInfoLine("SCHEDULED", scan(1, 0, 0, 1, 0), before));
        assertTrue(WatchedFolderScheduler.worthAnInfoLine("SCHEDULED", scan(1, 0, 0, 0, 1), before));
    }

    @Test
    void aScanAPersonAskedForIsAlwaysSaid() {
        assertTrue(WatchedFolderScheduler.worthAnInfoLine("MANUAL", scan(0, 0, 0, 0, 0), scan(0, 0, 0, 0, 0)));
    }
}
