package com.securedoc.platform.application.detection.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The value after a label, when a hand-written separator was split off or misread by the reader: "3/14/62" read as
 * "3/ 14 ( 62". With the switch on, a lone mark between two parts of the value is part of it, so the whole date is
 * covered; off, the value ends at the mark and the year stays readable. Made-up values.
 */
class ValueAcrossMarksTest {

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OcrSensitiveFieldSafetyPolicy.valueAcrossMarks(false);
    }

    @AfterEach
    void off() {
        OcrSensitiveFieldSafetyPolicy.valueAcrossMarks(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.VALUE_ACROSS_MARKS_DEFAULT));
    }

    private static String value(String raw) {
        return raw.substring(0, OcrSensitiveFieldSafetyPolicy.valueLength(raw));
    }

    @Test
    void offAMisreadSeparatorEndsTheValue() {
        assertEquals("3/ 14", value("3/ 14 ( 62"));
        assertEquals("123", value("123 - 45 - 6789"));
    }

    @Test
    void onAMisreadSeparatorBetweenPartsIsPartOfTheValue() {
        OcrSensitiveFieldSafetyPolicy.valueAcrossMarks(true);
        assertEquals("3/ 14 ( 62", value("3/ 14 ( 62"));
        assertEquals("123 - 45 - 6789", value("123 - 45 - 6789"));
        assertEquals("3 . 14 . 62", value("3 . 14 . 62"));
    }

    @Test
    void onAMarkBeforeWordsOrAGapStillEndsTheValue() {
        OcrSensitiveFieldSafetyPolicy.valueAcrossMarks(true);
        assertEquals("1962", value("1962 - Present"));
        assertEquals("3/14/62", value("3/14/62 -   Phone 555"));
        assertEquals("3/14/62", value("3/14/62 ("));
        assertEquals("3/14/62", value("3/14/62 ( see note"));
    }

    @Test
    void onAWordOfLettersIsNeverAMark() {
        OcrSensitiveFieldSafetyPolicy.valueAcrossMarks(true);
        assertEquals("3/14", value("3/14 of 62"));
    }

    @Test
    void theValueStillStartsWithItsFirstWordAndKeepsWhatItTookBefore() {
        OcrSensitiveFieldSafetyPolicy.valueAcrossMarks(true);
        assertEquals("Pending", value("Pending - 62"));
        assertEquals("123 45 6789", value("123 45 6789 Employer"));
        assertEquals("XXXX 1005", value("XXXX 1005"));
    }
}
