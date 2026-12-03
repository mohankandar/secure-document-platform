package com.securedoc.platform.api.debug;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0181 follow-up (B, QUEUE-C 11:16): a live replay asks the AI as the app does locally (application-local.yml). */
class PageReplayToolSettingsTest {

    @Test
    void withNothingSetTheReplayUsesTheLocalProfilesAiSettings() {
        Properties none = new Properties();
        assertEquals("none", PageReplayTool.reasoningEffort(none), "a thinking model's thinking is off, as in local runs");
        assertEquals(2048, PageReplayTool.number(none, "securedoc.ai.max-output-tokens", 2048));
    }

    @Test
    void theSettingsFileCanNameOtherValues() {
        Properties set = new Properties();
        set.setProperty("securedoc.ai.reasoning-effort", " low ");
        set.setProperty("securedoc.ai.max-output-tokens", "4096");
        assertEquals("low", PageReplayTool.reasoningEffort(set));
        assertEquals(4096, PageReplayTool.number(set, "securedoc.ai.max-output-tokens", 2048));
    }
}
