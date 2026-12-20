package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.domain.vision.VisionPageResult;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0116: an AI server outage (kind A) is told from a document's own failure by the servers' own check. */
class AiServerOutageTest {

    private final AtomicBoolean down = new AtomicBoolean();
    private final AtomicInteger asked = new AtomicInteger();
    private Instant now = Instant.parse("2026-11-28T21:40:00Z");
    private final AiServerOutage outage = new AiServerOutage(() -> {
        asked.incrementAndGet();
        return down.get();
    }, new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }, Duration.ofMinutes(1));

    @Test
    void onlyAnOutageKindOfFailureCanBeAnOutage() {
        for (TechnicalFailureCode code : new TechnicalFailureCode[]{TechnicalFailureCode.AI_UNAVAILABLE,
                TechnicalFailureCode.AI_TIMEOUT, TechnicalFailureCode.AI_RATE_LIMITED}) {
            assertTrue(AiServerOutage.outageKind(new RuntimeException(
                    new TechnicalDependencyException(TechnicalDependency.AI, code, true, "x"))), code.name());
        }
        assertFalse(AiServerOutage.outageKind(new TechnicalDependencyException(TechnicalDependency.AI,
                TechnicalFailureCode.AI_INVALID_RESPONSE, false, "an answer that can't be used is this page's")));
        assertFalse(AiServerOutage.outageKind(new TechnicalDependencyException(TechnicalDependency.OCR,
                TechnicalFailureCode.AI_TIMEOUT, true, "another dependency")));
        assertFalse(AiServerOutage.outageKind(new IllegalStateException("our defect")));
        assertTrue(AiServerOutage.outageKind(VisionPageResult.notRead(1, "LV-AI-001", "NOT_AVAILABLE")));
        assertFalse(AiServerOutage.outageKind(VisionPageResult.notRead(1, "LV-AI-005", "ANSWER_NOT_READABLE")));
        assertFalse(AiServerOutage.outageKind((VisionPageResult) null));
    }

    /**
     * P1-B scale must 2: an expired or refused AI key (401 or 403, AI_REJECTED; a vision page LV-AI-004) used to fail
     * every case in flight one by one. It is now asked about as an outage is: the servers' own check sends the same key
     * to the list of models, so a refused key finds them down and the work waits with one alert; when the check passes
     * (the refusal was this document's request, a 400), the failure stays the document's, as before.
     */
    @Test
    void aRefusedKeyPausesTheWorkInsteadOfFailingCaseAfterCase() {
        TechnicalDependencyException refused = new TechnicalDependencyException(TechnicalDependency.AI,
                TechnicalFailureCode.AI_REJECTED, false, "AI server rejected the request");
        assertTrue(AiServerOutage.outageKind(refused));
        assertTrue(AiServerOutage.outageKind(VisionPageResult.notRead(1, "LV-AI-004", "HTTP_401")));

        down.set(true); // the check, sent with the same key, is refused too
        assertTrue(outage.confirms(), "the work waits");
        assertTrue(outage.paused());
        assertTrue(outage.confirms(), "and every later refusal joins the same outage");
        assertEquals(1, asked.get(), "one outage, one check");
    }

    @Test
    void aRequestRefusedWhileTheKeyWorksStaysTheDocumentsFailure() {
        assertTrue(AiServerOutage.outageKind(new TechnicalDependencyException(TechnicalDependency.AI,
                TechnicalFailureCode.AI_REJECTED, false, "HTTP 400 for this request")));
        assertFalse(outage.confirms(), "the check passes: the refusal was this document's request");
        assertFalse(outage.paused());
    }

    @Test
    void withTheServersWorkingTheFailureIsTheDocumentsAndNothingWaits() {
        assertFalse(outage.confirms());
        assertFalse(outage.paused());
    }

    @Test
    void theServersDownStartOneOutageWhichEndsWhenAProbeFindsThemBack() {
        down.set(true);
        assertTrue(outage.confirms());
        assertEquals(now, outage.pausedSince().orElseThrow());
        int checks = asked.get();
        assertTrue(outage.confirms(), "the outage goes on: not asked again for each failure");
        assertEquals(checks, asked.get());

        outage.probe();
        assertEquals(checks, asked.get(), "at most once per probe interval");
        now = now.plusSeconds(61);
        outage.probe();
        assertTrue(outage.paused(), "still down");
        down.set(false);
        now = now.plusSeconds(61);
        outage.probe();
        assertFalse(outage.paused(), "back: everything goes on by itself");
        assertFalse(outage.confirms(), "a later failure is a document's again");
    }

    @Test
    void neverWaitsWhereNoServerIsChecked() {
        AiServerOutage never = AiServerOutage.never();
        assertFalse(never.confirms());
        never.probe();
        assertFalse(never.paused());
    }
}
