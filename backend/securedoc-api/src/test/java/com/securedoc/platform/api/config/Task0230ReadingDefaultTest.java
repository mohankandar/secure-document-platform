package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.roles.ReadersConfig;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0230 (owner 5 Dec 22:25): the Python reading is the platform's reading by default, at the reading service's own
 * address on this machine; the standard reading stays the fallback for a page the service does not read, and
 * {@code SECUREDOC_READING_ENGINE=STANDARD} turns it off. The start-up line names the engine.
 */
class Task0230ReadingDefaultTest {

    private static String applicationYml() throws IOException {
        try (InputStream in = Task0230ReadingDefaultTest.class.getResourceAsStream("/application.yml")) {
            assertNotNull(in, "application.yml on the class path");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String defaultOf(String yml, String variable) {
        Matcher m = Pattern.compile("\\$\\{" + variable + ":([^}]*)}").matcher(yml);
        assertTrue(m.find(), variable + " in application.yml");
        return m.group(1);
    }

    @Test
    void thePythonReadingIsTheDefaultAtTheServicesOwnAddress() throws IOException {
        String yml = applicationYml();
        assertEquals("PYTHON", defaultOf(yml, "SECUREDOC_READING_ENGINE"));
        assertEquals("http://127.0.0.1:8765", defaultOf(yml, "SECUREDOC_READING_PYTHON_URL"));
    }

    @Test
    void theDefaultStartsAndTheStartUpLineNamesTheEngineAndTheService() {
        assertEquals(List.of("READING_ENGINE engine=PYTHON service=http://127.0.0.1:8765"),
                Task0218ReadingSettingTest.logged(() -> ReadersConfig.readingEngine("PYTHON",
                        "http://127.0.0.1:8765")));
    }

    @Test
    void standardStillTurnsItOff() {
        assertEquals(List.of("READING_ENGINE engine=STANDARD service=none"),
                Task0218ReadingSettingTest.logged(() -> ReadersConfig.readingEngine("STANDARD", "")));
    }
}
