package com.securedoc.platform.api.processing;

import com.securedoc.platform.application.pipeline.PipelineMode;
import com.securedoc.platform.application.pipeline.StagedProcessingSettings;
import com.securedoc.platform.application.processing.service.StagedProcessingService;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task 0336 fix (proof round 20261212-203101): with the capacity on, as in the app, the clerk's fixed workers never ask
 * it (it has no number for them and threw there), claim and run the clerk's job, and a failing Bulk turn of a driven
 * stage leaves its worker alive.
 */
class ClerkWorkersWithCapacityTest {

    private final StagedProcessingService service = mock(StagedProcessingService.class);
    private final ProcessingCapacity capacity = mock(ProcessingCapacity.class);

    @Test
    void theClerksJobIsClaimedAndRunWhileTheCapacityThrowsForTheClerk() throws Exception {
        when(service.settings()).thenReturn(StagedProcessingSettings.defaults(PipelineMode.STAGED));
        when(service.clerkOn()).thenReturn(true);
        when(capacity.bulkTurn(any())).thenThrow(new NullPointerException("no number for this stage"));
        PipelineJob job = PipelineJob.ready(TenantId.generate(), PipelineStage.CLERK, PackageId.generate(),
                DocumentId.generate(), null, null, 1, Instant.now());
        AtomicInteger handed = new AtomicInteger();
        when(service.claimNext(eq(PipelineStage.CLERK), anyString()))
                .thenAnswer(i -> handed.getAndIncrement() == 0 ? Optional.of(job) : Optional.empty());
        CountDownLatch ran = new CountDownLatch(1);
        doAnswer(i -> {
            ran.countDown();
            return null;
        }).when(service).run(job);

        StageJobWorkers workers = new StageJobWorkers(service, "node", capacity, 2);
        workers.start();
        try {
            assertTrue(ran.await(20, TimeUnit.SECONDS), "the clerk's job was run");
        } finally {
            workers.stop();
        }
        verify(capacity, never()).bulkTurn(PipelineStage.CLERK);
        verify(service, never()).claimNext(eq(PipelineStage.CLERK), anyString(), any());
    }

    @Test
    void withTheClerkOffAnOpenClerkJobIsStillTakenSoTheGateNeverWaitsForever() throws Exception {
        // C's review 13 Dec, item 1: a CLERK job queued while the clerk was on (or by a server with it on) is run here
        // too; the service finishes it CLERK_OFF.
        when(service.settings()).thenReturn(StagedProcessingSettings.defaults(PipelineMode.STAGED));
        when(service.clerkOn()).thenReturn(false);
        PipelineJob job = PipelineJob.ready(TenantId.generate(), PipelineStage.CLERK, PackageId.generate(),
                DocumentId.generate(), null, null, 1, Instant.now());
        AtomicInteger handed = new AtomicInteger();
        when(service.claimNext(eq(PipelineStage.CLERK), anyString()))
                .thenAnswer(i -> handed.getAndIncrement() == 0 ? Optional.of(job) : Optional.empty());
        CountDownLatch ran = new CountDownLatch(1);
        doAnswer(i -> {
            ran.countDown();
            return null;
        }).when(service).run(job);

        StageJobWorkers workers = new StageJobWorkers(service, "node", capacity, 2);
        workers.start();
        try {
            assertTrue(ran.await(20, TimeUnit.SECONDS), "the open clerk job was run with the clerk off");
        } finally {
            workers.stop();
        }
    }

    @Test
    void theClerksWorkersAreInTheWorkerCountsOnOrOff() {
        // C's review 13 Dec, item 3 (the 0345 merge): the clerk's fixed pool is counted, so LV-SYS-018 reports a dead
        // clerk worker as any stage's: 2 with the clerk on, 1 with it off.
        when(service.settings()).thenReturn(StagedProcessingSettings.defaults(PipelineMode.STAGED));
        when(service.claimNext(any(PipelineStage.class), anyString())).thenReturn(Optional.empty());
        for (boolean on : new boolean[] {true, false}) {
            when(service.clerkOn()).thenReturn(on);
            StageJobWorkers workers = new StageJobWorkers(service, "node", null, 2);
            workers.start();
            try {
                StageWorkCount clerk = workers.workerCounts().get(PipelineStage.CLERK);
                org.junit.jupiter.api.Assertions.assertNotNull(clerk, "the clerk's pool is counted (clerk on=" + on + ")");
                org.junit.jupiter.api.Assertions.assertEquals(on ? 2 : 1, clerk.set());
            } finally {
                workers.stop();
            }
        }
    }

    @Test
    void aFailingBulkTurnIsLoggedAndTheWorkerLooksAgain() throws Exception {
        when(service.settings()).thenReturn(StagedProcessingSettings.defaults(PipelineMode.STAGED));
        when(service.clerkOn()).thenReturn(false);
        AtomicInteger turns = new AtomicInteger();
        CountDownLatch again = new CountDownLatch(3);
        when(capacity.bulkTurn(PipelineStage.TEXT)).thenAnswer(i -> {
            turns.incrementAndGet();
            again.countDown();
            throw new NullPointerException("no number");
        });
        doAnswer(i -> {
            ElasticWorkers pool = i.getArgument(1);
            if (i.getArgument(0) == PipelineStage.TEXT) pool.set(1);
            return null;
        }).when(capacity).drive(any(), any());

        StageJobWorkers workers = new StageJobWorkers(service, "node", capacity, 2);
        workers.start();
        try {
            assertTrue(again.await(30, TimeUnit.SECONDS), "the worker looked again after the failure: " + turns.get());
        } finally {
            workers.stop();
        }
        verify(capacity, atLeastOnce()).bulkTurn(PipelineStage.TEXT);
        verify(service, never()).claimNext(eq(PipelineStage.TEXT), anyString(), any(Set.class));
    }
}
