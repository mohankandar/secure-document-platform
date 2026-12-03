package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0179 (owner option A, 3 Dec 09:10; v6d-06 ts-purchase, v6d-16): an unsure character is settled when two readers
 * read the same value, each under its own label, with a valid shape. Different characters, a missing label, another
 * reason, or one reader's two readings: a person as before. Made-up values.
 */
class Task0179ReadersAgreeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final String UNSURE = "CHARACTERS_UNSURE";

    private static final String TEXT = "Purchaser Dana Sample\nDate of Birth O4/05/1961  Soc. Sec. 412-55-7531\n";
    private static final PageText PAGE = new PageText(1, 612, 792, TEXT, List.of(), ExtractionSource.OCR, 0.8);

    private static DetectedEntity at(String kind, String value, String detector, String reason, String label) {
        int start = TEXT.indexOf(value);
        return new DetectedEntity(kind, 1, start, start + value.length(), 0.9, detector, "1", reason, label);
    }

    @Test
    void anUnsureRuleReadingAndAnAiReadingOfTheSameValueUnderItsLabelAgree() {
        DetectedEntity rules = at("DATE_OF_BIRTH", "O4/05/1961", "own-label-rule", UNSURE, "Date of Birth");
        DetectedEntity ai = at("DATE_OF_BIRTH", "O4/05/1961", "ai:model", null, "Date of Birth");
        assertTrue(SensitiveDataDetectionService.readersAgree(rules, ai, PAGE, TODAY));
        DetectedEntity ssnRules = at("SSN", "412-55-7531", "own-label-rule", UNSURE, "Soc. Sec.");
        DetectedEntity ssnAi = at("SSN", "412-55-7531", "ai:model", UNSURE, "Soc. Sec.");
        assertTrue(SensitiveDataDetectionService.readersAgree(ssnRules, ssnAi, PAGE, TODAY), "both unsure, same value");
    }

    @Test
    void differentCharactersAMissingLabelOrAnotherReasonStayWithAPerson() {
        DetectedEntity rules = at("SSN", "412-55-7531", "own-label-rule", UNSURE, "Soc. Sec.");
        DetectedEntity shorter = at("SSN", "412-55-753", "ai:model", null, "Soc. Sec.");
        assertFalse(SensitiveDataDetectionService.readersAgree(rules, shorter, PAGE, TODAY), "different characters");
        DetectedEntity unlabelled = at("SSN", "412-55-7531", "ai:model", null, null);
        assertFalse(SensitiveDataDetectionService.readersAgree(rules, unlabelled, PAGE, TODAY), "no label on one");
        DetectedEntity otherLabel = at("SSN", "412-55-7531", "ai:model", "OTHER_LABEL_CLAIMS", "Ref");
        assertFalse(SensitiveDataDetectionService.readersAgree(rules, otherLabel, PAGE, TODAY), "another reason");
        DetectedEntity sameReader = at("SSN", "412-55-7531", "ai:model+own-label-rule", null, "Soc. Sec.");
        assertFalse(SensitiveDataDetectionService.readersAgree(rules, sameReader, PAGE, TODAY), "the same reader twice");
        DetectedEntity otherKind = at("ITIN", "412-55-7531", "ai:model", null, "Soc. Sec.");
        assertFalse(SensitiveDataDetectionService.readersAgree(rules, otherKind, PAGE, TODAY), "another kind");
    }

    @Test
    void aShapeThatFailsIsNeverSettledByAgreement() {
        String text = "Date of Birth 13/45/1961\n";
        PageText page = new PageText(1, 612, 792, text, List.of(), ExtractionSource.OCR, 0.8);
        DetectedEntity a = new DetectedEntity("DATE_OF_BIRTH", 1, 14, 24, 0.9, "own-label-rule", "1", UNSURE, "Date of Birth");
        DetectedEntity b = new DetectedEntity("DATE_OF_BIRTH", 1, 14, 24, 0.9, "ai:model", "1", null, "Date of Birth");
        assertFalse(SensitiveDataDetectionService.readersAgree(a, b, page, TODAY));
    }

    @Test
    void ocrLettersReadAsDigitsCompareEqual() {
        assertEquals("04/05/1961", SensitiveDataDetectionService.agreedCharacters("O4/05/l961", 0, 10));
        assertEquals("412-55-7531", SensitiveDataDetectionService.agreedCharacters("4I2-55-7531", 0, 11));
    }
}
