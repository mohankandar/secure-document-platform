package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * An AI may add a cover or a reason to look, never take a cover away alone: where a rule covers a date of birth and
 * the AI alone holds the same place for a person, the merge keeps the cover with the switch on. Any hold of a rule
 * still wins. Made-up places.
 */
class MergeKeepsCoverTest {

    private static final Set<EntityType> DOB = Set.of(EntityType.DATE_OF_BIRTH);

    @AfterEach
    void off() {
        SensitiveDataDetectionService.mergeKeepsCover(false);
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
}
