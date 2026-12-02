package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingPlacement.How;
import com.securedoc.platform.domain.finding.FindingPlacement.Method;
import com.securedoc.platform.domain.finding.FindingPlacement.Reader;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0163: what the detection service covers without a person. Kinds and places only; no value. */
class AutoConfirm0163Test {
    private static final TenantId TENANT = TenantId.generate();
    private static final TenantRedactionPolicy POLICY = new TenantRedactionPolicy(TENANT,
            EnumSet.of(EntityType.SSN, EntityType.PERSON_NAME), 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());

    /** Audit bug 2 (0160 V12): a box the model drew implausibly is never covered without a person, whatever its score. */
    @Test
    void aPlacementThatAsksForAPersonIsNeverCoveredAutomatically() {
        assertFalse(SensitiveDataDetectionService.autoConfirms(finding(EntityType.SSN, 0.95,
                VisionFindings.modelBox(BoundingBox.of(0.1, 0.1, 0.9, 0.9), false)), POLICY), "a box over most of the page");
        for (String reason : List.of(FindingPlacement.KINDS_DISAGREE, FindingPlacement.KIND_UNSURE,
                FindingPlacement.UNREADABLE_AFTER_LABEL, FindingPlacement.BOX_WORDS_NOT_KIND)) {
            assertFalse(SensitiveDataDetectionService.autoConfirms(finding(EntityType.SSN, 0.95,
                    FindingPlacement.forPerson(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX, reason)), POLICY), reason);
        }
    }

    @Test
    void aPlacedFindingOverTheLineIsStillCoveredAndTheOtherRulesStand() {
        FindingPlacement placed = FindingPlacement.automatic(Reader.PDF_TEXT, Method.PATTERN, How.READER_WORDS);
        assertTrue(SensitiveDataDetectionService.autoConfirms(finding(EntityType.SSN, 0.95, placed), POLICY));
        assertTrue(SensitiveDataDetectionService.autoConfirms(finding(EntityType.SSN, 0.95, null), POLICY),
                "a finding saved before task 0105 has no placement");
        assertFalse(SensitiveDataDetectionService.autoConfirms(finding(EntityType.PERSON_NAME, 0.99, placed), POLICY),
                "names: always a person");
        TenantRedactionPolicy all = new TenantRedactionPolicy(TENANT, EnumSet.of(EntityType.SSN), 0.80,
                ReviewMode.REVIEW_ALL, true, Instant.now());
        assertFalse(SensitiveDataDetectionService.autoConfirms(finding(EntityType.SSN, 0.95, placed), all),
                "review all");
    }

    private static Finding finding(EntityType type, double confidence, FindingPlacement placement) {
        Finding finding = Finding.create(TENANT, DocumentId.generate(), type,
                FindingLocation.withBounds(1, 0, 9, BoundingBox.of(0.1, 0.1, 0.2, 0.02)), Confidence.of(confidence),
                new DetectorSource("rules", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()));
        if (placement != null) finding.applyPlacement(placement);
        return finding;
    }
}
