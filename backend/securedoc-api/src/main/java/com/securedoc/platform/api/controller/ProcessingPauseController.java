package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.processing.service.AiServerOutage;
import com.securedoc.platform.application.processing.service.StagedProcessingService;
import com.securedoc.platform.api.security.UserCapability;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Task 0116: the Cases banner while processing waits for the AI servers ("Processing paused since 21:40: AI server
 * unreachable · 37 cases waiting"). The time, a reason code and the entity's own count only.
 */
@RestController
@RequestMapping("/api/v1/operations")
public class ProcessingPauseController {

    /** @param pausedSince null while nothing waits */
    public record ProcessingPauseResponse(Instant pausedSince, String reasonCode, int casesWaiting) { }

    private final StagedProcessingService staged;
    private final PipelineJobRepository jobs;
    private final RequestContextResolver contextResolver;

    public ProcessingPauseController(StagedProcessingService staged, PipelineJobRepository jobs,
                                     RequestContextResolver contextResolver) {
        this.staged = staged;
        this.jobs = jobs;
        this.contextResolver = contextResolver;
    }

    @GetMapping("/processing-pause")
    @RequireCapability(UserCapability.DASHBOARD_ACCESS)
    public ResponseEntity<ProcessingPauseResponse> pause(HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        // Task 0142: a storage outage stops every stage, so it is told first; its code says which (LV-SYS-002, or
        // LV-SYS-016 in the seconds after a restart).
        Instant storageSince = staged.storageWorkPausedSince().orElse(null);
        if (storageSince != null) {
            return ResponseEntity.ok(new ProcessingPauseResponse(storageSince,
                    com.securedoc.platform.domain.error.LvErrorCode.SYS_016.code().equals(staged.storageOutageCode())
                            ? "STORAGE_NODES_SETTLING" : "STORAGE_UNAVAILABLE",
                    jobs.countCasesWaiting(principal.tenantId(),
                            com.securedoc.platform.application.processing.service.StorageOutage.WAITING_FOR_STORAGE)));
        }
        Instant since = staged.aiWorkPausedSince().orElse(null);
        if (since == null) return ResponseEntity.ok(new ProcessingPauseResponse(null, null, 0));
        return ResponseEntity.ok(new ProcessingPauseResponse(since, "AI_SERVER_UNREACHABLE",
                jobs.countCasesWaiting(principal.tenantId(), AiServerOutage.WAITING_FOR_AI_SERVER)));
    }
}
