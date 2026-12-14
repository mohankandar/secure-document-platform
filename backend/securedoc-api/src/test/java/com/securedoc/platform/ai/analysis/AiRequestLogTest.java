package com.securedoc.platform.ai.analysis;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0152: AI_REQUEST (DEBUG), AI_REQUEST_SLOW (WARN), in flight, and the window average. */
class AiRequestLogTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(AiRequestLog.class);
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    private Level before;
    private MutableClock clock;

    @BeforeEach
    void capture() {
        clock = new MutableClock(Instant.parse("2026-12-01T00:00:00Z"));
        AiRequestLog.reset(clock);
        before = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        lines.start();
        logger.addAppender(lines);
    }

    @AfterEach
    void release() {
        logger.detachAppender(lines);
        logger.setLevel(before);
        AiRequestLog.reset(null);
    }

    @Test
    void eachRequestIsADebugLineWithTimeTokensAndFinish() {
        AiRequestLog.done(AiRequestLog.Kind.TEXT, 1200, 900, 80, "stop", true);
        ILoggingEvent line = lines.list.get(0);
        assertEquals(Level.DEBUG, line.getLevel());
        assertEquals("AI_REQUEST kind=TEXT ms=1200 tokensIn=900 tokensOut=80 finish=stop", line.getFormattedMessage());
        AiRequestLog.done(AiRequestLog.Kind.VISION, 10, 0, 0, "not a code <x>", false);
        assertEquals("AI_REQUEST kind=VISION ms=10 tokensIn=0 tokensOut=0 finish=unknown", lines.list.get(1).getFormattedMessage());
    }

    @Test
    void aRequestThreeTimesSlowerThanTheRunningAverageIsAWarning() {
        for (int i = 0; i < AiRequestLog.MIN_SAMPLES; i++) AiRequestLog.done(AiRequestLog.Kind.TEXT, 1000, 1, 1, "stop", true);
        AiRequestLog.done(AiRequestLog.Kind.TEXT, 2900, 1, 1, "stop", true);
        assertTrue(warnings().isEmpty(), "under three times the average");
        AiRequestLog.done(AiRequestLog.Kind.TEXT, 9000, 1, 1, "length", true);
        List<String> slow = warnings();
        assertEquals(1, slow.size());
        assertTrue(slow.get(0).startsWith("AI_REQUEST_SLOW kind=TEXT ms=9000 averageMs="), slow.get(0));
        // Vision has its own average: none yet, so no warning.
        AiRequestLog.done(AiRequestLog.Kind.VISION, 60000, 1, 1, "stop", true);
        assertEquals(1, warnings().size());
    }

    @Test
    void failedRequestsDoNotCountTowardTheAverages() {
        AiRequestLog.done(AiRequestLog.Kind.TEXT, 50000, 0, 0, "TIMEOUT", false);
        assertEquals(OptionalLong.empty(), AiRequestLog.averageMillis(AiRequestLog.Kind.TEXT, Duration.ofMinutes(2)));
    }

    @Test
    void theWindowAverageForgetsOldAnswers() {
        AiRequestLog.done(AiRequestLog.Kind.TEXT, 1000, 1, 1, "stop", true);
        clock.add(Duration.ofMinutes(3));
        AiRequestLog.done(AiRequestLog.Kind.TEXT, 3000, 1, 1, "stop", true);
        assertEquals(OptionalLong.of(3000), AiRequestLog.averageMillis(AiRequestLog.Kind.TEXT, Duration.ofMinutes(2)));
        assertEquals(OptionalLong.of(2000), AiRequestLog.averageMillis(AiRequestLog.Kind.TEXT, Duration.ofMinutes(5)));
    }

    @Test
    void inFlightCountsStartedRequestsNeverBelowZero() {
        AiRequestLog.started();
        AiRequestLog.started();
        assertEquals(2, AiRequestLog.inFlight());
        AiRequestLog.ended();
        AiRequestLog.ended();
        AiRequestLog.ended();
        assertEquals(0, AiRequestLog.inFlight());
    }

    private List<String> warnings() {
        return lines.list.stream().filter(e -> e.getLevel() == Level.WARN).map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void add(Duration d) {
            now = now.plus(d);
        }

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
