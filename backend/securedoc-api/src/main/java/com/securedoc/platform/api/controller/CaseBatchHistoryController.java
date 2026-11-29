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

    private com.securedoc.platform.application.intake.batch.CaseVersionLinks links;

    public CaseBatchHistoryController(GetPackageQuery packages, CaseBatchStore batches, RequestContextResolver contextResolver) {
        this.packages = Objects.requireNonNull(packages);
        this.batches = Objects.requireNonNull(batches);
        this.contextResolver = Objects.requireNonNull(contextResolver);
    }

    /** Task 0124. Optional so the controller's tests need no audit (then linking is refused). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setLinks(com.securedoc.platform.application.intake.batch.CaseVersionLinks links) {
        this.links = links;
    }

    /** @param possibleVersionOf task 0124: for a possible version, the latest version of the document it may follow */
    public record FileResponse(String outcome, String rule, String documentId, Integer version, String replacesDocumentId,
                               String possibleVersionOf) {}

    public record LinkResponse(String documentId, int version, String replacesDocumentId) {}

    /**
     * Task 0124, "Link as new version": a possible version (same name as a document of the case, other bytes, no id)
     * becomes that document's next version. Whoever decides findings may do it, on a case they may open.
     */
    @org.springframework.web.bind.annotation.PostMapping("/{packageId}/documents/{documentId}/link-as-version")
    @RequireCapability(UserCapability.FINDING_DECISION)
    @Transactional
    public ResponseEntity<LinkResponse> linkAsVersion(@PathVariable String packageId, @PathVariable String documentId,
                                                      HttpServletRequest request) {
        AuthenticatedPrincipal principal = contextResolver.resolvePrincipal(request);
        PackageId id = PackageId.of(UUID.fromString(packageId));
        var kase = packages.execute(id, principal); // refuses a case this person may not open
        if (links == null) throw new IllegalStateException("Linking versions is not set up");
        var linked = links.link(principal, id, kase.status(), UUID.fromString(documentId),
                contextResolver.resolveCorrelationId(request));
        return ResponseEntity.ok(new LinkResponse(linked.documentId().toString(), linked.version(),
                linked.replacesDocumentId().toString()));
    }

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
                    f.replacesDocumentId() == null ? null : f.replacesDocumentId().toString(),
                    f.possibleVersionOf() == null ? null : f.possibleVersionOf().toString())).toList();
            int skipped = (int) files.stream().filter(f -> "SKIPPED_IDENTICAL".equals(f.outcome())).count();
            return new BatchResponse(b.number(), b.source(), b.receivedAt(), b.state(), b.earlierFilesDeleted(),
                    files.size() - skipped, skipped, files);
        }).toList());
    }
}
