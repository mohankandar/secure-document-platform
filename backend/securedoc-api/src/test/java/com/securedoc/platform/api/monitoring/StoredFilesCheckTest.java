package com.securedoc.platform.api.monitoring;

import com.documentplatform.monitoring.CheckState;
import com.documentplatform.monitoring.Verdict;
import com.securedoc.platform.api.platform.RunOnce;
import com.securedoc.platform.infrastructure.storage.StoredFilesAudit;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StoredFilesCheckTest {
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-20T09:00:00Z"));
    private final Clock clock = new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    };

    @Test
    void beforeTheFirstComparisonNothingIsReported() throws Exception {
        assertEquals(CheckState.WORKING, state(new StoredFilesCheck(mock(StoredFilesAudit.class), RunOnce.everyServer(), clock).check()));
    }

    @Test
    void missingFilesAreAProblemWithLvSys012AndCountsOnly() throws Exception {
        StoredFilesAudit audit = mock(StoredFilesAudit.class);
        when(audit.run()).thenReturn(new StoredFilesAudit.Result(10, 2, 1, 0));
        StoredFilesCheck check = new StoredFilesCheck(audit, RunOnce.everyServer(), clock);

        check.compare();
        Verdict verdict = check.check();

        assertEquals(CheckState.HAVING_PROBLEMS, state(verdict));
        assertEquals("LV-SYS-012", verdict.code().code());
        assertEquals("2", verdict.details().get("missing"));
        assertEquals("10", verdict.details().get("checked"));
        assertEquals("1", verdict.details().get("erasedAgain"));
    }

    @Test
    void noneMissingIsWorkingEvenWhenErasedFilesWereErasedAgain() throws Exception {
        StoredFilesAudit audit = mock(StoredFilesAudit.class);
        when(audit.run()).thenReturn(new StoredFilesAudit.Result(10, 0, 3, 0));
        StoredFilesCheck check = new StoredFilesCheck(audit, RunOnce.everyServer(), clock);

        check.compare();

        assertEquals(CheckState.WORKING, state(check.check()));
    }

    @Test
    void comparedOnceADayAndAFailedComparisonIsTriedAgainAtTheNextTick() {
        StoredFilesAudit audit = mock(StoredFilesAudit.class);
        when(audit.run()).thenThrow(new IllegalStateException("database gone")).thenReturn(new StoredFilesAudit.Result(1, 0, 0, 0));
        StoredFilesCheck check = new StoredFilesCheck(audit, RunOnce.everyServer(), clock);

        check.compare();                      // fails
        now.set(now.get().plus(Duration.ofMinutes(10)));
        check.compare();                      // tried again, works
        now.set(now.get().plus(Duration.ofHours(23)));
        check.compare();                      // not a day yet
        verify(audit, times(2)).run();
        now.set(now.get().plus(Duration.ofHours(1)));
        check.compare();
        verify(audit, times(3)).run();
    }

    private static CheckState state(Verdict verdict) {
        return verdict.state();
    }
}
