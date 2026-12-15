package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Check 1, work10c cause 2 ({@code final-cover-spends}, C's look (b), 15 Dec 05:10): the final check counts only the find
 * step's and a person's covers as spending a label beside them, never one the final check or the second check added.
 */
class FinalCheckCoversTest {
    private static final TenantId TENANT = TenantId.generate();

    @Test
    @DisplayName("the find step's covers carry their page, kind and box; the checks' own covers are left out")
    void onlyTheFindStepsAndAPersonsCovers() {
        Finding cvv = finding(EntityType.CVV, "own-label-rule", 2);
        Finding byPerson = finding(EntityType.SSN, "manual", 1);
        Finding byFinalCheck = finding(EntityType.CVV, "final-check", 2);
        Finding bySecondCheck = finding(EntityType.CREDIT_CARD_NUMBER, "second-check", 2);
        Finding unplaced = Finding.create(TENANT, DocumentId.generate(), EntityType.CVV, FindingLocation.unlocated(2),
                Confidence.of(0.95), new DetectorSource("own-label-rule", "1"),
                FindingOrigin.of(DetectionPath.TEXT, List.of()));

        List<OwnLabelRule.Cover> covers = DocumentRedactionService.coversForFinalCheck(
                List.of(cvv, byPerson, byFinalCheck, bySecondCheck, unplaced));

        assertEquals(List.of(new OwnLabelRule.Cover(2, EntityType.CVV, 0.27, 0.10, 0.03, 0.0139),
                new OwnLabelRule.Cover(1, EntityType.SSN, 0.27, 0.10, 0.03, 0.0139)), covers);
    }

    private static Finding finding(EntityType type, String detector, int page) {
        return Finding.create(TENANT, DocumentId.generate(), type,
                FindingLocation.withBounds(page, 0, 3, BoundingBox.of(0.27, 0.10, 0.03, 0.0139)), Confidence.of(0.95),
                new DetectorSource(detector, "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()));
    }
}
