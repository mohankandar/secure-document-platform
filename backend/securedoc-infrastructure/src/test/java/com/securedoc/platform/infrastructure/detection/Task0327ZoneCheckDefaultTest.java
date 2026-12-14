package com.securedoc.platform.infrastructure.detection;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0327 (the owner's word, 10 Dec 08:17): the machine-readable zone check and its OCR-tolerant reading are on by
 * default; setting either to false still turns it off (the settings line shows both, {@code OperationsLogLinesTest}).
 */
class Task0327ZoneCheckDefaultTest {

    private static String settingOf(String method) throws NoSuchMethodException {
        Method m = LocalRuleBasedDetectionAdapter.class.getMethod(method, boolean.class);
        return m.getParameters()[0].getAnnotation(Value.class).value();
    }

    @Test
    @DisplayName("0327: the zone check is on unless set to false")
    void zoneCheckDefaultsOn() throws Exception {
        assertEquals("${securedoc.detection.mrz-check.enabled:true}", settingOf("mrzCheck"));
    }

    @Test
    @DisplayName("0327: the zone check's OCR-tolerant reading is on unless set to false")
    void ocrTolerantDefaultsOn() throws Exception {
        assertEquals("${securedoc.detection.mrz-check.ocr-tolerant.enabled:true}", settingOf("mrzOcrTolerant"));
    }
}
