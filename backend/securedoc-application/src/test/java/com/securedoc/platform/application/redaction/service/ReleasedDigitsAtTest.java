package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W10 (design chat 16:41): the final check takes a release's digits from the original's page at its box, never from the
 * file. Only the characters lying at least half inside the box count. Made-up values.
 */
class ReleasedDigitsAtTest {
    // Made up for these tests (an ascending-digit pattern, not a real number).
    private static final String MADE_UP_SSN = "234-56-7891";


    private static final String TEXT = "Service Reference: 412-55-7310 SSN: " + MADE_UP_SSN;
    private static final PageText PAGE = new PageText(1, 612, 792, TEXT, List.of(
            new TextSpan(0, 7, 0.05, 0.10, 0.07, 0.02, 1.0),
            new TextSpan(8, 18, 0.13, 0.10, 0.10, 0.02, 1.0),
            new TextSpan(19, 30, 0.24, 0.10, 0.11, 0.02, 1.0),
            new TextSpan(31, 35, 0.36, 0.10, 0.04, 0.02, 1.0),
            new TextSpan(36, 47, 0.41, 0.10, 0.11, 0.02, 1.0)), TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0);

    @Test
    void theDigitsAtTheBoxOnly() {
        assertEquals("412557310", DocumentRedactionService.digitsAt(PAGE, BoundingBox.of(0.24, 0.10, 0.11, 0.02)));
        // A box reaching only a sliver of the next word does not take its digits.
        assertEquals("412557310", DocumentRedactionService.digitsAt(PAGE, BoundingBox.of(0.235, 0.095, 0.13, 0.03)));
        assertEquals("", DocumentRedactionService.digitsAt(PAGE, BoundingBox.of(0.24, 0.50, 0.11, 0.02)));
    }
}
