package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0187 (design chat 3 Dec 14:12, the v6d-06 leak): OCR read a co-owner's SSN with a digit missing ("71-56-6392",
 * word confidence 0.28). The AI proposed it under its SSN label; the plausibility check dropped it for not having nine
 * digits, before the own-label rule saw it, so nothing covered it and no person saw it. Such a proposal now goes through
 * the own-label rule: under its own label or read unsurely, a person decides; read clearly with no label of its own, it is
 * dropped (D1). Task 0193 A1 (design chat 3 Dec 23:48): under its own label it is now covered as read (it was a person,
 * SHAPE_NOT_VALID). Made-up values.
 */
class Task0187SsnDigitMissingTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final String EIGHT = "71-56-6392";

    @Test
    void anSsnReadWithADigitMissingIsRejectedForItsDigitsOnly() {
        var policy = new SensitiveCandidatePlausibilityPolicy();
        var rejected = policy.evaluate(EntityType.SSN, EIGHT, "Co-Owner SSN: " + EIGHT, false,
                ValidationOutcome.NOT_APPLICABLE);
        assertFalse(rejected.plausible());
        assertEquals("SSN_VALUE_NOT_NINE_DIGITS", rejected.reasonCode());
        assertTrue(SensitiveDataDetectionService.passedOnForAPerson(EntityType.SSN, rejected.reasonCode()));
    }

    @Test
    void aValueADigitShortOrLongIsNoMentionAndGoesOnToTheChecks() {
        // v6d-06: the AI gave "71-56-6392" for the co-owner; before 0187 the mention guard dropped it untraced.
        assertTrue(SensitiveDataDetectionService.isExposedSsnValue(proposal(EIGHT)));
        assertTrue(SensitiveDataDetectionService.isExposedSsnValue(proposal("712-56-63921")));
        assertTrue(SensitiveDataDetectionService.isExposedSsnValue(proposal("712-56-6392")));
        // A mention with no value, or a short number that is no last four, is still nothing to cover.
        assertFalse(SensitiveDataDetectionService.isExposedSsnValue(proposal("Social Security number")));
        assertFalse(SensitiveDataDetectionService.isExposedSsnValue(proposal("71-563")));
        assertFalse(SensitiveDataDetectionService.isExposedSsnValue(proposal("712-56-639214")));
    }

    private static com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.DiscoveredSensitiveContent
            proposal(String value) {
        return new com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.DiscoveredSensitiveContent(
                "SSN", 1, value, "Co-Owner Soc. Sec. # " + value, 0.9, "ai", "1");
    }

    @Test
    void everyOtherRejectStillDrops() {
        for (String reason : List.of("SSN_EIN_SHAPE", "SSN_INVALID_STRUCTURE", "SSN_LAST4_POLICY_DISABLED")) {
            assertFalse(SensitiveDataDetectionService.passedOnForAPerson(EntityType.SSN, reason), reason);
        }
        assertFalse(SensitiveDataDetectionService.passedOnForAPerson(EntityType.EIN, "SSN_VALUE_NOT_NINE_DIGITS"));
        assertFalse(SensitiveDataDetectionService.passedOnForAPerson(EntityType.CVV, "CVV_SHAPE"));
    }

    @Test
    void underItsOwnLabelAndReadUnsurelyItIsCovered() {
        PageText page = row(new String[] {"Co-Owner", "SSN:", EIGHT, "Date", "03/14/2026"}, 0.28);
        DetectedEntity held = held(page);
        assertNotNull(held, "never dropped under its own label");
        assertNull(held.reasonCode(), "0193 A1: covered as read (was SHAPE_NOT_VALID)");
        assertEquals("SSN", held.labelWords());
        assertEquals(page.text().indexOf(EIGHT), held.startOffset());
        assertTrue(held.confidence() <= SensitiveDataDetectionService.AI_ALONE_CONFIDENCE);
        assertTrue(held.detectorVersion().endsWith("plausibility=HOLD"), held.detectorVersion());
    }

    @Test
    void underItsOwnLabelAndReadClearlyItIsCovered() {
        DetectedEntity held = held(row(new String[] {"SSN:", EIGHT}, 0.95));
        assertNotNull(held);
        assertNull(held.reasonCode(), "0193 A1 (was SHAPE_NOT_VALID)");
        // Two digits off is no misread of one digit: still a person.
        String seven = "71-56-639";
        PageText page = row(new String[] {"SSN:", seven}, 0.95);
        int at = page.text().indexOf(seven);
        DetectedEntity twoOff = SensitiveDataDetectionService.heldForAPerson(EntityType.SSN, page, new HashMap<>(), TODAY,
                false, new DetectedEntity("SSN", 1, at, at + seven.length(), 0.75, "ai",
                        SensitiveDataDetectionService.aiFindingVersion("text-prompt", ValidationOutcome.NOT_APPLICABLE,
                                true, false)));
        assertNotNull(twoOff);
        assertEquals("SHAPE_NOT_VALID", twoOff.reasonCode());
    }

    @Test
    void withNoLabelReadUnsurelyItGoesToAPersonAndReadClearlyItIsDropped() {
        DetectedEntity unsure = held(row(new String[] {"Owner", "two", EIGHT}, 0.28));
        assertNotNull(unsure);
        assertEquals("CHARACTERS_UNSURE", unsure.reasonCode());
        assertNull(held(row(new String[] {"Owner", "two", EIGHT}, 0.95)), "D1: no label, no valid shape, read clearly");
    }

    @Test
    void theNumberWithNoLabelOfItsOwnButAnotherKindsLabelIsDropped() {
        assertNull(held(row(new String[] {"Account", "No.", EIGHT}, 0.95)));
    }

    // ---------------------------------------------------------------------------------------------------- helpers

    private static DetectedEntity held(PageText page) {
        int at = page.text().indexOf(EIGHT);
        String version = SensitiveDataDetectionService.aiFindingVersion("text-prompt", ValidationOutcome.NOT_APPLICABLE,
                true, false);
        return SensitiveDataDetectionService.heldForAPerson(EntityType.SSN, page, new HashMap<>(), TODAY, false,
                new DetectedEntity("SSN", 1, at, at + EIGHT.length(), 0.75, "ai", version));
    }

    /** One OCR row; the value's word has the given confidence, the others 0.95. */
    private static PageText row(String[] words, double valueConfidence) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double left = 0.10;
        for (String word : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            double width = 0.0075 * word.length();
            spans.add(new TextSpan(start, text.length(), left, 0.30, width, 0.012,
                    word.equals(EIGHT) ? valueConfidence : 0.95));
            left += width + 0.01;
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.6);
    }
}
