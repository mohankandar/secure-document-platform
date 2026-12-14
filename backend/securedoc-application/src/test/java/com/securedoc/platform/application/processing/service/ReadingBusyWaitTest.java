package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.identity.PackageId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0297: the waits for a busy reading service, counted in the job's own last detail. */
class ReadingBusyWaitTest {

    /** A FIND job as the queue makes it, with the given last detail (every other field as {@code ready} sets it). */
    private static PipelineJob jobWith(String lastDetail) {
        PipelineJob ready = PipelineJob.ready(TenantId.generate(), PipelineStage.FIND, PackageId.of(UUID.randomUUID()),
                DocumentId.of(UUID.randomUUID()), null, null, 1, Instant.now());
        var components = PipelineJob.class.getRecordComponents();
        Object[] values = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        try {
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                values[i] = components[i].getName().equals("lastDetail") ? lastDetail : components[i].getAccessor().invoke(ready);
            }
            return PipelineJob.class.getDeclaredConstructor(types).newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private final ReadingBusyWait waits = ReadingBusyWait.of(true, ReadingBusyWait.DEFAULT_DELAYS);

    @Test
    void theDefaultWaitsGrowAndLastAboutFifteenAndAHalfMinutes() {
        assertEquals(List.of(Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofSeconds(120), Duration.ofSeconds(240),
                Duration.ofSeconds(480)), waits.delays());
        assertEquals(930, waits.delays().stream().mapToLong(Duration::toSeconds).sum());
        assertEquals("enabled=true delays=30s,60s,120s,240s,480s", waits.describe());
    }

    @Test
    void eachWaitIsCountedInTheJobsDetailAndTheLastOneEndsTheWaiting() {
        assertEquals(Duration.ofSeconds(30), waits.next(jobWith(null)).orElseThrow());
        assertEquals(Duration.ofSeconds(30), waits.next(jobWith("STEP_FAILED")).orElseThrow(), "another detail: none so far");
        assertEquals(Duration.ofSeconds(120), waits.next(jobWith(waits.detail(2))).orElseThrow());
        assertEquals("WAITING_FOR_BUSY_READING wait=5 of=5", waits.detail(5));
        assertTrue(waits.next(jobWith(waits.detail(5))).isEmpty(), "every wait done: the document fails");
        assertEquals(0, ReadingBusyWait.waitsSoFar(jobWith("WAITING_FOR_BUSY_READING wait=x of=5")), "never trusts a bad detail");
    }

    @Test
    void switchedOffNothingWaits() {
        ReadingBusyWait off = ReadingBusyWait.of(false, "nonsense");
        assertFalse(off.enabled());
        assertTrue(off.next(jobWith(null)).isEmpty());
        assertEquals("enabled=false", off.describe());
    }

    @Test
    void aWrongSettingIsRefused() {
        for (String wrong : new String[] {"", " ", "30", "30x", "-5s", "0s", "2h", "30s,,60s", "61m"}) {
            assertThrows(IllegalArgumentException.class, () -> ReadingBusyWait.of(true, wrong), wrong);
        }
        assertEquals(List.of(Duration.ofSeconds(45), Duration.ofMinutes(2)), ReadingBusyWait.of(true, " 45s , 2M ").delays());
    }

    @Test
    void afterTheLastWaitTheFailureIsToldApartAsTooBusy() {
        var gaveUp = ReadingBusyWait.gaveUp(new RuntimeException("not read"));
        assertEquals(TechnicalFailureCode.READING_SERVICE_BUSY, gaveUp.failureCode());
        assertFalse(ReadingOutage.outageKind(gaveUp), "never taken for an outage again");
        assertEquals("LV-PRC-012", LvErrorCodes.forPlatformFailure(gaveUp).code());
    }
}
