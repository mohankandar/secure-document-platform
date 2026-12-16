package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A page that carries its own text gives each character two heights: the PDF library's short box, which the rules
 * measure in, and the font's full height. The cover reaches the full height plus a small margin, so no character's top
 * shows above it; a reading without the full height (OCR) is covered as before.
 */
class CoverReachesTheFontsFullHeightTest {

    private static final double MARGIN = FindingLocationMapper.GLYPH_MARGIN_POINTS / 792;

    private static PageText page(TextSpan... spans) {
        return new PageText(1, 612, 792, "123-45-6789", List.of(spans), ExtractionSource.NATIVE_PDF_TEXT, 1.0);
    }

    @Test
    void aCoverReachesTheFontsFullHeightAndDepthWithASmallMargin() {
        TextSpan span = new TextSpan(0, 11, 0.20, 0.500, 0.10, 0.005, 1.0, false, 0.495, 0.508);
        BoundingBox box = FindingLocationMapper.resolveBoundingBox(page(span), 0, 11).orElseThrow();
        assertEquals(0.495 - MARGIN, box.top(), 1e-9);
        assertEquals(0.508 + MARGIN, box.top() + box.height(), 1e-9);
        assertEquals(0.20 - 0.002, box.left(), 1e-9, "across, the pad is as before");
    }

    @Test
    void aReadingWithoutTheFontsHeightIsCoveredAsBefore() {
        TextSpan span = new TextSpan(0, 11, 0.20, 0.500, 0.10, 0.005, 1.0);
        BoundingBox box = FindingLocationMapper.resolveBoundingBox(page(span), 0, 11).orElseThrow();
        assertEquals(0.500 - 0.002, box.top(), 1e-9);
        assertEquals(0.505 + 0.002, box.top() + box.height(), 1e-9);
    }

    @Test
    void aFontHeightInsideTheBoxNeverShrinksTheCover() {
        TextSpan span = new TextSpan(0, 11, 0.20, 0.500, 0.10, 0.005, 1.0, false, 0.501, 0.504);
        BoundingBox box = FindingLocationMapper.resolveBoundingBox(page(span), 0, 11).orElseThrow();
        assertEquals(0.500 - MARGIN, box.top(), 1e-9);
        assertEquals(0.505 + MARGIN, box.top() + box.height(), 1e-9);
    }
}
