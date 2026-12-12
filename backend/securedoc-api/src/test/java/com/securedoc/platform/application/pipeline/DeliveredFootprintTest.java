package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.application.export.result.ExportPackageDocumentsResult;
import com.securedoc.platform.application.footprint.CaseFootprintRecorder;
import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.application.port.in.ProcessDerivedRoutingUseCase;
import com.securedoc.platform.application.port.out.DeliverySubmissionRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.domain.delivery.DeliverySubmission;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0311: the case's DELIVERED footprint row is written with the case's completion after the main export, in one
 * transaction: counts, the destination's receipt (only when it is a plain token) and the export cycle.
 */
class DeliveredFootprintTest {
    private final TenantId tenant = TenantId.generate();
    private final List<FootprintEvent> written = new ArrayList<>();
    private final CaseFootprintRecorder recorder = new CaseFootprintRecorder(written::add, null,
            Clock.fixed(Instant.parse("2026-12-11T17:00:00Z"), ZoneOffset.UTC));
    private final PackageRepository packages = mock(PackageRepository.class);
    private final DeliverySubmissionRepository submissions = mock(DeliverySubmissionRepository.class);
    private final AtomicInteger transactions = new AtomicInteger();
    private DocumentPackage pkg;
    private Document first;
    private Document second;

    @BeforeEach
    void setUp() {
        pkg = DocumentPackage.create(tenant, PackageType.MANUAL_UPLOAD, ActorId.generate(), PackageMetadata.empty());
        first = document(3);
        second = document(2);
        pkg.addDocument(first);
        pkg.addDocument(second);
        pkg.submit();
        pkg.startProcessing();
    }

    private Document document(int pages) {
        List<Page> list = new ArrayList<>();
        for (int n = 1; n <= pages; n++) list.add(Page.of(n, 0, 0));
        return Document.reconstitute(DocumentId.generate(), tenant, pkg.id(), FileName.of("contract.pdf"),
                MimeType.pdf(), 100, Checksum.sha256("d".repeat(64)), DocumentType.PDF, Instant.now(),
                DocumentStatus.PROCESSED, list, Instant.now());
    }

    private DeliverySubmission submission(String receipt, Document... sent) {
        List<DeliverySubmission.NewDocument> docs = new ArrayList<>();
        for (Document d : sent) {
            docs.add(new DeliverySubmission.NewDocument(d.id(), "contract.pdf", 100, Checksum.sha256("d".repeat(64))));
        }
        DeliverySubmission s = DeliverySubmission.create(tenant, pkg.id(), 2, "document-store", docs, Instant.now());
        for (Document d : sent) s.acknowledgeDocument(d.id(), "doc-" + d.id(), null, Instant.now());
        s.markDelivered(receipt, Instant.now());
        return s;
    }

    private MasterExportCompletion completion() {
        return new MasterExportCompletion(packages, mock(ProcessDerivedRoutingUseCase.class),
                mock(ProcessingIncidentService.class), mock(AuditService.class))
                .withFootprint(recorder, submissions, work -> {
                    transactions.incrementAndGet();
                    work.run();
                });
    }

    private void complete(int documents) {
        completion().complete(pkg, tenant, pkg.id(), ExportPackageDocumentsResult.of(pkg.id(), documents,
                "document-store", 2), documents, CorrelationId.generate());
    }

    @Test
    void theCompletionWritesTheDeliveredRowInOneTransaction() {
        when(submissions.findByTenantIdAndPackageIdAndExportCycle(tenant, pkg.id(), 2))
                .thenReturn(Optional.of(submission("SUB-2026-000123", first, second)));

        complete(2);

        assertEquals(PackageStatus.COMPLETED, pkg.status());
        assertEquals(1, transactions.get());
        FootprintEvent row = written.getFirst();
        assertEquals(FootprintEvent.Kind.DELIVERED, row.kind());
        assertEquals(Map.of("documents", 2, "pages", 5, "receipt", "SUB-2026-000123", "documentReceipts", 2,
                "cycle", 2), row.about());
    }

    @Test
    void aLaterBatchCountsOnlyThePagesItSent() {
        when(submissions.findByTenantIdAndPackageIdAndExportCycle(tenant, pkg.id(), 2))
                .thenReturn(Optional.of(submission("SUB-7", second)));

        complete(1);

        assertEquals(2, written.getFirst().about().get("pages"));
        assertEquals(1, written.getFirst().about().get("documents"));
    }

    @Test
    void aReceiptInAnUnexpectedFormIsLeftOutNotTheRow() {
        when(submissions.findByTenantIdAndPackageIdAndExportCycle(tenant, pkg.id(), 2))
                .thenReturn(Optional.of(submission("{\"id\":\"x\"}", first)));

        complete(1);

        assertFalse(written.getFirst().about().containsKey("receipt"));
        assertEquals(PackageStatus.COMPLETED, pkg.status());
    }

    @Test
    void aRowThatCannotBeWrittenFailsTheTransactionSoTheCompletionIsRolledBackWithIt() {
        when(submissions.findByTenantIdAndPackageIdAndExportCycle(tenant, pkg.id(), 2)).thenReturn(Optional.empty());
        MasterExportCompletion failing = new MasterExportCompletion(packages, mock(ProcessDerivedRoutingUseCase.class),
                mock(ProcessingIncidentService.class), mock(AuditService.class))
                .withFootprint(new CaseFootprintRecorder(e -> { throw new IllegalStateException("footprint down"); },
                        null, Clock.systemUTC()), submissions, Runnable::run);

        assertThrows(IllegalStateException.class, () -> failing.complete(pkg, tenant, pkg.id(),
                ExportPackageDocumentsResult.of(pkg.id(), 1, "document-store", 2), 1, CorrelationId.generate()));
        assertTrue(written.isEmpty());
    }
}
