package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0142 (owner Q6): which storage refusals are an outage, its code, and its probe. */
class StorageOutageTest {

    private static TechnicalDependencyException refusal(TechnicalDependency dependency, TechnicalFailureCode code, boolean retryable) {
        return new TechnicalDependencyException(dependency, code, retryable, "refused");
    }

    @Test
    void onlyAStorageRefusalThatCanPassIsAnOutage() {
        assertTrue(StorageOutage.outageKind(refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_IO, true)));
        assertTrue(StorageOutage.outageKind(new RuntimeException(
                refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_IO, true))), "also wrapped");
        assertTrue(StorageOutage.outageKind(refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_NODES_SETTLING, true)));
        assertFalse(StorageOutage.outageKind(refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_IO, false)),
                "a wrong setting fails as before");
        assertFalse(StorageOutage.outageKind(refusal(TechnicalDependency.AI, TechnicalFailureCode.AI_UNAVAILABLE, true)));
        assertFalse(StorageOutage.outageKind(new IllegalStateException("x")));
        assertEquals("LV-SYS-016", StorageOutage.codeOf(refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_NODES_SETTLING, true)));
        assertEquals("LV-SYS-002", StorageOutage.codeOf(refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_IO, true)));
    }

    @Test
    void theOutageLastsUntilAProbeFindsTheStorageUsableAtMostOncePerInterval() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-30T12:00:00Z"));
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        AtomicBoolean usable = new AtomicBoolean(false);
        AtomicInteger asked = new AtomicInteger();
        TenantId tenant = TenantId.generate();
        StorageOutage outage = new StorageOutage(t -> {
            asked.incrementAndGet();
            assertEquals(tenant, t, "the probe asks for the entity whose work hit the outage");
            return usable.get();
        }, clock, Duration.ofSeconds(30));
        assertFalse(outage.paused());
        assertNull(outage.code());

        assertTrue(outage.confirms(tenant, refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_IO, true)));
        assertEquals(Instant.parse("2026-11-30T12:00:00Z"), outage.pausedSince().orElseThrow());
        assertEquals("LV-SYS-002", outage.code());
        outage.probe();
        assertEquals(0, asked.get(), "not before the interval");
        now.set(now.get().plusSeconds(30));
        outage.probe();
        assertEquals(1, asked.get());
        assertTrue(outage.paused(), "still unusable");

        usable.set(true);
        outage.probe();
        assertEquals(1, asked.get(), "at most once per interval");
        now.set(now.get().plusSeconds(30));
        outage.probe();
        assertFalse(outage.paused(), "back");
        assertNull(outage.code());
    }

    @Test
    void neverMeansNoOutage() {
        StorageOutage never = StorageOutage.never();
        assertFalse(never.confirms(TenantId.generate(), refusal(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_IO, true)));
        assertFalse(never.paused());
    }
}
