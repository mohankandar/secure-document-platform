package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.roles.ManagerConfig;
import com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.lang.reflect.Executable;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0327b (design chat 11 Dec 17:12): detection and the redaction bean read the zone check's two settings with one
 * default ({@link MrzCheckSetting}, on). Before, the redaction bean had its own copy, default off, so with the setting
 * left out the final check read zones differently from detection (round 14's known gap).
 */
class Task0327bOneZoneDefaultTest {

    /** Every {@code @Value} about the zone check on the class's methods and constructors. */
    private static List<String> zoneSettings(Class<?> type) {
        List<String> out = new ArrayList<>();
        for (Executable e : Stream.concat(Stream.of(type.getDeclaredMethods()), Stream.of(type.getDeclaredConstructors()))
                .toList()) {
            for (Parameter p : e.getParameters()) {
                Value v = p.getAnnotation(Value.class);
                if (v != null && v.value().contains("mrz-check")) out.add(v.value());
            }
        }
        return out;
    }

    @Test
    void theOneDefaultIsOn() {
        assertEquals("true", MrzCheckSetting.DEFAULT);
        assertEquals("${securedoc.detection.mrz-check.enabled:true}", MrzCheckSetting.VALUE);
        assertEquals("${securedoc.detection.mrz-check.ocr-tolerant.enabled:true}", MrzCheckSetting.OCR_TOLERANT_VALUE);
    }

    @Test
    void detectionAndTheRedactionBeanReadTheSameSettingsWithTheSameDefault() {
        List<String> detection = zoneSettings(LocalRuleBasedDetectionAdapter.class);
        List<String> redaction = zoneSettings(ManagerConfig.class); // Task C3: the redaction bean moved here
        List<String> both = List.of(MrzCheckSetting.VALUE, MrzCheckSetting.OCR_TOLERANT_VALUE);
        assertEquals(both.stream().sorted().toList(), detection.stream().sorted().toList(), "detection's zone settings");
        // Task 0336: the clerk's wiring reads the OCR-tolerant setting too; every reader in the class uses the one default.
        assertTrue(redaction.containsAll(both), "the redaction bean's zone settings: " + redaction);
        assertTrue(both.containsAll(redaction), "every zone setting in the class reads the one default: " + redaction);
    }
}
