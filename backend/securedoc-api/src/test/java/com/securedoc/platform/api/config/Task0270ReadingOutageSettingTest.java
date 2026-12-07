package com.securedoc.platform.api.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.processing.service.ReadingOutage;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0270 (owner 6 Dec 23:43): the switch {@code securedoc.reading.standard-fallback} (off by default) and the restart
 * settings, read and logged once at start-up; PYTHON with no address and no fallback stops the start.
 */
class Task0270ReadingOutageSettingTest {

    @Test
    void python_fallbackOffByDefault_casesWaitForTheService_andTheStartUpLineSaysSo() {
        List<String> lines = new ArrayList<>();
        ReadingOutage outage = logged(lines, () -> ApplicationServiceConfig.readingOutage("PYTHON",
                "http://127.0.0.1:1", new MockEnvironment()));
        assertEquals(List.of("READING_OUTAGE_SETTING standardFallback=false probeSeconds=15 restart=off"), lines);
        assertTrue(outage.confirms(), "nothing answers at that address: the outage starts (its check is monitoring's)");
    }

    @Test
    void fallbackOn_isTheOldPath_nothingWaits() {
        List<String> lines = new ArrayList<>();
        ReadingOutage outage = logged(lines, () -> ApplicationServiceConfig.readingOutage("PYTHON", "http://127.0.0.1:1",
                new MockEnvironment().withProperty("securedoc.reading.standard-fallback", "true")));
        assertEquals(List.of("READING_OUTAGE_SETTING standardFallback=true probeSeconds=15 restart=off"), lines);
        assertFalse(outage.confirms());
    }

    @Test
    void standardReading_nothingWaits() {
        assertFalse(ApplicationServiceConfig.readingOutage("STANDARD", "", new MockEnvironment()).confirms());
    }

    @Test
    void pythonWithNoAddress_andNoFallback_stopsTheStart() {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> ApplicationServiceConfig.readingOutage("PYTHON", " ", new MockEnvironment()));
        assertTrue(refused.getMessage().contains("securedoc.reading.python.url"));
        assertFalse(ApplicationServiceConfig.readingOutage("PYTHON", " ", new MockEnvironment()
                .withProperty("securedoc.reading.standard-fallback", "true")).confirms(), "with the fallback it starts");
    }

    @Test
    void theRestartSettings_onThisMachine_areNamedOnTheLine() {
        List<String> lines = new ArrayList<>();
        logged(lines, () -> ApplicationServiceConfig.readingOutage("PYTHON", "http://127.0.0.1:1", new MockEnvironment()
                .withProperty("securedoc.reading.python.restart.python", "python")
                .withProperty("securedoc.reading.python.restart.directory", ".")
                .withProperty("securedoc.reading.outage.probe-seconds", "20")));
        assertEquals(List.of("READING_OUTAGE_SETTING standardFallback=false probeSeconds=20 restart=on(tries=3,minSeconds=60)"),
                lines);
    }

    @Test
    void theStartScriptsEnvironmentNames_reachTheRestartSettings() {
        // Start-LexaVault-Local.ps1 passes SECUREDOC_READING_PYTHON_RESTART_* (task 0270).
        var env = new org.springframework.core.env.StandardEnvironment();
        env.getPropertySources().addFirst(new org.springframework.core.env.SystemEnvironmentPropertySource("test",
                java.util.Map.of("SECUREDOC_READING_PYTHON_RESTART_PYTHON", "python",
                        "SECUREDOC_READING_PYTHON_RESTART_DIRECTORY", ".",
                        "SECUREDOC_READING_PYTHON_RESTART_LOG_FILE", "rs.log",
                        "SECUREDOC_READING_PYTHON_RESTART_PID_FILE", "rs.pid",
                        "SECUREDOC_READING_PYTHON_RESTART_MARKER_FILE", "rs-started")));
        assertEquals("rs.log", env.getProperty("securedoc.reading.python.restart.log-file"));
        assertEquals("rs.pid", env.getProperty("securedoc.reading.python.restart.pid-file"));
        assertEquals("rs-started", env.getProperty("securedoc.reading.python.restart.marker-file"));
        List<String> lines = new ArrayList<>();
        logged(lines, () -> ApplicationServiceConfig.readingOutage("PYTHON", "http://localhost:1", env));
        assertEquals(List.of("READING_OUTAGE_SETTING standardFallback=false probeSeconds=15 restart=on(tries=3,minSeconds=60)"),
                lines);
    }

    private static <T> T logged(List<String> lines, java.util.function.Supplier<T> work) {
        Logger logger = (Logger) LoggerFactory.getLogger(ApplicationServiceConfig.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            return work.get();
        } finally {
            logger.detachAppender(appender);
            appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                    .filter(m -> m.startsWith("READING_OUTAGE")).forEach(lines::add);
        }
    }
}
