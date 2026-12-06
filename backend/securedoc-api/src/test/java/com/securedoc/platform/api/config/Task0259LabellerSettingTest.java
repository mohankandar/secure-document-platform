package com.securedoc.platform.api.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Task 0259: the labeller's internal switch, OFF by default, read and logged at start-up; fail closed. */
class Task0259LabellerSettingTest {

    @Test
    void offByDefault_nothingIsBuilt() {
        assertEquals(List.of("LABELLER_ENGINE engine=OFF"),
                logged(() -> assertNull(ApplicationServiceConfig.labellerShadow("OFF", ""))));
        assertEquals(List.of("LABELLER_ENGINE engine=OFF"),
                logged(() -> assertNull(ApplicationServiceConfig.labellerShadow("", "http://127.0.0.1:8785"))));
    }

    @Test
    void shadowWithItsService() {
        assertEquals(List.of("LABELLER_ENGINE engine=SHADOW service=http://127.0.0.1:8785"), logged(() ->
                assertNotNull(ApplicationServiceConfig.labellerShadow("SHADOW", " http://127.0.0.1:8785 "))));
    }

    @Test
    void shadowWithNoServiceOrAnyOtherValueStopsTheStart() {
        assertThrows(IllegalStateException.class, () -> ApplicationServiceConfig.labellerShadow("SHADOW", " "));
        assertThrows(IllegalStateException.class, () -> ApplicationServiceConfig.labellerShadow("ON", "http://x"));
    }

    @Test
    void theBeansJoinedSettingIsSplitAtTheBar() {
        // OFF: the detection given back as it is (here none); SHADOW with no URL or another value: the start stops.
        assertNull(ApplicationServiceConfig.withLabeller("OFF|", null));
        assertThrows(IllegalStateException.class, () -> ApplicationServiceConfig.withLabeller("SHADOW|", null));
        assertThrows(IllegalStateException.class, () -> ApplicationServiceConfig.withLabeller("ON|http://x", null));
    }

    static List<String> logged(Runnable work) {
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
                .filter(m -> m.startsWith("LABELLER_ENGINE")).toList();
    }
}
