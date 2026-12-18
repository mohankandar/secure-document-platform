package com.securedoc.platform.api.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.api.config.roles.ReadersConfig;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.settings.DetectionSettings;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The platform's reading is one setting with one default: the reading service (PYTHON) at its own address on this
 * machine. {@code SECUREDOC_READING_ENGINE=STANDARD} turns the service off. The start-up line names the engine.
 */
class ReadingEngineSettingTest {

    @Test
    void theReadingServiceIsTheOneDefaultAndApplicationYmlDoesNotRestateIt() throws IOException {
        assertEquals("PYTHON", DetectionSettings.READING_ENGINE_DEFAULT);
        String yml = applicationYml();
        assertFalse(yml.contains("SECUREDOC_READING_ENGINE:"), "the default lives only in DetectionSettings");
        assertTrue(yml.contains("${SECUREDOC_READING_PYTHON_URL:http://127.0.0.1:8765}"), "the service's own address");
    }

    @Test
    void theEnvironmentVariableStillChoosesTheEngine() {
        StandardEnvironment unset = environment(Map.of());
        assertEquals("PYTHON", unset.resolvePlaceholders(DetectionSettings.READING_ENGINE_VALUE));
        StandardEnvironment standard = environment(Map.of("SECUREDOC_READING_ENGINE", "STANDARD"));
        assertEquals("STANDARD", standard.resolvePlaceholders(DetectionSettings.READING_ENGINE_VALUE));
    }

    @Test
    void theStartLineNamesTheEngineAndTheService() {
        assertEquals(List.of("READING_ENGINE engine=PYTHON service=http://127.0.0.1:8765"), logged(() ->
                assertEquals(ReadingEngine.PYTHON, ReadersConfig.readingEngine("PYTHON", " http://127.0.0.1:8765 "))));
        assertEquals(List.of("READING_ENGINE engine=STANDARD service=none"), logged(() ->
                assertEquals(ReadingEngine.STANDARD, ReadersConfig.readingEngine("STANDARD", ""))));
    }

    @Test
    void theReadingServiceWithNoAddressStartsButWarns() {
        List<String> lines = logged(() -> assertEquals(ReadingEngine.PYTHON, ReadersConfig.readingEngine("python", " ")));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).startsWith("READING_ENGINE engine=PYTHON service=NOT_CONFIGURED"), lines.toString());
    }

    @Test
    void anyOtherNameStopsTheStart() {
        assertThrows(IllegalArgumentException.class, () -> ReadersConfig.readingEngine("TESSERACT", ""));
    }

    private static StandardEnvironment environment(Map<String, Object> variables) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        return environment;
    }

    private static String applicationYml() throws IOException {
        try (InputStream in = ReadingEngineSettingTest.class.getResourceAsStream("/application.yml")) {
            assertNotNull(in, "application.yml on the class path");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> logged(Runnable work) {
        Logger logger = (Logger) LoggerFactory.getLogger(ReadersConfig.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            work.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(m -> m.startsWith("READING_ENGINE")).toList();
    }
}
