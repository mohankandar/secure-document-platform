package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.roles.AssistantConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Task 0295 (Source A): {@code securedoc.detection.context-layer.regions}: reader-lines by default; docling needs the reading service's address; anything else stops the start. */
class Task0295RegionsSettingTest {

    @Test
    @DisplayName("reader-lines (or unset): no cell source; docling with an address: the reading service's regions")
    void values() {
        assertNull(AssistantConfig.pageRegions("reader-lines", "http://127.0.0.1:8765"));
        assertNull(AssistantConfig.pageRegions(" ", ""));
        assertNotNull(AssistantConfig.pageRegions(" Docling ", "http://127.0.0.1:8765"));
    }

    @Test
    @DisplayName("docling without an address, or an unknown value: refused")
    void refused() {
        assertThrows(IllegalStateException.class, () -> AssistantConfig.pageRegions("docling", " "));
        assertThrows(IllegalStateException.class, () -> AssistantConfig.pageRegions("layout", "http://x"));
    }
}
