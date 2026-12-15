package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0394 (pkg/DOB-1; ts1w-39's Oregon licence, b1 rounds 212813 to 000103): the date of birth's cover (its OCR word
 * box plus the glyph margin) lay over 14 % of the document discriminator's box on the next row, over the scorer's
 * tenth (owner-run COVER_SHARE): a wrong cover. With the switch on, the margin stops at the next row's word; the date of
 * birth's own word box stays covered whole. The words and boxes as OCR read that page; the key's box for the DD value.
 */
class Task0394CoverMarginTrimTest {

    /** The key's box of the document discriminator (the generator's). */
    private static final BoundingBox DD_KEY = BoundingBox.of(0.1949, 0.2110, 0.1102, 0.0237);
    private static final double[] DOB_WORD = {0.2085, 0.1892, 0.0989, 0.0235};

    @AfterEach
    void off() {
        FindingLocationMapper.coverMarginTrim(false);
    }

    private static final StringBuilder TEXT = new StringBuilder();
    private static final List<TextSpan> SPANS = new ArrayList<>();
    private static int dobStart;
    private static int dobEnd;

    static {
        word("DLI", 0.1395, 0.1680, 0.0300, 0.0200, null);
        word("NO", 0.1735, 0.1680, 0.0250, 0.0200, " ");
        word("6942292", 0.2215, 0.1670, 0.0798, 0.0218, " ");
        word("DOB", 0.1420, 0.1900, 0.0420, 0.0220, "\n");
        dobStart = TEXT.length() + 1;
        word("04/05/1951", DOB_WORD[0], DOB_WORD[1], DOB_WORD[2], DOB_WORD[3], " ");
        dobEnd = TEXT.length();
        word("DD", 0.1420, 0.2125, 0.0300, 0.0230, "\n");
        word("9522894132", 0.1970, 0.2118, 0.1095, 0.0245, " ");
    }

    private static void word(String w, double l, double t, double width, double h, String before) {
        if (before != null) TEXT.append(before);
        int s = TEXT.length();
        TEXT.append(w);
        SPANS.add(new TextSpan(s, TEXT.length(), l, t, width, h, 0.99));
    }

    private static PageText page() {
        return new PageText(1, 612, 792, TEXT.toString(), SPANS, ExtractionSource.OCR, 0.9);
    }

    private static double share(BoundingBox cover, BoundingBox value) {
        double w = Math.max(0, Math.min(cover.left() + cover.width(), value.left() + value.width())
                - Math.max(cover.left(), value.left()));
        double h = Math.max(0, Math.min(cover.top() + cover.height(), value.top() + value.height())
                - Math.max(cover.top(), value.top()));
        return w * h / (value.width() * value.height());
    }

    @Test
    void ts1w39TheDateOfBirthsCoverNoLongerReachesTheDiscriminator() {
        BoundingBox off = FindingLocationMapper.resolveBoundingBox(page(), dobStart, dobEnd).orElseThrow();
        assertTrue(share(off, DD_KEY) >= 0.1, "off: over a tenth of the DD, as in the rounds: " + share(off, DD_KEY));
        FindingLocationMapper.coverMarginTrim(true);
        BoundingBox on = FindingLocationMapper.resolveBoundingBox(page(), dobStart, dobEnd).orElseThrow();
        assertTrue(share(on, DD_KEY) < 0.1, "on: under a tenth: " + share(on, DD_KEY));
        assertTrue(on.top() <= DOB_WORD[1] && on.top() + on.height() >= DOB_WORD[1] + DOB_WORD[3] - 1e-9,
                "the date of birth's own word box stays covered whole");
        assertEquals(off.left(), on.left(), 1e-12, "left and right keep their margin");
        assertEquals(off.width(), on.width(), 1e-12);
    }

    @Test
    void aValueWithNoWordAboveOrBelowKeepsItsMargin() {
        PageText alone = new PageText(1, 612, 792, "DOB 04/05/1951", List.of(
                new TextSpan(0, 3, 0.1420, 0.1900, 0.0420, 0.0220, 0.99),
                new TextSpan(4, 14, DOB_WORD[0], DOB_WORD[1], DOB_WORD[2], DOB_WORD[3], 0.99)), ExtractionSource.OCR, 0.9);
        BoundingBox off = FindingLocationMapper.resolveBoundingBox(alone, 4, 14).orElseThrow();
        FindingLocationMapper.coverMarginTrim(true);
        BoundingBox on = FindingLocationMapper.resolveBoundingBox(alone, 4, 14).orElseThrow();
        assertEquals(off.top(), on.top(), 1e-12);
        assertEquals(off.height(), on.height(), 1e-12, "the label beside it is on its own row: nothing cut");
    }

    @Test
    void theEdgeNeverMovesInsideTheValuesOwnWords() {
        // A word below that starts above the value's own bottom (OCR boxes overlapping): the edge stops at the own box.
        double[] cut = FindingLocationMapper.marginCut(List.of(new TextSpan(20, 25, 0.2100, 0.2050, 0.0500, 0.0250, 0.9)),
                0, 10, DOB_WORD[0], DOB_WORD[1], DOB_WORD[0] + DOB_WORD[2], DOB_WORD[1] + DOB_WORD[3],
                DOB_WORD[1] - 0.002, DOB_WORD[1] + DOB_WORD[3] + 0.002);
        assertEquals(DOB_WORD[1] + DOB_WORD[3], cut[1], 1e-12);
    }
}
