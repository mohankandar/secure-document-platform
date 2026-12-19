package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * On a striped scan the standard reader loses words rather than grading them low: the words it keeps read confidently,
 * and the rest of the page's letter ink is explained by no word. When that ink is at least half the page's letter ink,
 * the page goes to a person whole. Made-up pages: words, ink regions and the unread letter share are given as the
 * reader and its ink check give them.
 */
class InkOverWordsTest {

    private static final TenantId TENANT = TenantId.of(UUID.fromString("00000000-0000-0000-0000-00000000a038"));
    private static final VisualRegion CHECKED = new VisualRegion(VisualRegionType.INK_CHECKED, 0, 0, 1, 1, 1.0);

    private final Document document = Document.create(TENANT, PackageId.generate(), FileName.of("case.pdf"),
            MimeType.pdf(), 100, Checksum.sha256("e".repeat(64)), DocumentType.PDF);

    @BeforeEach
    void startOn() {
        InkOverWords.on(true);
    }

    @AfterEach
    void backToDefault() {
        InkOverWords.on(Boolean.parseBoolean(DetectionSettings.INK_OVER_WORDS_TO_PERSON_DEFAULT));
    }

    /** Ten words read at 0.95, and the given unread letter share (null: the ink was never checked). */
    private static PageText scan(ReadingEngine reader, Double unreadLetterShare) {
        return scan(reader, unreadLetterShare, 0);
    }

    /** As {@link #scan(ReadingEngine, Double)}, with unexplained ink of the given box area. */
    private static PageText scan(ReadingEngine reader, Double unreadLetterShare, double unexplained) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            if (i > 0) text.append(' ');
            spans.add(new TextSpan(text.length(), text.length() + 4, 0.1, 0.05 * (i + 1), 0.1, 0.01, 0.95));
            text.append("Word");
        }
        List<VisualRegion> regions = new ArrayList<>();
        if (unexplained > 0) regions.add(new VisualRegion(VisualRegionType.UNEXPLAINED_INK, 0.3, 0.3, unexplained / 0.2, 0.2, 1.0));
        if (unreadLetterShare != null) regions.add(CHECKED);
        return new PageText(1, 612, 792, text.toString(), spans, regions, ExtractionSource.OCR, 0.95, reader,
                unreadLetterShare);
    }

    @Test
    void aStripedScanWhoseUnreadLetterInkOutweighsItsWordsGoesToAPersonWhole() {
        List<Finding> out = SensitiveDataDetectionService.inkOverWordsForAPerson(document,
                Map.of(1, scan(ReadingEngine.STANDARD, 0.74)), List.of());

        assertEquals(1, out.size());
        Finding check = out.get(0);
        assertEquals(EntityType.UNREAD_PAGE, check.entityType());
        assertFalse(check.location().hasBoundingBox(), "the whole page");
        assertEquals(InkOverWords.REASON, check.detectorSource().version());
        assertEquals(InkOverWords.DETECTOR, check.detectorSource().detectorName());
    }

    @Test
    void theLineIsHalfTheLetterInk() {
        assertTrue(InkOverWords.held(scan(ReadingEngine.STANDARD, 0.5)));
        assertFalse(InkOverWords.held(scan(ReadingEngine.STANDARD, 0.49)));
    }

    @Test
    void aSkewedFormWhoseSlantedRulesLeaveLargeUnexplainedBoxesButNoUnreadLettersPasses() {
        assertFalse(InkOverWords.held(scan(ReadingEngine.STANDARD, 0.0, 0.1)), "rules are not letters");
    }

    @Test
    void aSignatureBesideAFullyReadFormPasses() {
        assertFalse(InkOverWords.held(scan(ReadingEngine.STANDARD, 0.1, 0.004)));
    }

    @Test
    void aPageWhoseInkWasNeverCheckedGoesToAPersonWhenItsWordsReadPoorly() {
        PageText unchecked = scan(ReadingEngine.STANDARD, null);
        PageText poorly = new PageText(1, 612, 792, unchecked.text(), unchecked.spans(), List.of(), ExtractionSource.OCR,
                0.85, ReadingEngine.STANDARD);
        assertTrue(InkOverWords.held(poorly), "nothing is known about its ink: fail closed");
        assertFalse(InkOverWords.held(unchecked), "read at 0.95: a clean page whose ink check failed");
    }

    @Test
    void onlyTheStandardReadersPagesAreWeighed() {
        assertFalse(InkOverWords.held(scan(ReadingEngine.PYTHON, 0.9)), "the reading service grades lost words low");
        assertFalse(InkOverWords.held(new PageText(1, 612, 792, "Word", List.of(), List.of(), ExtractionSource.NATIVE_PDF_TEXT,
                1.0)), "a text layer");
    }

    @Test
    void aPageWithNoWordsReadIsNotThisNetsPage() {
        assertFalse(InkOverWords.held(new PageText(1, 612, 792, " ", List.of(), List.of(CHECKED,
                new VisualRegion(VisualRegionType.UNEXPLAINED_INK, 0.1, 0.1, 0.5, 0.5, 1.0)), ExtractionSource.OCR, 0.0,
                ReadingEngine.STANDARD, 1.0)), "ink with no words is the ink-without-words net's");
    }

    @Test
    void itsCheckGivesWayToAnotherPageCheckOnItsPage() {
        PageBatchFindings.Candidate net = InkWithoutWordsTest.check(4, InkOverWords.DETECTOR, InkOverWords.REASON);
        PageBatchFindings.Candidate vision = InkWithoutWordsTest.check(4, "vision-page-check", "TEXT_NOT_READABLE");

        assertEquals(List.of(vision), PageCheckNets.oneCheckPerPage(List.of(net, vision)));
    }

    @Test
    void switchedOffNoPageIsWeighed() {
        InkOverWords.on(false);
        assertTrue(SensitiveDataDetectionService.inkOverWordsForAPerson(document,
                Map.of(1, scan(ReadingEngine.STANDARD, 0.9)), List.of()).isEmpty());
    }
}
