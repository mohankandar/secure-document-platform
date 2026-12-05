package com.securedoc.platform.api.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.reading.ReadingEngine;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Task 0218 (owner 4 Dec 20:40): the reading is one platform setting, read and logged at start-up. */
class Task0218ReadingSettingTest {

    @Test
    void standardByDefault_pythonWithItsService_andTheStartUpLogSaysWhich() {
        assertEquals(List.of("READING_ENGINE engine=STANDARD service=none"), logged(() ->
                assertEquals(ReadingEngine.STANDARD, ApplicationServiceConfig.readingEngine("STANDARD", ""))));
        assertEquals(List.of("READING_ENGINE engine=PYTHON service=http://127.0.0.1:8765"), logged(() ->
                assertEquals(ReadingEngine.PYTHON, ApplicationServiceConfig.readingEngine("PYTHON", " http://127.0.0.1:8765 "))));
    }

    @Test
    void pythonWithNoServiceStartsButWarns() {
        List<String> lines = logged(() -> assertEquals(ReadingEngine.PYTHON, ApplicationServiceConfig.readingEngine("python", " ")));
        assertEquals(1, lines.size());
        assertEquals(true, lines.get(0).startsWith("READING_ENGINE engine=PYTHON service=NOT_CONFIGURED"), lines.toString());
    }

    @Test
    void anyOtherNameStopsTheStart() {
        assertThrows(IllegalArgumentException.class, () -> ApplicationServiceConfig.readingEngine("TESSERACT", ""));
    }

    private static List<String> logged(Runnable work) {
        Logger logger = (Logger) LoggerFactory.getLogger(ApplicationServiceConfig.class);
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
