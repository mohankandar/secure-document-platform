package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.application.export.result.ExportPackageDocumentsResult;
import com.securedoc.platform.application.port.in.ProcessDerivedRoutingUseCase;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.service.ProcessingIncidentService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.application.footprint.CaseFootprintRecorder;
import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.application.port.out.DeliverySubmissionRepository;
import com.securedoc.platform.domain.delivery.DeliverySubmission;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * What happens after the master export succeeded: derived routing, then the case is COMPLETED. Moved here unchanged
 * from {@code TriggerPackageProcessingService} (task 0027); since task 0121 only the EXPORT job runs it.
 */
public final class MasterExportCompletion {
    private static final Logger log = LoggerFactory.getLogger(MasterExportCompletion.class);

    private final PackageRepository packageRepository;
    private final ProcessDerivedRoutingUseCase processDerivedRoutingUseCase;
    private final ProcessingIncidentService processingIncidentService;
    private final AuditService auditService;

    public MasterExportCompletion(PackageRepository packageRepository,
                                  ProcessDerivedRoutingUseCase processDerivedRoutingUseCase,
                                  ProcessingIncidentService processingIncidentService,
                                  AuditService auditService) {
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.processDerivedRoutingUseCase = Objects.requireNonNull(processDerivedRoutingUseCase);
        this.processingIncidentService = Objects.requireNonNull(processingIncidentService);
        this.auditService = Objects.requireNonNull(auditService);
    }

    private CaseFootprintRecorder footprint = CaseFootprintRecorder.NONE;
    private DeliverySubmissionRepository submissions;
    private Consumer<Runnable> together = Runnable::run;

    /**
     * Task 0311: the case's DELIVERED footprint row (documents, pages, the destination's receipt for the submission,
     * how many documents it acknowledged one by one, the export cycle), written with the case's completion in one
     * transaction ({@code together} opens one), once per export cycle: a cycle already completed is not completed again.
     */
    public MasterExportCompletion withFootprint(CaseFootprintRecorder footprint, DeliverySubmissionRepository submissions,
                                                Consumer<Runnable> together) {
        this.footprint = Objects.requireNonNull(footprint);
        this.submissions = Objects.requireNonNull(submissions);
        this.together = Objects.requireNonNull(together);
        return this;
    }

    private void delivered(DocumentPackage pkg, TenantId tenantId, PackageId packageId,
                           ExportPackageDocumentsResult exportResult) {
        if (submissions == null) return;
        Map<String, Object> about = new LinkedHashMap<>();
        Optional<DeliverySubmission> submission = submissions.findByTenantIdAndPackageIdAndExportCycle(tenantId,
                packageId, exportResult.exportCycle());
        about.put("documents", exportResult.exportedDocumentCount());
        submission.ifPresent(s -> {
            Set<DocumentId> sent = s.documents().stream().map(DeliverySubmission.DocumentState::documentId)
                    .collect(Collectors.toSet());
            about.put("pages", pkg.documents().stream().filter(d -> sent.contains(d.id())).mapToInt(Document::pageCount).sum());
            // A receipt in an unexpected form is left out, never the row (the receipt stays with the submission).
            if (FootprintEvent.isToken(s.destinationSubmissionReference())) {
                about.put("receipt", s.destinationSubmissionReference());
            }
            about.put("documentReceipts", (int) s.documents().stream()
                    .filter(DeliverySubmission.DocumentState::acknowledged).count());
        });
        about.put("cycle", exportResult.exportCycle());
        footprint.record(pkg, FootprintEvent.Kind.DELIVERED, about);
    }

    public void complete(DocumentPackage pkg, TenantId tenantId, PackageId packageId,
                         ExportPackageDocumentsResult exportResult, int documentCount, CorrelationId correlationId) {
        // Option A: master (document store or local folder) export is authoritative for package completion. Derived
        // routing is an independent post-export track; failures are recorded there and never
        // undo the successful master export or its retention semantics.
        try {
            processDerivedRoutingUseCase.processPackage(packageId, tenantId, exportResult.exportCycle(), correlationId);
        } catch (Exception e) {
            log.warn("DERIVED_ROUTING_POST_EXPORT_FAILED package={} tenant={} correlation={} type={}",
                    packageId, tenantId, correlationId, e.getClass().getSimpleName());
            // Task 0023 (C4, #181): was log only. Audit it with a code and put it in the attention list; the
            // master export stays successful and nothing is retried.
            try {
                processDerivedRoutingUseCase.recordRoutingFailure(packageId, tenantId, exportResult.exportCycle(),
                        "DERIVED_ROUTING_POST_EXPORT_FAILED", correlationId);
            } catch (RuntimeException recordFailure) {
                log.warn("DERIVED_ROUTING_FAILURE_NOT_RECORDED package={} correlation={} type={}",
                        packageId, correlationId, recordFailure.getClass().getSimpleName());
            }
        }

        pkg.completeSuccessfully();
        // Task 0311: the case's completion and its DELIVERED footprint row are stored together or not at all.
        together.accept(() -> {
            packageRepository.save(pkg);
            delivered(pkg, tenantId, packageId, exportResult);
        });
        processingIncidentService.markProcessingCompleted(packageId, tenantId, correlationId);
        auditService.recordSuccess(
                tenantId, ExportJobQueue.SYSTEM_ACTOR, AuditAction.PACKAGE_PROCESSING_COMPLETED,
                "DocumentPackage", packageId.toString(), correlationId,
                "Package processing and delivery completed: " + documentCount + " document(s)");
    }
}
