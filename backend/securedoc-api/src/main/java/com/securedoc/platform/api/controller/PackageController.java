package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.api.dto.CreatePackageRequest;
import com.securedoc.platform.api.dto.BusinessIdentifierResponse;
import com.securedoc.platform.api.dto.CreatePackageResponse;
import com.securedoc.platform.api.dto.DocumentSummaryResponse;
import com.securedoc.platform.api.dto.PackageDetailResponse;
import com.securedoc.platform.api.dto.PackageSummaryResponse;
import com.securedoc.platform.api.dto.SubmitPackageResponse;
import com.securedoc.platform.api.dto.UploadDocumentResponse;
import com.securedoc.platform.api.upload.MultipartUploadContent;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.intake.command.CreatePackageCommand;
import com.securedoc.platform.application.intake.command.CreatePackageResult;
import com.securedoc.platform.application.intake.command.SubmitPackageCommand;
import com.securedoc.platform.application.intake.command.UploadDocumentCommand;
import com.securedoc.platform.application.intake.command.UploadDocumentResult;
import com.securedoc.platform.application.intake.query.PackageDetail;
import com.securedoc.platform.application.intake.query.PackageSummary;
import com.securedoc.platform.application.port.in.CreatePackageUseCase;
import com.securedoc.platform.application.port.in.GetPackageQuery;
import com.securedoc.platform.application.port.in.ListPackagesQuery;
import com.securedoc.platform.application.port.in.SubmitPackageUseCase;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.in.UploadDocumentUseCase;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.CorrelationId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import com.securedoc.platform.application.pipeline.ExportJobService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.securedoc.platform.api.upload.StreamedUpload;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/packages")
public class PackageController {

    private final CreatePackageUseCase createPackageUseCase;
    private final UploadDocumentUseCase uploadDocumentUseCase;
    private final SubmitPackageUseCase submitPackageUseCase;
    private final PackageProcessingDispatcher packageProcessingDispatcher;
    private final GetPackageQuery getPackageQuery;
    private final ListPackagesQuery listPackagesQuery;
    private final RequestContextResolver contextResolver;
    private com.securedoc.platform.application.port.out.AuditQueryPort auditQuery;
    /** Task 0029: the Cases list shows each case's export state; null in tests that do not need it (all NONE). */
    private final ExportJobService exportJobs;

    public PackageController(CreatePackageUseCase createPackageUseCase,
                              UploadDocumentUseCase uploadDocumentUseCase,
                              SubmitPackageUseCase submitPackageUseCase,
                              PackageProcessingDispatcher packageProcessingDispatcher,
                              GetPackageQuery getPackageQuery,
                              ListPackagesQuery listPackagesQuery,
                              RequestContextResolver contextResolver) {
        this(createPackageUseCase, uploadDocumentUseCase, submitPackageUseCase, packageProcessingDispatcher,
                getPackageQuery, listPackagesQuery, contextResolver, null);
    }

    @Autowired
    public PackageController(CreatePackageUseCase createPackageUseCase,
                              UploadDocumentUseCase uploadDocumentUseCase,
                              SubmitPackageUseCase submitPackageUseCase,
                              PackageProcessingDispatcher packageProcessingDispatcher,
                              GetPackageQuery getPackageQuery,
                              ListPackagesQuery listPackagesQuery,
                              RequestContextResolver contextResolver,
                              ExportJobService exportJobs) {
        this.exportJobs = exportJobs;
        this.createPackageUseCase = createPackageUseCase;
        this.uploadDocumentUseCase = uploadDocumentUseCase;
        this.submitPackageUseCase = submitPackageUseCase;
        this.packageProcessingDispatcher = packageProcessingDispatcher;
        this.getPackageQuery = getPackageQuery;
        this.listPackagesQuery = listPackagesQuery;
        this.contextResolver = contextResolver;
    }

    @PostMapping
    @Transactional
    @RequireCapability(UserCapability.DOCUMENT_INTAKE)
    public ResponseEntity<CreatePackageResponse> createPackage(
            @Valid @RequestBody CreatePackageRequest request,
            HttpServletRequest httpRequest) {

        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(httpRequest);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(httpRequest);
        PackageType packageType = PackageType.valueOf(request.packageType());
        if (packageType == PackageType.FOLDER_INTAKE || packageType == PackageType.SCANNER_INTAKE) {
            String source = packageType == PackageType.FOLDER_INTAKE ? "Watched-folder" : "Scanner";
            throw new com.securedoc.platform.application.exception.ValidationException(
                    source + " batches must be created through their trusted intake boundary");
        }

        CreatePackageCommand command = CreatePackageCommand.of(packageType, request.businessIdentifiers(), request.metadata(), correlationId)
                .withCaseSensitivity(com.securedoc.platform.domain.document.SensitivityLevel.fromSource(
                        request.sentSensitivityLevel()))
                .withPriority(com.securedoc.platform.application.intake.CasePriorityService.read(request.priority()), null)
                .withInstructions(request.caseInstructions());
        CreatePackageResult result = createPackageUseCase.execute(command, principal);

        CreatePackageResponse response = new CreatePackageResponse(
                result.packageId().toString(),
                result.status().name()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping(value = "/{packageId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    @RequireCapability(UserCapability.DOCUMENT_INTAKE)
    public ResponseEntity<UploadDocumentResponse> uploadDocument(
            @PathVariable String packageId,
            HttpServletRequest httpRequest,
            StreamedUpload upload) {

        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(httpRequest);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(httpRequest);
        PackageId pkgId = PackageId.of(UUID.fromString(packageId));

        // R27-C2b: the file part was read straight into an encrypted work file (StreamedUploadArgumentResolver).
        try (upload) {
            MultipartUploadContent content = upload.content();
            String originalFilename = upload.fileName() != null ? upload.fileName() : "document.pdf";
            String contentType = upload.contentType() != null ? upload.contentType() : "application/pdf";

            UploadDocumentCommand command = UploadDocumentCommand.of(
                    pkgId, originalFilename, contentType, content, correlationId);

            UploadDocumentResult result = uploadDocumentUseCase.execute(command, principal);

            UploadDocumentResponse response = new UploadDocumentResponse(
                    result.documentId().toString(),
                    result.artifactId().toString(),
                    result.status().name()
            );
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        }
    }

    @PostMapping("/{packageId}/submit")
    @Transactional
    @RequireCapability(UserCapability.DOCUMENT_INTAKE)
    public ResponseEntity<SubmitPackageResponse> submitPackage(
            @PathVariable String packageId,
            HttpServletRequest httpRequest) {

        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(httpRequest);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(httpRequest);
        PackageId pkgId = PackageId.of(UUID.fromString(packageId));

        SubmitPackageCommand command = SubmitPackageCommand.of(pkgId, correlationId);
        submitPackageUseCase.execute(command, principal);

        // Manual intake has the same post-commit processing contract as machine ingestion:
        // return the submit request promptly, then start the expensive AI/redaction pipeline only
        // after the SUBMITTED state is durably committed. This prevents the UI from remaining in
        // "Submitting..." for the entire document-processing duration and preserves the R3 race fix.
        packageProcessingDispatcher.dispatch(
                TriggerPackageProcessingCommand.of(pkgId, principal.tenantId(),
                        principal.actorId(), correlationId));

        PackageDetail finalDetail = getPackageQuery.execute(pkgId, principal);
        SubmitPackageResponse response = new SubmitPackageResponse(
                packageId, finalDetail.status().name()
        );
        return ResponseEntity.ok(response);
    }

    /** Task 0050: read from the case's audit (ids only); nothing else of the record is used. */
    private boolean signatureRemoved(AuthenticatedPrincipal principal, PackageId packageId) {
        if (auditQuery == null) return false;
        return !auditQuery.findByFilter(new com.securedoc.platform.application.audit.query.AuditRecordFilter(
                principal.tenantId(), "DOCUMENT_SIGNATURE_REMOVED", null, "DocumentPackage", packageId.toString(),
                null, null, null, null, 1, true)).isEmpty();
    }

    private com.securedoc.platform.application.intake.CasePriorityService priorities;

    private com.securedoc.platform.application.port.out.CaseBatchStore batches;

    private com.securedoc.platform.application.port.out.ReviewCaseQueue reviewCases;

    /** Task 0186 (0158): each case's open findings, counted in SQL. Optional so the controller's tests need none (then 0). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setReviewCases(com.securedoc.platform.application.port.out.ReviewCaseQueue reviewCases) {
        this.reviewCases = reviewCases;
    }

    /** Task 0124: the rows' "New version" mark. Optional so the controller's tests need no store (then no mark). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBatches(com.securedoc.platform.application.port.out.CaseBatchStore batches) {
        this.batches = batches;
    }

    /** Task 0073. Optional so that the controller's tests need no store (then every case shows Normal). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setPriorities(com.securedoc.platform.application.intake.CasePriorityService priorities) {
        this.priorities = priorities;
    }

    private Map<PackageId, com.securedoc.platform.domain.pipeline.PipelinePriority> prioritiesOf(
            AuthenticatedPrincipal principal, List<PackageId> ids) {
        return priorities == null ? Map.of() : priorities.find(principal.tenantId(), ids);
    }

    private com.securedoc.platform.application.port.out.PackageRejectionRepository rejections;

    /** Task 0071. Optional, as below. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRejections(com.securedoc.platform.application.port.out.PackageRejectionRepository rejections) {
        this.rejections = rejections;
    }

    /** Optional so that the controller's tests need no audit store. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAuditQuery(com.securedoc.platform.application.port.out.AuditQueryPort auditQuery) {
        this.auditQuery = auditQuery;
    }

    @GetMapping("/{packageId}")
    @RequireCapability(UserCapability.DASHBOARD_ACCESS)
    @Transactional(readOnly = true)
    public ResponseEntity<PackageDetailResponse> getPackageDetail(
            @PathVariable String packageId,
            HttpServletRequest httpRequest) {

        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(httpRequest);
        PackageId pkgId = PackageId.of(UUID.fromString(packageId));

        PackageDetail detail = getPackageQuery.execute(pkgId, principal);

        List<DocumentSummaryResponse> docs = detail.documents().stream()
                .map(d -> new DocumentSummaryResponse(
                        d.documentId().toString(),
                        d.fileName(),
                        d.mimeType(),
                        d.sizeBytes(),
                        d.documentType().name(),
                        d.status().name(),
                        d.sensitivityLevel().name(),
                        com.securedoc.platform.domain.document.SensitivityLevel
                                .effective(d.sensitivityLevel(), detail.sensitivityLevel()).name()
                ))
                .toList();

        PackageDetailResponse response = new PackageDetailResponse(
                detail.packageId().toString(),
                detail.packageType().name(),
                detail.status().name(),
                detail.businessIdentifiers().stream().map(BusinessIdentifierResponse::of).toList(),
                detail.metadata(),
                docs,
                detail.createdAt(),
                detail.updatedAt(),
                detail.sensitivityLevel().name(),
                detail.effectiveSensitivityLevel().name(),
                signatureRemoved(principal, pkgId),
                rejections == null ? null : rejections.find(principal.tenantId(), pkgId).map(r -> r.code().code()).orElse(null),
                prioritiesOf(principal, List.of(pkgId)).getOrDefault(pkgId, com.securedoc.platform.domain.pipeline.PipelinePriority.NORMAL).name()
        );
        return ResponseEntity.ok(response);
    }

    @GetMapping
    @RequireCapability(UserCapability.DASHBOARD_ACCESS)
    @Transactional(readOnly = true)
    public ResponseEntity<List<PackageSummaryResponse>> listPackages(
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit,
            // Task 0111: the Case File dashboard pages through every case it shows; the ones it hides are left out.
            @RequestParam(defaultValue = "false") boolean dashboard,
            HttpServletRequest httpRequest) {

        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(httpRequest);

        List<PackageSummary> summaries = dashboard ? listPackagesQuery.executeForDashboard(principal, offset, limit)
                : listPackagesQuery.execute(principal, offset, limit);

        // Task 0029: the page's export states in two queries, as the dashboard (OperationsController) does.
        // Task 0038: with the reason it waits and the destination's name.
        Map<PackageId, ExportJobService.CaseExportRow> exportRows = exportJobs == null ? Map.of()
                : exportJobs.caseExportRows(principal.tenantId(),
                        summaries.stream().map(PackageSummary::packageId).toList());
        ExportJobService.CaseExportRow none = new ExportJobService.CaseExportRow(ExportJobService.CaseExportState.NONE,
                null, null);
        var casePriorities = prioritiesOf(principal, summaries.stream().map(PackageSummary::packageId).toList());
        java.util.Set<PackageId> newVersions = batches == null ? java.util.Set.of()
                : batches.withNewVersion(principal.tenantId(), summaries.stream().map(PackageSummary::packageId).toList());
        // Task 0186 (0158): the open findings of each case in Review, from SQL, not from the Review list.
        Map<PackageId, Integer> openFindings = reviewCases == null ? Map.of()
                : reviewCases.openFindings(principal.tenantId(), summaries.stream().map(PackageSummary::packageId).toList());
        List<PackageSummaryResponse> response = summaries.stream()
                .map(s -> new PackageSummaryResponse(
                        s.packageId().toString(),
                        s.packageType().name(),
                        s.status().name(),
                        s.businessIdentifiers().stream().map(BusinessIdentifierResponse::of).toList(),
                        s.documentCount(),
                        s.createdAt(),
                        s.updatedAt(),
                        exportRows.getOrDefault(s.packageId(), none).state().name(),
                        s.stopReasonCode() != null ? s.stopReasonCode()
                                : exportRows.getOrDefault(s.packageId(), none).reasonCode(),
                        exportRows.getOrDefault(s.packageId(), none).destinationName(),
                        casePriorities.getOrDefault(s.packageId(), com.securedoc.platform.domain.pipeline.PipelinePriority.NORMAL).name(),
                        s.uploadedAt(),
                        newVersions.contains(s.packageId()),
                        openFindings.getOrDefault(s.packageId(), 0)
                ))
                .toList();
        return ResponseEntity.ok(response);
    }
}
