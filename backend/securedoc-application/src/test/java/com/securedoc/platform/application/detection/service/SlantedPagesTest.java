package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A page whose reading shows slanted text gets one page check for a person; it never covers anything. */
class SlantedPagesTest {

    private static final TenantId TENANT = TenantId.of(UUID.fromString("00000000-0000-0000-0000-00000000051a"));

    private final Document document = Document.create(TENANT, PackageId.generate(), FileName.of("case.pdf"),
            MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF);

    private static PageText page(int number, boolean slanted) {
        List<VisualRegion> regions = new ArrayList<>();
        regions.add(new VisualRegion(VisualRegionType.INK_CHECKED, 0, 0, 1, 1, 1.0));
        if (slanted) regions.add(new VisualRegion(VisualRegionType.SLANTED_TEXT, 0.2, 0.3, 0.4, 0.2, 1.0));
        return new PageText(number, 612, 792, "Statement", List.of(), regions, ExtractionSource.OCR, 0.9);
    }

    @Test
    void onlyThePageWithSlantedTextGoesToAPersonAsAPageCheck() {
        List<Finding> out = SensitiveDataDetectionService.slantedPagesForAPerson(document,
                Map.of(1, page(1, false), 2, page(2, true)), List.of());

        assertEquals(1, out.size());
        Finding check = out.get(0);
        assertEquals(EntityType.UNREAD_PAGE, check.entityType());
        assertEquals(2, check.location().pageNumber());
        assertEquals(SlantedPages.REASON, check.detectorSource().version());
        assertEquals(SlantedPages.DETECTOR, check.detectorSource().detectorName());
    }

    @Test
    void aPageThatAlreadyHasAPageCheckGetsNoSecond() {
        Finding earlier = Finding.create(TENANT, document.id(), EntityType.UNREAD_PAGE, FindingLocation.unlocated(2),
                Confidence.of(0.0), new DetectorSource("id-page-check", "ID_PAGE_TO_PERSON"),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));

        assertTrue(SensitiveDataDetectionService.slantedPagesForAPerson(document, Map.of(2, page(2, true)),
                List.of(earlier)).isEmpty());
    }

    @Test
    void aPageWithoutSlantedTextIsNotSlanted() {
        assertFalse(SlantedPages.slanted(page(1, false)));
        assertTrue(SlantedPages.slanted(page(1, true)));
    }
}
