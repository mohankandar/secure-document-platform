package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (ts1w-25's points contract, round 20261214-170208): "SSN#: <the SSN>", the SSN covered by another reader, still
 * raised UNREADABLE_AFTER_LABEL: the guard read ": …" as the value, its first word ":" no value. With
 * {@code securedoc.detection.field-label-double-mark.enabled} on, "#:" is one delimiter. Made-up values.
 */
class FieldLabelDoubleMarkTest {

    private final OcrSensitiveFieldSafetyPolicy policy = new OcrSensitiveFieldSafetyPolicy();
    private static final Set<EntityType> ENABLED = Set.of(EntityType.SSN, EntityType.DATE_OF_BIRTH);
    private static final String TEXT = "Member: Pat Sample\nSSN#: 987-65-4323\n";

    @AfterEach
    void off() {
        OcrSensitiveFieldSafetyPolicy.doubleMark(false);
    }

    private static PageText page(String text) {
        return new PageText(1, 612, 792, text, List.of(), ExtractionSource.OCR, 0.96);
    }

    private static DetectedEntity covered(String text, String value) {
        int at = text.indexOf(value);
        return new DetectedEntity("SSN", 1, at, at + value.length(), 0.90, "existing-detector", "test");
    }

    @Test
    void offACoveredSsnAfterTwoMarksStillAsksAPerson() {
        var result = policy.evaluate(Map.of(1, page(TEXT)), List.of(covered(TEXT, "987-65-4323")), ENABLED);
        assertEquals(1, result.reviewSignals().size(), "as before");
    }

    @Test
    void onACoveredSsnAfterTwoMarksAsksNoOne() {
        OcrSensitiveFieldSafetyPolicy.doubleMark(true);
        var result = policy.evaluate(Map.of(1, page(TEXT)), List.of(covered(TEXT, "987-65-4323")), ENABLED);
        assertTrue(result.reviewSignals().isEmpty(), result.reviewSignals().toString());
    }

    @Test
    void onAnUncoveredSsnAfterTwoMarksStillAsksAPerson() {
        OcrSensitiveFieldSafetyPolicy.doubleMark(true);
        var result = policy.evaluate(Map.of(1, page(TEXT)), List.of(), ENABLED);
        assertEquals(1, result.reviewSignals().size(), "an unresolved value is never let go");
    }
}
