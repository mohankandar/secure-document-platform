package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.port.in.GetPackageQuery;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.domain.identity.PackageId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0104: a case's history of batches (owner 2026-11-26 15:22): for every batch the date, the source and per file
 * whether it was processed (as which version) or skipped as an exact copy; and whether the files of earlier batches had
 * been deleted when it came. Ids and outcomes only, never a file name or a value: the screen shows each document by the
 * name the case already shows. Only for whoever may open the case (the same check as the case itself).
 */
@RestController
@RequestMapping("/api/v1/packages")
public class CaseBatchHistoryController {

    private final GetPackageQuery packages;
    private final CaseBatchStore batches;
    private final RequestContextResolver contextResolver;

    public CaseBatchHistoryController(GetPackageQuery packages, CaseBatchStore batches, RequestContextResolver contextResolver) {
        this.packages = Objects.requireNonNull(packages);
        this.batches = Objects.requireNonNull(batches);
        this.contextResolver = Objects.requireNonNull(contextResolver);
    }

    public record FileResponse(String outcome, String rule, String documentId, Integer version, String replacesDocumentId) {}

    public record BatchResponse(int number, String source, Instant receivedAt, String state, boolean earlierFilesDeleted,
                                int processed, int skipped, List<FileResponse> files) {}

    @GetMapping("/{packageId}/batches")
    @RequireCapability(UserCapability.DASHBOARD_ACCESS)
    @Transactional(readOnly = true)
    public ResponseEntity<List<BatchResponse>> history(@PathVariable String packageId, HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        PackageId id = PackageId.of(UUID.fromString(packageId));
        packages.execute(id, principal); // refuses a case this person may not open, as the case itself does
        return ResponseEntity.ok(batches.history(principal.tenantId(), id).stream().map(b -> {
            List<FileResponse> files = b.files().stream().map(f -> new FileResponse(f.outcome(), f.rule(),
                    f.documentId() == null ? null : f.documentId().toString(), f.version(),
                    f.replacesDocumentId() == null ? null : f.replacesDocumentId().toString())).toList();
            int skipped = (int) files.stream().filter(f -> "SKIPPED_IDENTICAL".equals(f.outcome())).count();
            return new BatchResponse(b.number(), b.source(), b.receivedAt(), b.state(), b.earlierFilesDeleted(),
                    files.size() - skipped, skipped, files);
        }).toList());
    }
}
