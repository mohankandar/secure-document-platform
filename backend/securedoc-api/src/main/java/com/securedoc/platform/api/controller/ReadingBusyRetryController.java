package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.technical.service.ReadingBusyRetryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Task 0297 (4): Support › "Retry every case stopped with LV-PRC-012 since …" (IT Admin: TECHNICAL_RETRY). GET counts,
 * POST retries exactly the counted cases (refused when the count has changed).
 */
@RestController
@RequestMapping("/api/v1/technical-exceptions/reading-busy")
public class ReadingBusyRetryController {
    private final ReadingBusyRetryService service;
    private final RequestContextResolver contextResolver;

    public ReadingBusyRetryController(ReadingBusyRetryService service, RequestContextResolver contextResolver) {
        this.service = Objects.requireNonNull(service);
        this.contextResolver = Objects.requireNonNull(contextResolver);
    }

    @GetMapping
    @RequireCapability(UserCapability.TECHNICAL_RETRY)
    public ResponseEntity<Map<String, Object>> count(@RequestParam("since") String since, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        var preview = service.preview(principal.tenantId(), instant(since));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("since", preview.since().toString());
        body.put("count", preview.count());
        body.put("more", preview.more());
        body.put("lvCode", "LV-PRC-012");
        return ResponseEntity.ok(body);
    }

    public record RetryRequest(String since, Integer expectedCount) { }

    @PostMapping("/retry")
    @RequireCapability(UserCapability.TECHNICAL_RETRY)
    public ResponseEntity<Map<String, Object>> retry(@RequestBody RetryRequest body, HttpServletRequest request) {
        if (body == null || body.expectedCount() == null) throw new ValidationException("Give the number of cases shown");
        var principal = contextResolver.resolvePrincipal(request);
        var result = service.retryAll(principal.tenantId(), principal.actorId(), instant(body.since()),
                body.expectedCount(), contextResolver.resolveCorrelationId(request));
        return ResponseEntity.accepted().body(Map.of("retried", result.retried(), "notRetried", result.notRetried()));
    }

    private static Instant instant(String text) {
        try {
            return Instant.parse(Objects.requireNonNull(text));
        } catch (DateTimeParseException | NullPointerException wrong) {
            throw new ValidationException("Give the time as an ISO instant, for example 2026-12-09T05:00:00Z");
        }
    }
}
