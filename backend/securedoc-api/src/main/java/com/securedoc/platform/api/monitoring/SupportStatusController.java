package com.securedoc.platform.api.monitoring;

import com.documentplatform.errors.PlatformError;
import com.documentplatform.monitoring.CheckResult;
import com.documentplatform.monitoring.CheckState;
import com.documentplatform.monitoring.DependencyStatus;
import com.documentplatform.monitoring.spring.DiagnosticBundles;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * Task 0057: Support, Status: every dependency check with its code, cause and what to do, and the last failures with their
 * references. Task 0271 (owner 01:11): the failures are the caller's current entity's only (our support also sees those
 * that belong to no entity), and the diagnostic bundle is for our support only (the platform-operations role); its
 * download is audited, and a refusal is audited by the capability check. Codes, causes, results and
 * settings without secrets; never document content, field values or secrets.
 */
@RestController
@RequestMapping("/api/v1/support")
public class SupportStatusController {

    private static final int FAILURES = 20;

    private final DependencyStatus status;
    private final DiagnosticBundles bundles;
    private final AuditService audit;
    private final RequestContextResolver context;
    private final com.securedoc.platform.api.error.EntityFailures failures;
    private final com.securedoc.platform.api.security.ProductAuthorizationPolicy authorization;

    public SupportStatusController(DependencyStatus status, DiagnosticBundles bundles, AuditService audit,
                                   RequestContextResolver context, com.securedoc.platform.api.error.EntityFailures failures,
                                   com.securedoc.platform.api.security.ProductAuthorizationPolicy authorization) {
        this.authorization = authorization;
        this.status = status;
        this.bundles = bundles;
        this.audit = audit;
        this.context = context;
        this.failures = failures;
    }

    @GetMapping("/status")
    @RequireCapability(UserCapability.TECHNICAL_EXCEPTION_VIEW)
    public ResponseEntity<StatusResponse> status(HttpServletRequest request) {
        AuthenticatedPrincipal principal = context.resolvePrincipal(request);
        List<CheckResult> results = status.results();
        // Task 0271 (owner 01:02, design chat 01:12): the last failures of the caller's current entity (was install-wide);
        // those that belong to no entity are shown to our support only.
        boolean support = authorization.has(principal, UserCapability.PLATFORM_OPERATIONS);
        return ResponseEntity.ok(new StatusResponse(overall(results).name(), results.stream().map(CheckView::of).toList(),
                failures.recent(principal.tenantId(), support, FAILURES).stream().map(FailureView::of).toList()));
    }

    @GetMapping("/diagnostic-bundle")
    // Task 0271 (owner 01:11): our support only. The bundle is installation-wide, so an entity's IT admin is refused.
    @RequireCapability(UserCapability.PLATFORM_OPERATIONS)
    public ResponseEntity<byte[]> bundle(HttpServletRequest request) throws IOException {
        AuthenticatedPrincipal principal = context.resolvePrincipal(request);
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        bundles.write(zip);
        audit.recordSuccess(principal.tenantId(), principal.actorId(), AuditAction.DIAGNOSTIC_BUNDLE_DOWNLOADED, "Support",
                "diagnostic-bundle", context.resolveCorrelationId(request), "Diagnostic bundle downloaded");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("lexavault-diagnostic-bundle.zip").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(zip.toByteArray());
    }

    static CheckState overall(List<CheckResult> results) {
        if (results.stream().anyMatch(r -> r.state() == CheckState.DOWN)) return CheckState.DOWN;
        return results.stream().anyMatch(r -> r.state() == CheckState.HAVING_PROBLEMS) ? CheckState.HAVING_PROBLEMS
                : CheckState.WORKING;
    }

    public record StatusResponse(String overall, List<CheckView> checks, List<FailureView> failures) {
    }

    public record CheckView(String name, String group, String state, String code, String cause, String whatToDo,
                            boolean required, Instant checkedAt) {
        static CheckView of(CheckResult r) {
            boolean working = r.state() == CheckState.WORKING;
            // Task 0263 (owner 6 Dec 18:46): the reading service in plain business words, what it means and what to
            // do; no engine name, no page counts (those are internal).
            // Task 0330 (a): the vision model and the page layout reader in the same plain words.
            String[] plain = switch (r.name()) {
                case ReadingServiceCheck.NAME -> new String[] {READING_DOWN_MEANS, READING_DOWN_TO_DO};
                case ModelServerCheck.VISION_NAME -> new String[] {VISION_DOWN_MEANS, VISION_DOWN_TO_DO};
                case ReadingServiceCheck.LAYOUT_NAME -> new String[] {LAYOUT_DOWN_MEANS, LAYOUT_DOWN_TO_DO};
                default -> new String[] {r.cause(), r.fix()};
            };
            return new CheckView(r.name(), r.group(), r.state().name(), r.code().code(),
                    working ? null : plain[0], working ? null : plain[1], r.requiredAtStartup(), r.checkedAt());
        }

        static final String READING_DOWN_MEANS = "The reading service is not answering. Documents kept being processed,"
                + " checked and redacted; nothing is waiting.";
        static final String READING_DOWN_TO_DO = "Restart the LexaVault reading service. Contact support if it keeps"
                + " happening.";
        static final String VISION_DOWN_MEANS = "The image AI is not answering. Documents that need it are sent to a"
                + " person; none is passed unchecked.";
        static final String VISION_DOWN_TO_DO = "Check that the AI server runs and offers the image model. Contact support"
                + " if it keeps happening.";
        static final String LAYOUT_DOWN_MEANS = "The table layout reader is not answering. Documents kept being"
                + " processed, checked and redacted; tables are read line by line.";
        static final String LAYOUT_DOWN_TO_DO = "Restart the LexaVault reading service with table layout on. Contact"
                + " support if it keeps happening.";
    }

    public record FailureView(Instant at, String code, String reference, String cause, String whatToDo) {
        static FailureView of(PlatformError e) {
            return new FailureView(e.at(), e.code().code(), e.reference(), e.cause(), e.fix());
        }
    }
}
