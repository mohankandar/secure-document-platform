package com.securedoc.platform.api.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PageReplayListTest {

    @TempDir
    Path dir;

    private List<PageReplayTool.Entry> read(String text) throws Exception {
        Path list = dir.resolve("list.tsv");
        Files.writeString(list, text);
        return PageReplayTool.entries(list);
    }

    @Test
    void eachLineNamesAFileItsPagesAndItsRecordedAnswers() throws Exception {
        List<PageReplayTool.Entry> entries = read("# made-up\n\na.pdf\t1,3\tbundle/a.pdf\nb.pdf\t-\t-\n");
        assertEquals(2, entries.size());
        assertEquals(Path.of("a.pdf").toAbsolutePath(), entries.get(0).pdf());
        assertEquals("1,3", entries.get(0).pages());
        assertEquals(Path.of("bundle/a.pdf").toAbsolutePath(), entries.get(0).answers());
        assertEquals("", entries.get(1).pages(), "a dash is every page");
        assertNull(entries.get(1).answers(), "a dash is no recorded answers");
    }

    @Test
    void aLineWithoutItsThreePartsStopsTheRun() {
        assertThrows(IllegalArgumentException.class, () -> read("a.pdf\t1\n"));
    }

    @Test
    void aListNamingNoFileStopsTheRun() {
        assertThrows(IllegalArgumentException.class, () -> read("# nothing\n"));
    }

    @Test
    void theRedactedCopysSafetyStopIsAResultNotAFailedReplay() {
        assertTrue(PageReplayTool.stoppedByVerification(new TechnicalDependencyException(TechnicalDependency.REDACTION,
                TechnicalFailureCode.REDACTION_REGION_NOT_COVERED, false, "Redacted output failed security verification")));
        assertTrue(PageReplayTool.stoppedByVerification(new TechnicalDependencyException(TechnicalDependency.REDACTION,
                TechnicalFailureCode.REDACTION_VALUE_IN_OUTPUT_TEXT, false,
                "Redacted output failed security verification: NATIONAL_ID INSIDE_WORD page 1")));
        assertTrue(PageReplayTool.stoppedByVerification(new TechnicalDependencyException(TechnicalDependency.REDACTION,
                TechnicalFailureCode.REDACTION_TARGETS_NOT_APPLIED, false, "Redaction engine did not apply every expected target")));
        assertFalse(PageReplayTool.stoppedByVerification(new TechnicalDependencyException(TechnicalDependency.REDACTION,
                TechnicalFailureCode.REDACTION_LOCATION_MISSING, false, "Redaction location could not be determined")));
        assertFalse(PageReplayTool.stoppedByVerification(new TechnicalDependencyException(TechnicalDependency.OCR,
                TechnicalFailureCode.REDACTION_REGION_NOT_COVERED, false, "Redacted output failed security verification")));
    }
}
