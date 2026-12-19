package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An AI may add a cover or a reason to look, never take a cover away alone: where a rule covers a date of birth and
 * the AI alone holds the same place for a person, the merge keeps the cover with the switch on. Any hold of a rule
 * still wins. Made-up places.
 */
class MergeKeepsCoverTest {

    private static final Set<EntityType> DOB = Set.of(EntityType.DATE_OF_BIRTH);

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        SensitiveDataDetectionService.mergeKeepsCover(false);
    }

    @AfterEach
    void off() {
        SensitiveDataDetectionService.mergeKeepsCover(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.MERGE_KEEPS_COVER_DEFAULT));
    }

    private static DetectedEntity rule(String reason) {
        return new DetectedEntity("DATE_OF_BIRTH", 1, 289, 299, 0.95, "own-label-rule", "1", reason, "MRZ");
    }

    private static DetectedEntity ai(String reason) {
        return new DetectedEntity("DATE_OF_BIRTH", 1, 289, 299, 0.9, "ai:text-model", "1.5.0", reason, null);
    }

    private static String reasonOf(List<DetectedEntity> semantic, List<DetectedEntity> deterministic) {
        List<DetectedEntity> merged = SensitiveDataDetectionService.mergeEvidence(semantic, deterministic, DOB);
        assertEquals(1, merged.size());
        return merged.get(0).reasonCode();
    }

    @Test
    void offTheAisHoldReplacesTheRulesCover() {
        assertEquals("LABEL_NOT_RECOGNISED", reasonOf(List.of(ai("LABEL_NOT_RECOGNISED")), List.of(rule(null))));
    }

    @Test
    void onTheRulesCoverStaysWhereOnlyTheAiHoldsTheSamePlace() {
        SensitiveDataDetectionService.mergeKeepsCover(true);
        assertNull(reasonOf(List.of(ai("LABEL_NOT_RECOGNISED")), List.of(rule(null))));
    }

    @Test
    void onARulesHoldStillWinsOverAnAiCover() {
        SensitiveDataDetectionService.mergeKeepsCover(true);
        assertEquals("LABEL_NOT_RECOGNISED", reasonOf(List.of(ai(null)), List.of(rule("LABEL_NOT_RECOGNISED"))));
    }

    @Test
    void onTwoAiReadingsWithAHoldStayAHold() {
        SensitiveDataDetectionService.mergeKeepsCover(true);
        assertEquals("LABEL_NOT_RECOGNISED", reasonOf(List.of(ai(null), ai("LABEL_NOT_RECOGNISED")), List.of()));
    }

    private static List<DetectedEntity> kept(List<DetectedEntity> semantic, List<DetectedEntity> deterministic) {
        List<DetectedEntity> kept = new ArrayList<>();
        SensitiveDataDetectionService.mergeEvidence(semantic, deterministic, DOB, java.util.Map.of(), kept);
        return kept;
    }

    @Test
    void onAKeptCoverIsListedSoItCanBeCountedAndMarked() {
        SensitiveDataDetectionService.mergeKeepsCover(true);
        List<DetectedEntity> kept = kept(List.of(ai("LABEL_NOT_RECOGNISED")), List.of(rule(null)));
        assertEquals(1, kept.size());
        assertEquals("own-label-rule", kept.get(0).detectorName());
    }

    @Test
    void offOrWhereARuleHoldsNothingIsListed() {
        assertTrue(kept(List.of(ai("LABEL_NOT_RECOGNISED")), List.of(rule(null))).isEmpty());
        SensitiveDataDetectionService.mergeKeepsCover(true);
        assertTrue(kept(List.of(ai(null)), List.of(rule("LABEL_NOT_RECOGNISED"))).isEmpty());
    }

    @Test
    void aFindingOverlappingAKeptCoverOfItsKindOnItsPageIsWhereTheAiWasOverruled() {
        List<DetectedEntity> kept = List.of(rule(null));
        assertTrue(SensitiveDataDetectionService.overrules(kept,
                new DetectedEntity("DATE_OF_BIRTH", 1, 285, 295, 0.9, "x", "1", null, null)));
        assertFalse(SensitiveDataDetectionService.overrules(kept,
                new DetectedEntity("SSN", 1, 289, 299, 0.9, "x", "1", null, null)));
        assertFalse(SensitiveDataDetectionService.overrules(kept,
                new DetectedEntity("DATE_OF_BIRTH", 2, 289, 299, 0.9, "x", "1", null, null)));
        assertFalse(SensitiveDataDetectionService.overrules(kept,
                new DetectedEntity("DATE_OF_BIRTH", 1, 299, 309, 0.9, "x", "1", null, null)));
    }
}
