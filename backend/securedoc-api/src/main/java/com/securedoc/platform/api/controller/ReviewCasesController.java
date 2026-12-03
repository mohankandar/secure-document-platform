package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.port.out.ReviewCaseQueue.ReviewCase;
import com.securedoc.platform.application.review.service.ReviewCasesService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Task 0186 (with 0158, LV-025): the cases in Review, 50 a page in the Review order (Urgent, Normal, Low; the oldest
 * case first), each with its open findings and whether its field check waits, plus the true totals and the place of
 * the next page. Ids and counts only; the open case's findings come from {@code GET /review-items?packageId=}.
 */
@RestController
@RequestMapping("/api/v1/review-cases")
public class ReviewCasesController {
    private final ReviewCasesService service;
    private final RequestContextResolver contextResolver;

    public ReviewCasesController(ReviewCasesService service, RequestContextResolver contextResolver) {
        this.service = service;
        this.contextResolver = contextResolver;
    }

    @GetMapping
    @RequireCapability(UserCapability.MANUAL_REVIEW)
    public ResponseEntity<ReviewCasesResponse> list(@RequestParam(required = false) String after,
                                                    HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        ReviewCasesService.ReviewCasesPage page = service.list(principal.tenantId(), after);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ReviewCasesResponse(
                page.cases().stream().map(ReviewCaseResponse::of).toList(),
                page.totals().cases(), page.totals().openFindings(), page.totals().fieldChecks(),
                page.next().orElse(null)));
    }

    public record ReviewCasesResponse(List<ReviewCaseResponse> cases, int totalCases, int totalFindings,
                                      int totalFieldChecks, String next) {
    }

    public record ReviewCaseResponse(String packageId, String priority, int openFindings, boolean fieldCheckHeld) {
        static ReviewCaseResponse of(ReviewCase c) {
            return new ReviewCaseResponse(c.packageId().toString(), c.priority().name(), c.openFindings(),
                    c.fieldCheckHeld());
        }
    }
}
