package com.securedoc.platform.application.settings.engine;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0351: the first engine profile repeats the install's settings, so nothing changes on the day of the upgrade. */
class InstallEngineChoicesTest {

    @Test
    void withNothingSetTheProductsDefaults() {
        Map<EngineChoice, String> c = InstallEngineChoices.of(name -> null);
        assertEquals(EngineChoice.DOCTR, c.get(EngineChoice.SCAN_READER));
        assertEquals(EngineChoice.TESSERACT, c.get(EngineChoice.SIDEWAYS_READER));
        assertEquals("", c.get(EngineChoice.PICTURE_AI_MODEL));
        assertEquals("", c.get(EngineChoice.TEXT_AI_MODEL));
        assertEquals(EngineChoice.OFF, c.get(EngineChoice.DOCLING));
        assertEquals(EngineChoice.OFF, c.get(EngineChoice.CLERK));
        assertEquals(EngineChoice.FULL_READ, c.get(EngineChoice.MANAGER_REREAD));
        assertEquals(EngineChoice.values().length, c.size(), "every choice is written");
    }

    @Test
    void theInstallsModelsSwitchesAndTestSettingAreRepeated() {
        Map<String, String> settings = Map.of(
                "securedoc.ai.vision.model", " picture-model ",
                "securedoc.ai.model", "text-model",
                "securedoc.detection.context-layer.regions", "docling",
                InstallEngineChoices.CLERK_SWITCH, "TRUE",
                "securedoc.test.final-check-vision.enabled", "false");
        Map<EngineChoice, String> c = InstallEngineChoices.of(settings::get);
        assertEquals("picture-model", c.get(EngineChoice.PICTURE_AI_MODEL));
        assertEquals("text-model", c.get(EngineChoice.TEXT_AI_MODEL));
        assertEquals(EngineChoice.ON, c.get(EngineChoice.DOCLING));
        assertEquals(EngineChoice.ON, c.get(EngineChoice.CLERK));
        assertEquals(EngineChoice.OFF, c.get(EngineChoice.MANAGER_REREAD),
                "the test setting (honoured only under a licence for tests, as today)");
    }

    @Test
    void choiceNamesAreStableAndOnlyTheReadersAreFixed() {
        for (EngineChoice c : EngineChoice.values()) assertEquals(c, EngineChoice.ofKey(c.key()).orElseThrow());
        assertTrue(EngineChoice.ofKey("not-a-choice").isEmpty());
        assertEquals(false, EngineChoice.SCAN_READER.changeable());
        assertEquals(false, EngineChoice.SIDEWAYS_READER.changeable());
        assertTrue(EngineChoice.TEXT_AI_MODEL.isModel() && EngineChoice.PICTURE_AI_MODEL.isModel());
    }
}
