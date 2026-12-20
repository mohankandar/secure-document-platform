package com.securedoc.platform.api.processing;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.pipeline.PipelineMode;
import com.securedoc.platform.application.pipeline.StagedProcessingSettings;
import com.securedoc.platform.application.processing.service.StagedProcessingService;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * P1-B scale must 1: a step stuck in a live thread (a page render that never ends) used to keep its claim renewed for
 * ever, so its case never finished and never reached IT. Past the maximum run time the claim is no longer renewed (it
 * runs out; the sweep counts an attempt and, at the last one, sends the job to IT with LV-PRC-008) and the worker is
 * interrupted, with one line for IT.
 */
class StageJobRunTimeLimitTest {

    private Logger logger;
    private ListAppender<ILoggingEvent> logs;
    private StageJobWorkers workers;

    @BeforeEach
    void capture() {
        logger = (Logger) LoggerFactory.getLogger(StageJobWorkers.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void release() {
        if (workers != null) workers.stop();
        logger.detachAppender(logs);
    }

    @Test
    void aStepPastItsMaximumRunTimeIsNoLongerRenewedAndItsWorkerIsInterrupted() throws Exception {
        StagedProcessingService service = service();
        AtomicInteger renewals = new AtomicInteger();
        when(service.renew(any())).thenAnswer(call -> { renewals.incrementAndGet(); return true; });
        AtomicBoolean interrupted = new AtomicBoolean();
        doAnswer(call -> {
            try {
                Thread.sleep(20_000); // a render that does not end by itself
            } catch (InterruptedException stopped) {
                interrupted.set(true);
            }
            return null;
        }).when(service).run(any());
        workers = start(service, Duration.ofMillis(2500));

        long t0 = System.nanoTime();
        workers.runWithRenewal(job());
        long tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

        assertTrue(interrupted.get(), "the stuck step is interrupted");
        assertTrue(tookMs < 10_000, "it is given up at the limit, not when it ends: " + tookMs + " ms");
        int atLimit = renewals.get();
        assertTrue(atLimit >= 1 && atLimit <= 3, "renewed only while under the limit: " + atLimit);
        Thread.sleep(2500);
        assertEquals(atLimit, renewals.get(), "never renewed after it");
        assertFalse(Thread.currentThread().isInterrupted(), "the worker's next job starts clean");
        assertEquals(1, logs.list.stream().filter(e -> e.getFormattedMessage()
                .startsWith("PIPELINE_JOB_RUN_TIME_EXCEEDED")).count());
        assertTrue(logs.list.stream().anyMatch(e -> e.getFormattedMessage().contains("lvCode=LV-PRC-008")));
    }

    @Test
    void aStepUnderTheLimitIsRenewedAndNeverInterrupted() throws Exception {
        StagedProcessingService service = service();
        AtomicInteger renewals = new AtomicInteger();
        when(service.renew(any())).thenAnswer(call -> { renewals.incrementAndGet(); return true; });
        CountDownLatch ran = new CountDownLatch(1);
        doAnswer(call -> {
            Thread.sleep(2500);
            ran.countDown();
            return null;
        }).when(service).run(any());
        workers = start(service, Duration.ofMinutes(60));

        workers.runWithRenewal(job());

        assertEquals(0, ran.getCount(), "the step ran to its end");
        assertTrue(renewals.get() >= 2, "renewed every second: " + renewals.get());
        assertTrue(logs.list.stream().noneMatch(e -> e.getFormattedMessage().startsWith("PIPELINE_JOB_RUN_TIME_EXCEEDED")));
    }

    @Test
    void aMaximumRunTimeOfZeroIsRefusedAtStart() {
        StageJobWorkers refused = new StageJobWorkers(service(), "test");
        assertThrows(IllegalArgumentException.class, () -> refused.maxRunTime(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> refused.maxRunTime(Duration.ofMinutes(-1)));
        assertEquals(Duration.ofMinutes(60), StageJobWorkers.DEFAULT_MAX_RUN_TIME);
    }

    private static StagedProcessingService service() {
        StagedProcessingService service = mock(StagedProcessingService.class);
        // A 3 s lease is renewed every second; the pools find no job (the mock claims nothing).
        when(service.settings()).thenReturn(new StagedProcessingSettings(PipelineMode.STAGED, Duration.ofSeconds(3), 3,
                1, 1, 1, Duration.ofHours(1), 1));
        return service;
    }

    private static StageJobWorkers start(StagedProcessingService service, Duration limit) {
        StageJobWorkers workers = new StageJobWorkers(service, "test");
        workers.maxRunTime(limit);
        workers.start();
        return workers;
    }

    private static PipelineJob job() {
        PipelineJob job = mock(PipelineJob.class);
        return job;
    }
}
