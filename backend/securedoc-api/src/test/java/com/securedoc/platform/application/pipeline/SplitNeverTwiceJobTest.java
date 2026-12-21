package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.routing.service.DerivedDeliveryService;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.routing.DerivedDelivery;
import com.securedoc.platform.domain.routing.DerivedDeliveryStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

/**
 * Task 0310 (R14): a SPLIT_EXPORT job never sends its routed document twice. A maybe (LV-DLV-017) goes to IT and stays
 * there; IT's retry is refused on it; a person's resend never acts on a split; a refused split goes to IT, not to
 * "Waiting for you"; Reconciled closes the job without sending.
 */
class SplitNeverTwiceJobTest {

    private static TechnicalDependencyException failure(LvErrorCode code, boolean retryable) {
        return new TechnicalDependencyException(TechnicalDependency.DELIVERY, TechnicalFailureCode.DELIVERY_IO,
                retryable, "made-up failure", null).withLvCode(code);
    }

    private static DerivedDelivery split(UUID id, DerivedDeliveryStatus status) {
        DerivedDelivery d = mock(DerivedDelivery.class);
        when(d.id()).thenReturn(id);
        when(d.status()).thenReturn(status);
        return d;
    }

    /** A case with one split job whose send fails with this code; the job has run once. */
    private static PipelineJob splitJobFailingWith(ExportJobFixture f, UUID deliveryId, LvErrorCode code, boolean retryable) {
        DocumentPackage pkg = f.caseReadyForExport();
        f.drain();
        DerivedDelivery delivery = split(deliveryId, DerivedDeliveryStatus.PENDING);
        when(f.derived.get(f.tenant, deliveryId)).thenReturn(delivery);
        doThrow(failure(code, retryable)).when(f.derived).autoSend(eq(f.tenant), eq(deliveryId), any());
        f.queue.queueSplitExport(f.tenant, pkg.id(), null, deliveryId, f.addDestination(true), 1,
                CorrelationId.generate());
        f.drain();
        return f.jobs.all().stream().filter(j -> deliveryId.equals(j.itemId())).findFirst().orElseThrow();
    }

    @Test
    void aMaybeGoesToItWithDlv017AndIsNeverSentAgain() {
        ExportJobFixture f = new ExportJobFixture();
        UUID id = UUID.randomUUID();
        PipelineJob job = splitJobFailingWith(f, id, LvErrorCode.DLV_017, false);
        assertEquals(PipelineJobStatus.NEEDS_IT, job.status());
        assertEquals("LV-DLV-017", job.lastLvCode());
        assertEquals(1, job.attempts());

        f.clock.advance(Duration.ofHours(24));
        f.drain();
        verify(f.derived, times(1)).autoSend(eq(f.tenant), eq(id), any());

        var retried = f.service.itRetry(f.tenant, List.of(job.id()), true, ActorId.generate(), CorrelationId.generate());
        assertFalse(retried.get(0).saved(), "IT's retry is refused on a maybe");
        var group = f.service.retryGroup(f.tenant, job.destinationId(), "LV-DLV-017", ActorId.generate(), CorrelationId.generate());
        assertTrue(group.stream().noneMatch(ExportJobService.JobResult::saved), "the group retry leaves it too");
        f.drain();
        verify(f.derived, times(1)).autoSend(eq(f.tenant), eq(id), any());
    }

    @Test
    void aRefusedSplitGoesToItNotToWaitingForYou() {
        ExportJobFixture f = new ExportJobFixture();
        UUID id = UUID.randomUUID();
        PipelineJob job = splitJobFailingWith(f, id, LvErrorCode.DLV_004, false);
        assertEquals(PipelineJobStatus.NEEDS_IT, job.status());
        assertEquals("LV-DLV-004", job.lastLvCode());
        assertTrue(f.service.waitingForYou(f.tenant).isEmpty());
    }

    @Test
    void itMayRetryASplitThatDefinitelyDidNotArrive() {
        ExportJobFixture f = new ExportJobFixture();
        UUID id = UUID.randomUUID();
        PipelineJob job = splitJobFailingWith(f, id, LvErrorCode.DLV_004, false);
        DerivedDelivery refused = split(id, DerivedDeliveryStatus.ATTENTION_REQUIRED);
        when(f.derived.get(f.tenant, id)).thenReturn(refused);
        var retried = f.service.itRetry(f.tenant, List.of(job.id()), true, ActorId.generate(), CorrelationId.generate());
        assertTrue(retried.get(0).saved());
    }

    @Test
    void aPersonsResendNeverActsOnASplit() {
        ExportJobFixture f = new ExportJobFixture();
        UUID id = UUID.randomUUID();
        PipelineJob job = splitJobFailingWith(f, id, LvErrorCode.DLV_004, false);
        // A split job left in "Waiting for you" by an earlier release.
        assertTrue(f.jobs.changeStatus(f.tenant, job.id(), PipelineJobStatus.NEEDS_IT, PipelineJobStatus.WAITING_FOR_YOU,
                job.attempts(), job.lastLvCode(), job.lastDetail()));
        var resent = f.service.resend(f.tenant, List.of(job.id()), ActorId.generate(), CorrelationId.generate());
        assertFalse(resent.get(0).saved());
        assertTrue(f.service.resendAll(f.tenant, job.destinationId(), ActorId.generate(), CorrelationId.generate())
                .orElseThrow().isEmpty());
        f.drain();
        verify(f.derived, times(1)).autoSend(eq(f.tenant), eq(id), any());
        assertEquals(PipelineJobStatus.WAITING_FOR_YOU, f.jobs.findByTenantIdAndId(f.tenant, job.id()).orElseThrow().status());
    }

    /** Q2 (design chat 11:45): split jobs left in "Waiting for you" by an earlier release go to IT, with their code. */
    @Test
    void splitJobsLeftWaitingForAPersonMoveToIt() {
        ExportJobFixture f = new ExportJobFixture();
        UUID id = UUID.randomUUID();
        PipelineJob job = splitJobFailingWith(f, id, LvErrorCode.DLV_004, false);
        assertTrue(f.jobs.changeStatus(f.tenant, job.id(), PipelineJobStatus.NEEDS_IT, PipelineJobStatus.WAITING_FOR_YOU,
                job.attempts(), job.lastLvCode(), job.lastDetail()));
        assertEquals(1, f.service.moveWaitingSplitsToIt());
        PipelineJob moved = f.jobs.findByTenantIdAndId(f.tenant, job.id()).orElseThrow();
        assertEquals(PipelineJobStatus.NEEDS_IT, moved.status());
        assertEquals("LV-DLV-004", moved.lastLvCode());
        assertEquals(0, f.service.moveWaitingSplitsToIt(), "once");
        verify(f.audit, atLeastOnce()).recordFailure(eq(f.tenant), any(),
                eq(com.securedoc.platform.domain.audit.AuditAction.EXPORT_JOB_NEEDS_IT_NOTIFICATION), anyString(), anyString(),
                any(), any(), contains("LV-DLV-004"));
    }

    @Test
    void reconciledClosesTheJobWithoutSending() {
        ExportJobFixture f = new ExportJobFixture();
        UUID id = UUID.randomUUID();
        PipelineJob job = splitJobFailingWith(f, id, LvErrorCode.DLV_017, false);
        DerivedDelivery reconciled = split(id, DerivedDeliveryStatus.RECONCILED); // made before any when(...) uses it
        when(reconciled.packageId()).thenReturn(job.packageId());
        when(f.derived.reconcile(eq(f.tenant), eq(id), eq(DerivedDeliveryService.Reconciled.DESTINATION_HAS_IT), any(), any()))
                .thenReturn(reconciled);
        f.service.reconcileSplit(f.tenant, id, DerivedDeliveryService.Reconciled.DESTINATION_HAS_IT, ActorId.generate(),
                CorrelationId.generate());
        PipelineJob closed = f.jobs.findByTenantIdAndId(f.tenant, job.id()).orElseThrow();
        assertEquals(PipelineJobStatus.DONE, closed.status());
        assertEquals("RECONCILED", closed.lastDetail());
        verify(f.derived, times(1)).autoSend(eq(f.tenant), eq(id), any());
    }
}
