package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * A split found recorded on a routing rerun gets its SPLIT_EXPORT job only when it has none.
 * A job held for final approval (PAUSED) must stay held: queuing it again would release it.
 */
class SplitJobQueuedAgainOnlyWhenMissingTest {
    private static final Instant NOW = Instant.parse("2026-12-20T09:00:00Z");
    private final TenantId tenant = TenantId.generate();
    private final PackageId caseId = PackageId.generate();
    private final DocumentId source = DocumentId.generate();
    private final IntegrationConnectionId destination = IntegrationConnectionId.generate();
    private final UUID split = UUID.randomUUID();
    private final PipelineJobRepository jobs = mock(PipelineJobRepository.class);
    private final ExportJobQueue queue = new ExportJobQueue(jobs, mock(DeliveryPort.class), mock(AuditService.class),
            ExportJobSettings.defaults(ExportMode.JOB), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void aSplitWithNoJobGetsOne() {
        when(jobs.findByTenantIdAndPackageId(tenant, caseId)).thenReturn(List.of());
        when(jobs.enqueue(any())).thenReturn(true);

        queue.queueSplitExportIfItHasNoJob(tenant, caseId, source, split, destination, 1, CorrelationId.generate());

        ArgumentCaptor<PipelineJob> queued = ArgumentCaptor.forClass(PipelineJob.class);
        verify(jobs).enqueue(queued.capture());
        assertEquals(PipelineStage.SPLIT_EXPORT, queued.getValue().stage());
        assertEquals(split, queued.getValue().itemId());
        assertEquals(destination, queued.getValue().destinationId());
    }

    @Test
    void aSplitWhoseJobIsHeldForFinalApprovalStaysHeld() {
        when(jobs.findByTenantIdAndPackageId(tenant, caseId)).thenReturn(List.of(job(split, PipelineJobStatus.PAUSED)));

        queue.queueSplitExportIfItHasNoJob(tenant, caseId, source, split, destination, 1, CorrelationId.generate());

        verify(jobs).findByTenantIdAndPackageId(tenant, caseId);
        verifyNoMoreInteractions(jobs); // nothing queued, nothing released
    }

    @Test
    void anotherSplitsJobDoesNotCountForThisOne() {
        when(jobs.findByTenantIdAndPackageId(tenant, caseId)).thenReturn(List.of(job(UUID.randomUUID(), PipelineJobStatus.PAUSED)));
        when(jobs.enqueue(any())).thenReturn(true);

        queue.queueSplitExportIfItHasNoJob(tenant, caseId, source, split, destination, 1, CorrelationId.generate());

        verify(jobs).enqueue(any());
    }

    private PipelineJob job(UUID item, PipelineJobStatus status) {
        return new PipelineJob(UUID.randomUUID(), tenant, PipelineStage.SPLIT_EXPORT, caseId, source, destination, item, 1,
                PipelinePriority.NORMAL, status, 0, NOW, null, null, 0L, null, null, NOW, NOW);
    }
}
