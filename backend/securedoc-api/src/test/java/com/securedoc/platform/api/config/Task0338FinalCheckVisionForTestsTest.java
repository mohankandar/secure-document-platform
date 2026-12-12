package com.securedoc.platform.api.config;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0338 (owner 12 Dec 11:25, test runs only): the vision model is kept off the finished file only while the property
 * is false and the licence is one for tests; any other licence reads as always, whatever the property says.
 */
class Task0338FinalCheckVisionForTestsTest {

    @Test
    void thePropertysName() {
        assertEquals("securedoc.test.final-check-vision.enabled", ApplicationServiceConfig.FINAL_CHECK_VISION);
    }

    @Test
    void offOnlyWithThePropertyFalseUnderALicenceForTests() {
        assertTrue(ApplicationServiceConfig.finalCheckVisionOff(false, () -> true).getAsBoolean());
        assertFalse(ApplicationServiceConfig.finalCheckVisionOff(false, () -> false).getAsBoolean(),
                "a production licence: the property is ignored");
        assertFalse(ApplicationServiceConfig.finalCheckVisionOff(true, () -> true).getAsBoolean(), "the default");
        assertFalse(ApplicationServiceConfig.finalCheckVisionOff(true, () -> false).getAsBoolean());
    }

    @Test
    void theLicenceIsAskedAtEachCheck() {
        AtomicBoolean forTests = new AtomicBoolean(true);
        var off = ApplicationServiceConfig.finalCheckVisionOff(false, forTests::get);
        assertTrue(off.getAsBoolean());
        forTests.set(false);
        assertFalse(off.getAsBoolean(), "a production licence installed while running: read as always");
    }
}
