package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.ProductAuthorizationPolicy;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.casefields.check.CaseFieldCheckDecisions;
import com.securedoc.platform.application.casefields.check.CaseFieldCheckPages;
import com.securedoc.platform.application.casefields.check.CaseFieldCheckService;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.port.in.GetPackageQuery;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ReviewPageRenderPort;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0107: the case-field check before export, in Review (owner-approved screen "Review · case-field mismatch"). The
 * check is read again from the documents when the screen opens; values are sent only to whoever may open the case, and a
 * sensitive field's values only to those who may see sensitive case fields.
 */
@RestController
public class CaseFieldCheckController {

    private final CaseFieldCheckService checks;
    private final CaseFieldCheckDecisions decisions;
    private final CaseFieldCheckPages pages;
    private final CaseFieldCheckStore store;
    private final GetPackageQuery packageQuery;
    private final PackageRepository packages;
    private final PackageLifecycleService lifecycle;
    private final ProductAuthorizationPolicy authorization;
    private final RequestContextResolver contextResolver;

    public CaseFieldCheckController(CaseFieldCheckService checks, CaseFieldCheckDecisions decisions,
                                    CaseFieldCheckPages pages, CaseFieldCheckStore store, GetPackageQuery packageQuery,
                                    PackageRepository packages, PackageLifecycleService lifecycle,
                                    ProductAuthorizationPolicy authorization, RequestContextResolver contextResolver) {
        this.checks = Objects.requireNonNull(checks);
        this.decisions = Objects.requireNonNull(decisions);
        this.pages = Objects.requireNonNull(pages);
        this.store = Objects.requireNonNull(store);
        this.packageQuery = Objects.requireNonNull(packageQuery);
        this.packages = Objects.requireNonNull(packages);
        this.lifecycle = Objects.requireNonNull(lifecycle);
        this.authorization = Objects.requireNonNull(authorization);
        this.contextResolver = Objects.requireNonNull(contextResolver);
    }

    /** @param nextStep APPROVAL when the entity approves before delivery, else EXPORT */
    /** Task 0268 part 5: {@code otherCase}, the other open case the Primary field's printed value belongs to, else null. */
    public record CheckResponse(String state, int batchNumber, String nextStep, List<CaseFieldCheckService.FieldView> fields,
                                List<CaseFieldCheckService.DocumentView> documents, String otherCase) { }

    public record DecisionRequest(String choice, Map<String, String> values, String reason, Boolean confirmMove) { }

    public record DecisionResponse(String kind, String otherCaseId, boolean resumed) { }

    /** The cases of the entity whose check waits for a person (the Review queue counts them). */
    @GetMapping("/api/v1/case-field-checks/held")
    @RequireCapability(UserCapability.MANUAL_REVIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<List<String>> held(HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(store.held(principal.tenantId()).stream().map(PackageId::toString).toList());
    }

    @GetMapping("/api/v1/packages/{packageId}/case-field-check")
    @RequireCapability(UserCapability.MANUAL_REVIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<CheckResponse> check(@PathVariable String packageId, HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        PackageId id = PackageId.of(UUID.fromString(packageId));
        packageQuery.execute(id, principal); // refuses a case this person may not open, as the case itself does
        DocumentPackage pkg = packages.findByIdAndTenantId(id, principal.tenantId()).orElseThrow();
        if (pkg.businessRecordId().isEmpty()) return ResponseEntity.notFound().build();
        boolean seesSensitive = authorization.has(principal, UserCapability.CASE_FIELD_SENSITIVE_VIEW);
        return checks.view(principal.tenantId(), id, pkg.businessRecordId().get(), seesSensitive)
                .map(v -> ResponseEntity.ok(new CheckResponse(v.state(), v.batchNumber(),
                        lifecycle.requiresFinalApproval(id, principal.tenantId()) ? "APPROVAL" : "EXPORT",
                        v.fields(), v.documents(),
                        decisions.otherCaseFor(principal.tenantId(), id, pkg.businessRecordId().get(), v.fields())
                                .map(PackageId::toString).orElse(null))))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/api/v1/packages/{packageId}/case-field-check/decision")
    @RequireCapability(UserCapability.FINDING_DECISION)
    @Transactional
    public ResponseEntity<DecisionResponse> decide(@PathVariable String packageId, @RequestBody DecisionRequest body,
                                                   HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        CorrelationId correlationId = contextResolver.resolveCorrelationId(request);
        PackageId id = PackageId.of(UUID.fromString(packageId));
        packageQuery.execute(id, principal);
        CaseFieldCheckDecisions.Choice choice;
        try {
            choice = CaseFieldCheckDecisions.Choice.valueOf(Objects.requireNonNullElse(body.choice(), ""));
        } catch (IllegalArgumentException unknown) {
            throw new ValidationException(LvErrorCode.REV_002, "Choose Save or Keep as entered");
        }
        DocumentPackage pkg = packages.findByIdAndTenantId(id, principal.tenantId()).orElseThrow();
        if (!authorization.has(principal, UserCapability.CASE_FIELD_SENSITIVE_VIEW)) {
            // A sensitive field is decided only by someone who may see its value.
            boolean sensitiveHeld = pkg.businessRecordId()
                    .flatMap(r -> checks.view(principal.tenantId(), id, r, false))
                    .map(v -> v.fields().stream().anyMatch(f -> f.hidden() && com.securedoc.platform.domain.casefield
                            .check.CaseFieldTextCheck.Outcome.valueOf(f.outcome()).holds()))
                    .orElse(false);
            if (sensitiveHeld) {
                throw new ValidationException(LvErrorCode.REV_002,
                        "A sensitive case field needs a person who may see sensitive case fields");
            }
        }
        CaseFieldCheckDecisions.Outcome outcome = decisions.decide(principal, id, choice, body.values(), body.reason(),
                Boolean.TRUE.equals(body.confirmMove()), correlationId);
        return ResponseEntity.ok(new DecisionResponse(outcome.kind().name(),
                outcome.otherCase() == null ? null : outcome.otherCase().toString(), outcome.resumed()));
    }

    /**
     * Task 0156 (D20): where a field's value stands on one page of a document's redacted copy, as boxes the page viewer
     * draws (fractions of the page), while the check waits for a person. A sensitive field's place only for those who
     * may see sensitive case fields.
     */
    @GetMapping("/api/v1/packages/{packageId}/case-field-check/marks")
    @RequireCapability(UserCapability.MANUAL_REVIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<List<com.securedoc.platform.application.port.out.PdfValueBoxesPort.Box>> marks(
            @PathVariable String packageId, @RequestParam String documentId, @RequestParam int page,
            @RequestParam String field, HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        PackageId id = PackageId.of(UUID.fromString(packageId));
        packageQuery.execute(id, principal);
        DocumentPackage pkg = packages.findByIdAndTenantId(id, principal.tenantId()).orElseThrow();
        if (pkg.businessRecordId().isEmpty()) return ResponseEntity.notFound().build();
        boolean seesSensitive = authorization.has(principal, UserCapability.CASE_FIELD_SENSITIVE_VIEW);
        boolean hiddenField = checks.view(principal.tenantId(), id, pkg.businessRecordId().get(), seesSensitive)
                .map(v -> v.fields().stream().anyMatch(f -> f.key().equals(field) && f.hidden()))
                .orElse(true);
        if (hiddenField) return ResponseEntity.ok(List.of());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pages.marks(principal.tenantId(), id,
                pkg.businessRecordId().get(), DocumentId.of(UUID.fromString(documentId)), page, field));
    }

    /** One page of a document's redacted copy (never the original), while the check waits for a person. */
    @GetMapping(value = "/api/v1/packages/{packageId}/case-field-check/page", produces = MediaType.IMAGE_PNG_VALUE)
    @RequireCapability(UserCapability.MANUAL_REVIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> page(@PathVariable String packageId, @RequestParam String documentId,
                                       @RequestParam int page, HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        PackageId id = PackageId.of(UUID.fromString(packageId));
        packageQuery.execute(id, principal);
        ReviewPageRenderPort.RenderedPage rendered = pages.page(principal.tenantId(), id,
                DocumentId.of(UUID.fromString(documentId)), page);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(rendered.mimeType()))
                .header("X-Review-Image-Width", Integer.toString(rendered.pixelWidth()))
                .header("X-Review-Image-Height", Integer.toString(rendered.pixelHeight()))
                .body(rendered.content());
    }
}
