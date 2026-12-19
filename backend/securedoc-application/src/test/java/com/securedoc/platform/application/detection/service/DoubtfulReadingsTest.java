package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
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
 * A page the text reader read with a low mean word confidence (a striped or smudged scan) goes to a person whole: its
 * words cannot be trusted, so no rule's silence on it is proof. Only pages read by OCR; a text layer is not graded.
 */
class DoubtfulReadingsTest {

    private static final TenantId TENANT = TenantId.of(UUID.fromString("00000000-0000-0000-0000-0000000d0b70"));

    private final Document document = Document.create(TENANT, PackageId.generate(), FileName.of("case.pdf"),
            MimeType.pdf(), 100, Checksum.sha256("e".repeat(64)), DocumentType.PDF);

    @BeforeEach
    void startOn() {
        DoubtfulReadings.on(true);
    }

    @AfterEach
    void backToDefault() {
        DoubtfulReadings.on(Boolean.parseBoolean(DetectionSettings.DOUBTFUL_READING_TO_PERSON_DEFAULT));
    }

    private static PageText page(int number, ExtractionSource source, double confidence) {
        return new PageText(number, 612, 792, "Agreement", List.of(), List.of(), source, confidence);
    }

    @Test
    void onlyThePageReadWithLowConfidenceGoesToAPerson() {
        List<Finding> out = SensitiveDataDetectionService.doubtfulReadingsForAPerson(document,
                Map.of(1, page(1, ExtractionSource.OCR, 0.97), 2, page(2, ExtractionSource.OCR, 0.64)), List.of());

        assertEquals(1, out.size());
        Finding check = out.get(0);
        assertEquals(EntityType.UNREAD_PAGE, check.entityType());
        assertEquals(2, check.location().pageNumber());
        assertEquals(DoubtfulReadings.REASON, check.detectorSource().version());
        assertEquals(DoubtfulReadings.DETECTOR, check.detectorSource().detectorName());
    }

    @Test
    void theLineIsBelowNineTenths() {
        assertTrue(DoubtfulReadings.doubtful(page(1, ExtractionSource.OCR, 0.8999)));
        assertFalse(DoubtfulReadings.doubtful(page(1, ExtractionSource.OCR, 0.90)));
    }

    @Test
    void eachPageIsJudgedByTheLineOfTheReaderThatReadIt() {
        assertEquals(0.90, DoubtfulReadings.lineFor(com.securedoc.platform.application.reading.ReadingEngine.PYTHON));
        assertEquals(0.90, DoubtfulReadings.lineFor(com.securedoc.platform.application.reading.ReadingEngine.STANDARD),
                "kept at the service's line until the striped-page net for this reader stands");
        assertTrue(DoubtfulReadings.doubtful(new PageText(1, 612, 792, "Agreement", List.of(), List.of(),
                ExtractionSource.OCR, 0.85, com.securedoc.platform.application.reading.ReadingEngine.PYTHON)));
    }

    @Test
    void aTextLayerIsNeverGraded() {
        assertFalse(DoubtfulReadings.doubtful(page(1, ExtractionSource.NATIVE_PDF_TEXT, 0.0)));
    }

    @Test
    void aPageThatAlreadyHasAPageCheckGetsNoSecond() {
        Finding earlier = Finding.create(TENANT, document.id(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(2),
                Confidence.of(0.0), new DetectorSource("vision-page-check", "TEXT_NOT_READABLE"),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));

        assertTrue(SensitiveDataDetectionService.doubtfulReadingsForAPerson(document,
                Map.of(2, page(2, ExtractionSource.OCR, 0.40)), List.of(earlier)).isEmpty());
    }

    @Test
    void aPageWithNoWordsReadIsNotADoubtfulReading() {
        assertFalse(DoubtfulReadings.doubtful(new PageText(1, 612, 792, "  ", List.of(), List.of(), ExtractionSource.OCR,
                0.10)), "a blank page passes; a page OCR could not read has its own check");
    }

    @Test
    void aDoubtfulCheckGivesWayToAnotherPageCheckOnItsPageAndStaysOnItsOwn() {
        PageBatchFindings.Candidate doubtful4 = check(4, DoubtfulReadings.DETECTOR, DoubtfulReadings.REASON);
        PageBatchFindings.Candidate vision4 = check(4, "vision-page-check", "TEXT_NOT_READABLE");
        PageBatchFindings.Candidate doubtful3 = check(3, DoubtfulReadings.DETECTOR, DoubtfulReadings.REASON);

        assertEquals(List.of(vision4, doubtful3), PageCheckNets.oneCheckPerPage(List.of(doubtful4, vision4, doubtful3)));
    }

    private static PageBatchFindings.Candidate check(int page, String detector, String why) {
        return new PageBatchFindings.Candidate(EntityType.UNREAD_PAGE, FindingLocation.unlocated(page), 0.0,
                new DetectorSource(detector, why), FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()),
                com.securedoc.platform.domain.finding.FindingPlacement.forPerson(
                        com.securedoc.platform.domain.finding.FindingPlacement.Reader.PAGE_CHECK,
                        com.securedoc.platform.domain.finding.FindingPlacement.Method.CHECK,
                        com.securedoc.platform.domain.finding.FindingPlacement.How.PAGE, why));
    }

    @Test
    void switchedOffNoPageIsGraded() {
        DoubtfulReadings.on(false);
        assertTrue(SensitiveDataDetectionService.doubtfulReadingsForAPerson(document,
                Map.of(1, page(1, ExtractionSource.OCR, 0.40)), List.of()).isEmpty());
    }
}
