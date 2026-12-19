package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A scanned page with ink on it where the text reader read no words goes to a person whole: whatever the ink says was
 * never searched. A truly blank page passes. Made-up pages: the ink is given as the reader's ink regions.
 */
class InkWithoutWordsTest {

    private static final TenantId TENANT = TenantId.of(UUID.fromString("00000000-0000-0000-0000-00000000a037"));
    private static final VisualRegion CHECKED = new VisualRegion(VisualRegionType.INK_CHECKED, 0, 0, 1, 1, 1.0);
    private static final VisualRegion MARK = new VisualRegion(VisualRegionType.UNEXPLAINED_INK, 0.2, 0.4, 0.3, 0.05, 1.0);

    private final Document document = Document.create(TENANT, PackageId.generate(), FileName.of("case.pdf"),
            MimeType.pdf(), 100, Checksum.sha256("e".repeat(64)), DocumentType.PDF);

    @BeforeEach
    void startOn() {
        InkWithoutWords.on(true);
    }

    @AfterEach
    void backToDefault() {
        InkWithoutWords.on(Boolean.parseBoolean(DetectionSettings.INK_WITHOUT_WORDS_TO_PERSON_DEFAULT));
    }

    private static PageText scan(int number, String text, VisualRegion... regions) {
        return new PageText(number, 612, 792, text, List.of(), List.of(regions), ExtractionSource.OCR, 0.0);
    }

    @Test
    void aScanWithInkAndNoWordsReadGoesToAPersonWhole() {
        List<Finding> out = SensitiveDataDetectionService.inkWithoutWordsForAPerson(document,
                Map.of(1, scan(1, "", MARK, CHECKED)), List.of());

        assertEquals(1, out.size());
        Finding check = out.get(0);
        assertEquals(EntityType.UNREAD_PAGE, check.entityType());
        assertEquals(1, check.location().pageNumber());
        assertFalse(check.location().hasBoundingBox(), "the whole page");
        assertEquals(InkWithoutWords.REASON, check.detectorSource().version());
        assertEquals(InkWithoutWords.DETECTOR, check.detectorSource().detectorName());
    }

    @Test
    void aTrulyBlankPagePasses() {
        assertFalse(InkWithoutWords.held(scan(1, "  ", CHECKED)), "ink checked, none found");
    }

    @Test
    void aPageWhoseInkWasNeverCheckedGoesToAPerson() {
        assertTrue(InkWithoutWords.held(scan(1, "")), "nothing is known about its ink: fail closed");
    }

    @Test
    void aPageWithWordsReadIsNotThisNetsPage() {
        assertFalse(InkWithoutWords.held(scan(1, "Agreement", MARK, CHECKED)));
    }

    @Test
    void aPageReadFromItsTextLayerIsNotThisNetsPage() {
        assertFalse(InkWithoutWords.held(new PageText(1, 612, 792, "", List.of(), List.of(MARK),
                ExtractionSource.NATIVE_PDF_TEXT, 1.0)));
    }

    @Test
    void aPageThatAlreadyHasAPageCheckGetsNoSecond() {
        Finding earlier = Finding.create(TENANT, document.id(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(2),
                Confidence.of(0.0), new DetectorSource("slanted-text-check", "SLANTED_TEXT"),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));

        assertTrue(SensitiveDataDetectionService.inkWithoutWordsForAPerson(document,
                Map.of(2, scan(2, "", MARK, CHECKED)), List.of(earlier)).isEmpty());
    }

    @Test
    void itsCheckGivesWayToAnotherPageCheckOnItsPageAndStaysOnItsOwn() {
        PageBatchFindings.Candidate ink4 = check(4, InkWithoutWords.DETECTOR, InkWithoutWords.REASON);
        PageBatchFindings.Candidate vision4 = check(4, "vision-page-check", "VISION_OFF");
        PageBatchFindings.Candidate ink3 = check(3, InkWithoutWords.DETECTOR, InkWithoutWords.REASON);

        assertEquals(List.of(vision4, ink3), PageCheckNets.oneCheckPerPage(List.of(ink4, vision4, ink3)));
    }

    @Test
    void switchedOffNoPageIsHeld() {
        InkWithoutWords.on(false);
        assertTrue(SensitiveDataDetectionService.inkWithoutWordsForAPerson(document,
                Map.of(1, scan(1, "", MARK, CHECKED)), List.of()).isEmpty());
    }

    static PageBatchFindings.Candidate check(int page, String detector, String why) {
        return new PageBatchFindings.Candidate(EntityType.UNREAD_PAGE, FindingLocation.unlocated(page), 0.0,
                new DetectorSource(detector, why), FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()),
                com.securedoc.platform.domain.finding.FindingPlacement.forPerson(
                        com.securedoc.platform.domain.finding.FindingPlacement.Reader.PAGE_CHECK,
                        com.securedoc.platform.domain.finding.FindingPlacement.Method.CHECK,
                        com.securedoc.platform.domain.finding.FindingPlacement.How.PAGE, why));
    }
}
