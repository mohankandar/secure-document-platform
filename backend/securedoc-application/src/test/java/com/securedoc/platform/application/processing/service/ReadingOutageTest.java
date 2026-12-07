package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0270: a reading service outage is told from one page's failure by the service's own check; restart is asked. */
class ReadingOutageTest {

    private final AtomicBoolean down = new AtomicBoolean();
    private final AtomicInteger asked = new AtomicInteger();
    private final AtomicInteger restarts = new AtomicInteger();
    private final AtomicInteger backs = new AtomicInteger();
    private Instant now = Instant.parse("2026-12-06T23:50:00Z");
    private final ReadingOutage outage = new ReadingOutage(() -> {
        asked.incrementAndGet();
        return down.get();
    }, new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }, Duration.ofSeconds(15)).withRestart(new ReadingOutage.Restart() {
        @Override public void whileDown() { restarts.incrementAndGet(); }
        @Override public void back() { backs.incrementAndGet(); }
    });

    @Test
    void onlyAPageTheReadingServiceDidNotReadIsTheOutagesKind() {
        assertTrue(ReadingOutage.outageKind(new RuntimeException(new TechnicalDependencyException(TechnicalDependency.OCR,
                TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, false, "x"))), "wrapped too");
        assertFalse(ReadingOutage.outageKind(new TechnicalDependencyException(TechnicalDependency.OCR,
                TechnicalFailureCode.OCR_UNAVAILABLE, true, "x")), "the command missing is not the service's outage");
        assertFalse(ReadingOutage.outageKind(new TechnicalDependencyException(TechnicalDependency.AI,
                TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, false, "x")));
        assertFalse(ReadingOutage.outageKind(new IllegalStateException("x")));
        assertFalse(ReadingOutage.outageKind(null));
    }

    @Test
    void theServiceAnswering_meansThePageIsThisDocumentsFailure_nothingWaits() {
        assertFalse(outage.confirms());
        assertFalse(outage.paused());
        assertEquals(0, restarts.get(), "no restart while it answers");
    }

    @Test
    void down_theOutageStarts_restartIsAsked_probesAtMostOncePerInterval_andItEndsWhenBack() {
        down.set(true);
        assertTrue(outage.confirms());
        assertEquals(Instant.parse("2026-12-06T23:50:00Z"), outage.pausedSince().orElseThrow());
        assertEquals(1, restarts.get());
        assertTrue(outage.confirms(), "goes on");
        assertEquals(1, asked.get(), "not asked again while it lasts");

        now = now.plusSeconds(5);
        outage.probe();
        assertEquals(1, asked.get(), "too soon");
        now = now.plusSeconds(15);
        outage.probe();
        assertEquals(2, asked.get());
        assertEquals(2, restarts.get(), "asked again while down");
        assertTrue(outage.paused());

        down.set(false);
        now = now.plusSeconds(15);
        outage.probe();
        assertFalse(outage.paused());
        assertEquals(1, backs.get());
        assertEquals(2, restarts.get());
    }

    @Test
    void aRestartThatThrows_neverStopsTheWait() {
        ReadingOutage failing = new ReadingOutage(() -> true, Clock.systemUTC(), Duration.ofSeconds(1))
                .withRestart(() -> {
                    throw new IllegalStateException("no");
                });
        assertTrue(failing.confirms());
        assertTrue(failing.paused());
    }

    @Test
    void neverWaits() {
        assertFalse(ReadingOutage.never().confirms());
        assertThrows(IllegalArgumentException.class, () -> new ReadingOutage(() -> true, Clock.systemUTC(), Duration.ZERO));
    }
}
