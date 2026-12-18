package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.routing.DerivedDelivery;
import com.securedoc.platform.domain.routing.DerivedDeliveryStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.securedoc.platform.application.pipeline.ExportJobFixture.minutes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task 0357 (leak playbook GAP 1c): the hold (Final approval required, this cycle not approved) is asked again by the
 * export job just before it sends, so a job queued or waiting to retry when the hold came on sends nothing.
 */
class FinalApprovalHoldTest {

    private static void holdOn(ExportJobFixture f, DocumentPackage pkg) {
        when(f.lifecycle.requiresFinalApproval(pkg.id(), f.tenant)).thenReturn(true);
    }

    private static void holdOff(ExportJobFixture f, DocumentPackage pkg) {
        when(f.lifecycle.requiresFinalApproval(pkg.id(), f.tenant)).thenReturn(false);
    }

    @Test
    void aQueuedExportSendsNothingWhileTheHoldIsOnAndTheCaseWaitsForApproval() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        holdOn(f, pkg);

        assertEquals(1, f.drain());
        assertEquals(0, f.drain(), "the held job is not taken again");

        assertTrue(f.destination.deliveredInOrder.isEmpty(), "0 exports left");
        PipelineJob job = f.jobOf(pkg);
        assertEquals(PipelineJobStatus.PAUSED, job.status());
        assertEquals(ExportJobService.HELD_FOR_FINAL_APPROVAL, job.lastDetail());
        assertEquals(0, job.attempts(), "a hold uses no attempt");
        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, pkg.status());
        verify(f.audit, times(1)).recordSuccess(eq(f.tenant), any(), eq(AuditAction.PACKAGE_FINAL_APPROVAL_REQUIRED),
                anyString(), anyString(), eq(pkg.id()), any(), contains("export job held"));
        verify(f.lifecycle, never()).recordSuccessfulExport(any(), any(), anyInt(), anyString(), any(), any());
    }

    @Test
    void anExportWaitingToRetrySendsNothingWhenItComesDueWithTheHoldOn() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        // The destination answers its check, so the failure is the case's: it waits on its own schedule.
        f.destination.failWith = LvErrorCode.DLV_001;
        f.step("w");
        assertEquals(PipelineJobStatus.WAITING_RETRY, f.jobOf(pkg).status());

        f.destination.up();
        holdOn(f, pkg);
        f.clock.advance(minutes(60));
        f.drain();

        assertTrue(f.destination.deliveredInOrder.isEmpty(), "0 exports left");
        assertEquals(PipelineJobStatus.PAUSED, f.jobOf(pkg).status());
        assertEquals(1, f.jobOf(pkg).attempts(), "the failed try is kept, the hold adds none");
        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, pkg.status());
    }

    @Test
    void afterApprovalTheHeldJobIsReleasedAndTheCaseGoesOutExactlyOnce() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        holdOn(f, pkg);
        f.drain();
        UUID held = f.jobOf(pkg).id();

        // What final approval does: approve the cycle, back to processing, queue the cycle's export again.
        holdOff(f, pkg);
        pkg.resumeAfterFinalApproval();
        f.queue.queueCaseExport(f.tenant, pkg.id(), 1, CorrelationId.generate());

        assertEquals(1, f.jobs.all().size(), "the held job is released, none added");
        assertEquals(held, f.jobOf(pkg).id());
        assertEquals(PipelineJobStatus.READY, f.jobOf(pkg).status());
        verify(f.audit).recordSuccess(eq(f.tenant), any(), eq(AuditAction.EXPORT_JOB_STATUS_CHANGED), anyString(),
                anyString(), eq(pkg.id()), any(), contains("detail=RELEASED_AFTER_FINAL_APPROVAL"));

        assertEquals(1, f.drain());
        f.queue.queueCaseExport(f.tenant, pkg.id(), 1, CorrelationId.generate());
        assertEquals(0, f.drain(), "queued again after it went out: nothing more");

        assertEquals(List.of(pkg.id()), f.destination.deliveredInOrder, "delivered once (R14)");
        assertEquals(PipelineJobStatus.DONE, f.jobOf(pkg).status());
        assertEquals(PackageStatus.COMPLETED, pkg.status());
    }

    @Test
    void aSendAlreadyPastTheCheckFinishesAndIsMarkedSentDuringHold() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        // Off when the job checks, on by the time the send ends.
        when(f.lifecycle.requiresFinalApproval(pkg.id(), f.tenant)).thenReturn(false, true);

        f.drain();

        assertEquals(List.of(pkg.id()), f.destination.deliveredInOrder, "a send under way is not called back");
        PipelineJob job = f.jobOf(pkg);
        assertEquals(PipelineJobStatus.DONE, job.status());
        assertEquals(ExportJobService.SENT_DURING_HOLD, job.lastDetail(), "listed: what went out during the hold");
        verify(f.audit).recordSuccess(eq(f.tenant), any(), eq(AuditAction.EXPORT_JOB_STATUS_CHANGED), anyString(),
                anyString(), eq(pkg.id()), any(), contains("detail=SENT_DURING_HOLD"));
    }

    @Test
    void withTheHoldOffNothingChanges() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        holdOff(f, pkg);

        f.drain();

        assertEquals(List.of(pkg.id()), f.destination.deliveredInOrder);
        assertEquals(PipelineJobStatus.DONE, f.jobOf(pkg).status());
        assertEquals(null, f.jobOf(pkg).lastDetail());
        assertEquals(PackageStatus.COMPLETED, pkg.status());
    }

    @Test
    void aSplitOfACaseAlreadyOutIsNotHeldByTheCasesApproval() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        f.drain();
        UUID splitId = UUID.randomUUID();
        DerivedDelivery split = mock(DerivedDelivery.class);
        when(split.id()).thenReturn(splitId);
        when(split.status()).thenReturn(DerivedDeliveryStatus.PENDING);
        when(f.derived.get(f.tenant, splitId)).thenReturn(split);
        f.queue.queueSplitExport(f.tenant, pkg.id(), null, splitId, f.addDestination(true), 1,
                CorrelationId.generate());
        // The approval is cleared when the case goes out, so with approval required it reads "not approved" now.
        holdOn(f, pkg);

        f.drain();

        verify(f.derived, times(1)).autoSend(eq(f.tenant), eq(splitId), any());
        PipelineJob job = f.jobs.all().stream().filter(j -> j.stage() == PipelineStage.SPLIT_EXPORT).findFirst()
                .orElseThrow();
        assertEquals(PipelineJobStatus.DONE, job.status());
        assertEquals(null, job.lastDetail());
    }
}
