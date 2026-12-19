package com.securedoc.platform.api.intake.external;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.upload.RequestBodyUploadContent;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.intake.external.PushIntakeCreateInput;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.tenant.Tenant;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

/**
 * Tenant-bound machine contract used by the local Scanner Bridge.
 *
 * <p>The transport is intentionally manifest-first and reuses the existing external-intake
 * idempotency/checksum/reconciliation machinery. Scanner-specific behavior stops at source
 * classification/provenance; accepted packages join the common LexaVault processing lifecycle.</p>
 */
@RestController
@RequestMapping("/api/v1/scanner-intakes")
public class ScannerIntakeController {
    private final ScannerIntakeTransactionBoundary transactions;
    private final RequestContextResolver contextResolver;
    private final TenantRepository tenants;
    private final com.securedoc.platform.application.intake.external.ScannerAttentionReports attention;

    /** The installation's file size limit: a scan's body is read no further. */
    private final com.securedoc.platform.domain.document.FileSizeLimit fileSizeLimit;

    public ScannerIntakeController(ScannerIntakeTransactionBoundary transactions, RequestContextResolver contextResolver,
                                   TenantRepository tenants,
                                   com.securedoc.platform.application.intake.external.ScannerAttentionReports attention,
                                   org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.domain.document.FileSizeLimit> fileSizeLimit) {
        this.fileSizeLimit = fileSizeLimit.getIfAvailable(() -> com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT);
        this.transactions = transactions;
        this.contextResolver = contextResolver;
        this.tenants = tenants;
        this.attention = attention;
    }

    /**
     * Task 0154 (design chat 1 Dec 2026): the bridge's count of scans waiting for IT (ATTENTION_REQUIRED) and since when
     * the oldest waits; nothing else. Kept in memory for the daily "Stuck cases" summary and the report's "Waiting for
     * IT" line. Same sign-in and scanner-source check as sending a scan.
     */
    @com.securedoc.platform.api.security.OpenEndpoint("machine caller, admitted by machine admission")
    @PostMapping("/attention-summary")
    public ResponseEntity<Void> attentionSummary(@RequestBody AttentionSummaryRequest request,
                                                 HttpServletRequest httpRequest) {
        AuthenticatedPrincipal principal = contextResolver.resolveIntegrationPrincipal(httpRequest);
        attention.report(principal, request == null ? null : request.attentionCount(),
                request == null ? null : request.oldestAttentionSince());
        return ResponseEntity.noContent().build();
    }

    /** Only the two numbers are read and kept; anything else sent is dropped. */
    public record AttentionSummaryRequest(Long attentionCount, java.time.Instant oldestAttentionSince) { }

    @com.securedoc.platform.api.security.OpenEndpoint("machine caller, admitted by machine admission")
    @PostMapping
    public ResponseEntity<ExternalIntakeResponse> create(@RequestBody ExternalIntakeCreateRequest request,
                                                         HttpServletRequest httpRequest) {
        AuthenticatedPrincipal principal = contextResolver.resolveIntegrationPrincipal(httpRequest);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(httpRequest);
        PushIntakeCreateInput input = request.toInput();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ExternalIntakeResponse.from(transactions.create(input, principal, correlationId)).in(entity(principal)));
    }

    @com.securedoc.platform.api.security.OpenEndpoint("machine caller, admitted by machine admission")
    @PostMapping(value = "/{packageId}/documents/{externalSourceDocumentId}", consumes = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<ExternalDocumentReceiptResponse> uploadDocument(
            @PathVariable UUID packageId,
            @PathVariable String externalSourceDocumentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-Content-SHA256") String sourceSha256,
            HttpServletRequest httpRequest) {
        AuthenticatedPrincipal principal = contextResolver.resolveIntegrationPrincipal(httpRequest);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(httpRequest);
        try (RequestBodyUploadContent content = RequestBodyUploadContent.from(
                httpRequest.getInputStream(), httpRequest.getContentLengthLong(), fileSizeLimit.bytes())) {
            var receipt = transactions.receive(PackageId.of(packageId), externalSourceDocumentId,
                    idempotencyKey, sourceSha256, MediaType.APPLICATION_PDF_VALUE, content, principal, correlationId);
            return ResponseEntity.status(receipt.duplicateAcknowledgement() ? HttpStatus.OK : HttpStatus.CREATED)
                    .body(ExternalDocumentReceiptResponse.from(receipt).in(entity(principal)));
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException("Unable to read scanner upload", ex);
        }
    }

    @com.securedoc.platform.api.security.OpenEndpoint("machine caller, admitted by machine admission")
    @GetMapping("/{packageId}")
    public ResponseEntity<ExternalIntakeResponse> status(@PathVariable UUID packageId,
                                                          HttpServletRequest httpRequest) {
        AuthenticatedPrincipal principal = contextResolver.resolveIntegrationPrincipal(httpRequest);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(httpRequest);
        return ResponseEntity.ok(ExternalIntakeResponse.from(
                transactions.status(PackageId.of(packageId), principal, correlationId)).in(entity(principal)));
    }

    private String entity(AuthenticatedPrincipal principal) {
        return tenants.findById(principal.tenantId()).map(Tenant::name).orElse(null);
    }
}
