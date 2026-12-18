package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.export.service.SplitStoreExportService;
import com.securedoc.platform.application.lifecycle.command.ApproveFinalDeliveryCommand;
import com.securedoc.platform.application.lifecycle.service.FinalDeliveryApprovalService;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.routing.DerivedDelivery;
import com.securedoc.platform.domain.routing.DerivedDeliveryStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A Platform Operations delivery hold stops the case's export (as final approval
 * does) and also its split exports, which go to IT with LV-DLV-018; its approver can't release it.
 */
class DeliveryHoldExportTest {

    private static void held(ExportJobFixture f, DocumentPackage pkg, boolean on) {
        when(f.lifecycle.heldByOperations(pkg.id(), f.tenant)).thenReturn(on);
        when(f.lifecycle.requiresFinalApproval(pkg.id(), f.tenant)).thenReturn(on);
    }

    private static UUID queuedSplit(ExportJobFixture f, DocumentPackage pkg) {
        UUID splitId = UUID.randomUUID();
        DerivedDelivery split = mock(DerivedDelivery.class);
        when(split.id()).thenReturn(splitId);
        when(split.status()).thenReturn(DerivedDeliveryStatus.PENDING);
        when(f.derived.get(f.tenant, splitId)).thenReturn(split);
        f.queue.queueSplitExport(f.tenant, pkg.id(), null, splitId, f.addDestination(true), 1, CorrelationId.generate());
        return splitId;
    }

    private static PipelineJob only(ExportJobFixture f, PipelineStage stage) {
        return f.jobs.all().stream().filter(j -> j.stage() == stage).findFirst().orElseThrow();
    }

    @Test
    void theCasesOwnExportIsHeldAsByFinalApproval() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        held(f, pkg, true);

        f.drain();

        assertTrue(f.destination.deliveredInOrder.isEmpty());
        assertEquals(PipelineJobStatus.PAUSED, f.jobOf(pkg).status());
        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, pkg.status());
    }

    @Test
    void aRoutedDocumentIsHeldAtItAndSentOnceByItsRetryAfterTheHoldIsLifted() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        f.drain();
        UUID splitId = queuedSplit(f, pkg);
        held(f, pkg, true);

        f.drain();

        verify(f.derived, never()).autoSend(any(), any(), any());
        PipelineJob job = only(f, PipelineStage.SPLIT_EXPORT);
        assertEquals(PipelineJobStatus.NEEDS_IT, job.status());
        assertEquals(LvErrorCode.DLV_018.code(), job.lastLvCode());
        assertEquals(ExportJobService.HELD_BY_OPERATIONS, job.lastDetail());

        // IT retries while it is still held: held again, nothing sent.
        f.service.itRetry(f.tenant, List.of(job.id()), false, ExportJobQueue.SYSTEM_ACTOR, CorrelationId.generate());
        f.drain();
        verify(f.derived, never()).autoSend(any(), any(), any());

        held(f, pkg, false);
        f.service.itRetry(f.tenant, List.of(job.id()), false, ExportJobQueue.SYSTEM_ACTOR, CorrelationId.generate());
        f.drain();
        verify(f.derived, times(1)).autoSend(eq(f.tenant), eq(splitId), any());
        assertEquals(PipelineJobStatus.DONE, only(f, PipelineStage.SPLIT_EXPORT).status());
    }

    @Test
    void aRoutedDocumentSentAsTheHoldCameOnIsMarkedSentDuringHold() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        f.drain();
        UUID splitId = queuedSplit(f, pkg);
        when(f.lifecycle.heldByOperations(pkg.id(), f.tenant)).thenReturn(false, true);

        f.drain();

        verify(f.derived, times(1)).autoSend(eq(f.tenant), eq(splitId), any());
        PipelineJob job = only(f, PipelineStage.SPLIT_EXPORT);
        assertEquals(PipelineJobStatus.DONE, job.status());
        assertEquals(ExportJobService.SENT_DURING_HOLD, job.lastDetail());
    }

    @Test
    void splitsToTheDocumentStoreAreHeldToo() {
        ExportJobFixture f = new ExportJobFixture();
        SplitStoreExportService store = mock(SplitStoreExportService.class);
        f.service.withSplitStoreExport(store);
        DocumentPackage pkg = f.caseReadyForExport();
        f.drain();
        f.queue.queueSplitStoreExport(f.tenant, pkg.id(), 1, CorrelationId.generate());
        held(f, pkg, true);

        f.drain();

        verify(store, never()).export(any(), any(), anyInt(), any());
        PipelineJob job = only(f, PipelineStage.SPLIT_STORE_EXPORT);
        assertEquals(PipelineJobStatus.NEEDS_IT, job.status());
        assertEquals(LvErrorCode.DLV_018.code(), job.lastLvCode());
    }

    @Test
    void aHoldThatCanNotBeReadHoldsTheSplit() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        f.drain();
        queuedSplit(f, pkg);
        when(f.lifecycle.heldByOperations(pkg.id(), f.tenant)).thenThrow(new IllegalStateException("down"));

        f.drain();

        verify(f.derived, never()).autoSend(any(), any(), any());
        assertEquals(PipelineJobStatus.NEEDS_IT, only(f, PipelineStage.SPLIT_EXPORT).status());
    }

    @Test
    void theApproverCanNotReleaseACaseTheHoldCovers() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        held(f, pkg, true);
        f.drain();
        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, pkg.status());
        PackageProcessingDispatcher dispatcher = mock(PackageProcessingDispatcher.class);
        FinalDeliveryApprovalService approval = new FinalDeliveryApprovalService(f.packageRepository, f.lifecycle,
                dispatcher, f.audit);

        ValidationException refused = assertThrows(ValidationException.class, () -> approval.execute(
                new ApproveFinalDeliveryCommand(pkg.id(), f.tenant, ActorId.generate(), CorrelationId.generate())));

        assertEquals(LvErrorCode.REV_002, refused.lvCode());
        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, pkg.status());
        verify(f.lifecycle, never()).grantFinalApproval(any(), any(), any());
        verifyNoInteractions(dispatcher);
    }

    @Test
    void aHoldSetWhileTheCaseIsGoingOutStopsTheDocumentsNotYetSentAndTheCaseWaitsForItsRelease() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport(3);
        java.util.concurrent.atomic.AtomicBoolean hold = new java.util.concurrent.atomic.AtomicBoolean();
        when(f.lifecycle.heldByOperations(pkg.id(), f.tenant)).thenAnswer(call -> hold.get());
        when(f.lifecycle.requiresFinalApproval(pkg.id(), f.tenant)).thenAnswer(call -> hold.get());
        List<Object> opened = new java.util.ArrayList<>();
        // The destination sends the documents one by one; the hold comes on once the first is out.
        f.destination.real = new com.securedoc.platform.application.port.out.DeliveryPort() {
            @Override
            public DeliveryDescriptor describe(com.securedoc.platform.domain.identity.TenantId tenantId) {
                return f.destination.describe(tenantId);
            }

            @Override
            public BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
                for (DeliveryItem item : batch.items()) {
                    item.contentSource().open();
                    opened.add(item.documentId());
                    hold.set(true);
                }
                return null;
            }
        };

        f.drain();

        assertEquals(1, opened.size(), "the documents not yet sent stay");
        assertTrue(f.destination.acceptedCalls.isEmpty());
        assertEquals(PipelineJobStatus.PAUSED, f.jobOf(pkg).status(), "no attempt used; the release sends the rest");
        assertEquals(PackageStatus.PENDING_FINAL_APPROVAL, pkg.status());
    }

    @Test
    void aFailureWithNoHoldIsJudgedAsBefore() {
        ExportJobFixture f = new ExportJobFixture();
        DocumentPackage pkg = f.caseReadyForExport();
        f.destination.failWith = LvErrorCode.DLV_004;

        f.drain();

        assertEquals(PipelineJobStatus.WAITING_FOR_YOU, f.jobOf(pkg).status());
        assertEquals(LvErrorCode.DLV_004.code(), f.jobOf(pkg).lastLvCode());
    }
}
