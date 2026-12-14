package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.AccessDeniedAuditRecorder;
import com.securedoc.platform.api.security.ProductAuthorizationPolicy;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.trial.TrialReportService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.CorrelationId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * {@code POST /api/v1/compliance-reports/trial} (task 0303, R7): the trial report PDF for the entity the person is
 * signed in to: what was found, the checks, the pages that need a person and why, speed and the estimate at the
 * customer's volume. Needs {@code COMPLIANCE_REPORT_SUMMARY} or {@code COMPLIANCE_REPORT_FULL} (Business or IT
 * Administrator), as the compliance report; anything else is refused with 403 and recorded as a refused
 * {@code TRIAL_REPORT_CREATED}. The entity always comes from the request's tenant, never from the body.
 */
@RestController
@RequestMapping("/api/v1/compliance-reports/trial")
public class TrialReportController {

    private final TrialReportService service;
    private final RequestContextResolver contextResolver;
    private final ProductAuthorizationPolicy authorizationPolicy;
    private final AuditService auditService;

    public TrialReportController(TrialReportService service, RequestContextResolver contextResolver,
                                 ProductAuthorizationPolicy authorizationPolicy, AuditService auditService) {
        this.service = service;
        this.contextResolver = contextResolver;
        this.authorizationPolicy = authorizationPolicy;
        this.auditService = auditService;
    }

    /**
     * The body. {@code from}: the trial start (the install kit's state file); {@code to}: empty for now;
     * {@code monthlyDocuments} and {@code hardware}: optional, as typed. Any other field is ignored.
     */
    public record CreateTrialReportRequest(Instant from, Instant to, String timeZone, Integer monthlyDocuments,
                                           String hardware) { }

    @com.securedoc.platform.api.security.OpenEndpoint("checks the report capabilities itself and records its own refusal")
    @PostMapping(produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> create(@RequestBody(required = false) CreateTrialReportRequest body,
                                         HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(request);
        if (!authorizationPolicy.has(principal, UserCapability.COMPLIANCE_REPORT_SUMMARY)
                && !authorizationPolicy.has(principal, UserCapability.COMPLIANCE_REPORT_FULL)) {
            auditService.recordDenied(principal.tenantId(), principal.actorId(), AuditAction.TRIAL_REPORT_CREATED,
                    "TrialReport", principal.tenantId().toString(), correlationId,
                    "code=" + com.securedoc.platform.domain.error.LvErrorCode.AUT_006.code()
                            + ", detail=ACCESS_DENIED, refused=ROLE");
            AccessDeniedAuditRecorder.markRecorded(request);
            throw new AccessDeniedException("Insufficient permissions for this operation");
        }
        TrialReportService.CreatedReport report = service.create(principal, correlationId, body == null ? null
                : new TrialReportService.Request(body.from(), body.to(), body.timeZone(), body.monthlyDocuments(),
                body.hardware()));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment().filename(report.fileName()).build());
        headers.setCacheControl(CacheControl.noStore());
        headers.set(ComplianceReportController.FILE_SHA256_HEADER, report.fileSha256());
        headers.setContentLength(report.pdf().length);
        return ResponseEntity.ok().headers(headers).body(report.pdf());
    }
}
