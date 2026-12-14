package com.securedoc.platform.application.intake.external;

import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ExternalIntakeRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.intake.ExternalIntake;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Owns expiry and protected-binary cleanup for incomplete external machine intakes.
 * Metadata and audit history are intentionally retained.
 */
public final class ExternalIntakeMaintenanceService {
    private final ExternalIntakeRepository externalIntakeRepository;
    private final PackageRepository packageRepository;
    private final ArtifactRepository artifactRepository;
    private final ErasurePort erasure;
    private final AuditService auditService;
    private final Clock clock;

    public ExternalIntakeMaintenanceService(ExternalIntakeRepository externalIntakeRepository,
                                            PackageRepository packageRepository,
                                            ArtifactRepository artifactRepository,
                                            ErasurePort erasure,
                                            AuditService auditService) {
        this(externalIntakeRepository, packageRepository, artifactRepository, erasure, auditService,
                Clock.systemUTC());
    }

    ExternalIntakeMaintenanceService(ExternalIntakeRepository externalIntakeRepository,
                                     PackageRepository packageRepository,
                                     ArtifactRepository artifactRepository,
                                     ErasurePort erasure,
                                     AuditService auditService,
                                     Clock clock) {
        this.externalIntakeRepository = Objects.requireNonNull(externalIntakeRepository);
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.artifactRepository = Objects.requireNonNull(artifactRepository);
        this.erasure = Objects.requireNonNull(erasure);
        this.auditService = Objects.requireNonNull(auditService);
        this.clock = Objects.requireNonNull(clock);
    }

    /** Expires one intake if its fixed completion deadline has passed and attempts cleanup. */
    public boolean expireIfDue(ExternalIntake intake, ActorId actorId, CorrelationId correlationId) {
        Objects.requireNonNull(intake);
        Instant now = Instant.now(clock);
        if (!intake.expireIfDue(now)) return false;

        externalIntakeRepository.save(intake);
        packageRepository.findByIdAndTenantId(intake.packageId(), intake.tenantId()).ifPresent(pkg -> {
            if (pkg.status() == PackageStatus.CREATED) {
                pkg.cancel();
                packageRepository.save(pkg);
                closedByCancel(pkg, actorId, correlationId);
            }
        });
        auditService.recordSuccess(intake.tenantId(), actorId, AuditAction.EXTERNAL_INTAKE_EXPIRED,
                "ExternalIntake", intake.packageId().toString(), correlationId,
                "Incomplete external intake expired: received=" + intake.receivedCount() + "/" + intake.expectedCount());
        attemptCleanup(intake, actorId, correlationId);
        return true;
    }

    /** Task 0102: hides a refused attempt's case from the dashboard. Without it the case is only cancelled. */
    private com.securedoc.platform.application.port.out.PackageDashboardVisibilityPort dashboardVisibility;

    public ExternalIntakeMaintenanceService withDashboardVisibility(
            com.securedoc.platform.application.port.out.PackageDashboardVisibilityPort dashboardVisibility) {
        this.dashboardVisibility = Objects.requireNonNull(dashboardVisibility);
        return this;
    }

    /**
     * Task 0102 (owner test U3): a polled case is all or nothing. When one of its files is refused for good the attempt
     * ends now: its case is hidden from the dashboard first, then cancelled (kept for reports), and the files already
     * stored are erased as at expiry. Each step can be repeated, so a crash between them is finished by the next refusal
     * or by the cleanup retry.
     */
    public boolean refuseNow(ExternalIntake intake, ActorId actorId, CorrelationId correlationId, String lvCode) {
        Objects.requireNonNull(intake);
        Instant now = Instant.now(clock);
        packageRepository.findByIdAndTenantId(intake.packageId(), intake.tenantId()).ifPresent(pkg -> {
            if (pkg.status() != PackageStatus.CREATED) return;
            if (dashboardVisibility != null) dashboardVisibility.hide(pkg.id(), pkg.tenantId(), actorId, now);
            pkg.cancel();
            packageRepository.save(pkg);
            closedByCancel(pkg, actorId, correlationId);
        });
        if (!intake.refuse(now)) return false;
        externalIntakeRepository.save(intake);
        auditService.recordSuccess(intake.tenantId(), actorId, AuditAction.EXTERNAL_INTAKE_EXPIRED,
                "ExternalIntake", intake.packageId().toString(), correlationId,
                "Refused at intake: code=" + lvCode + ", received=" + intake.receivedCount() + "/" + intake.expectedCount());
        attemptCleanup(intake, actorId, correlationId);
        return true;
    }

    private com.securedoc.platform.application.intake.batch.HeldBatchJoiner held;

    /** Task 0104: also joins the held machine intakes whose contract's case was busy, once it is free. */
    /** Task 0154: a cancelled case is closed like a rejected one (its files follow the keep settings from the cancel). */
    private com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases;

    public ExternalIntakeMaintenanceService withCancelledCases(com.securedoc.platform.application.lifecycle.service.CancelledCases cancelledCases) {
        this.cancelledCases = java.util.Objects.requireNonNull(cancelledCases);
        return this;
    }

    private void closedByCancel(DocumentPackage pkg, com.securedoc.platform.domain.identity.ActorId actor,
                                CorrelationId correlationId) {
        if (cancelledCases != null) cancelledCases.cancelled(pkg.id(), pkg.tenantId(), actor, correlationId);
    }

    public ExternalIntakeMaintenanceService withHeldBatches(com.securedoc.platform.application.intake.batch.HeldBatchJoiner held) {
        this.held = Objects.requireNonNull(held);
        return this;
    }

    /**
     * Task 0104: held intakes whose documents have all arrived and whose contract's case was busy join it now, if it is
     * free. Each one on its own: a failure leaves it waiting for the next pass.
     *
     * @return how many joined (or were refused as all received before, or became the contract's own case)
     */
    public int joinWaiting(int limit, ActorId actorId, CorrelationId correlationId) {
        if (held == null) return 0;
        int done = 0;
        for (var waiting : held.waiting(limit)) {
            try {
                var intake = externalIntakeRepository.findByTenantIdAndPackageId(waiting.tenantId(), waiting.holding());
                if (intake.isEmpty()) continue;
                java.util.Map<com.securedoc.platform.domain.identity.DocumentId, String> sourceIds = new java.util.HashMap<>();
                intake.get().documents().stream().filter(d -> d.received())
                        .forEach(d -> sourceIds.put(d.receivedDocumentId(), d.externalSourceDocumentId()));
                var principal = com.securedoc.platform.application.context.AuthenticatedPrincipal.of(actorId,
                        waiting.tenantId(), "case-batch-join", java.util.Set.of("PLATFORM_OPERATIONS_ADMIN"));
                var outcome = held.complete(principal, waiting.holding(), intake.get().channel().name(), sourceIds,
                        correlationId);
                if (outcome != com.securedoc.platform.application.intake.batch.HeldBatchJoiner.Outcome.WAITING) done++;
            } catch (RuntimeException e) {
                auditService.recordFailure(waiting.tenantId(), actorId, AuditAction.EXTERNAL_INTAKE_ACCEPTED,
                        "ExternalIntake", waiting.holding().toString(), correlationId,
                        "Held documents could not join the contract's case yet; retried later: "
                                + com.securedoc.platform.application.error.LvErrorCodes.auditDetail(
                                com.securedoc.platform.domain.error.LvErrorCode.SYS_007, e.getClass().getSimpleName(), null));
            }
        }
        return done;
    }

    /** Expires due intakes and retries cleanup for already-expired intakes whose prior cleanup failed. */
    public MaintenanceResult maintainDue(int limit, ActorId actorId, CorrelationId correlationId) {
        int expired = 0;
        int cleaned = 0;
        Instant now = Instant.now(clock);
        for (ExternalIntake intake : externalIntakeRepository.findAwaitingExpiredBefore(now, limit)) {
            if (expireIfDue(intake, actorId, correlationId)) {
                expired++;
                if (intake.cleanupCompletedAt() != null) cleaned++;
            }
        }
        for (ExternalIntake intake : externalIntakeRepository.findExpiredCleanupPending(limit)) {
            if (intake.cleanupCompletedAt() == null && attemptCleanup(intake, actorId, correlationId)) cleaned++;
        }
        joinWaiting(limit, actorId, correlationId);
        return new MaintenanceResult(expired, cleaned);
    }

    private boolean attemptCleanup(ExternalIntake intake, ActorId actorId, CorrelationId correlationId) {
        if (intake.cleanupCompletedAt() != null) return true;
        try {
            for (var manifestDocument : intake.documents()) {
                if (!manifestDocument.received()) continue;
                for (Artifact artifact : artifactRepository.findByDocumentIdAndTenantId(
                        manifestDocument.receivedDocumentId(), intake.tenantId())) {
                    if (artifact.status() == ArtifactStatus.DELETED) continue;
                    erasure.eraseArtifact(artifact, ErasurePort.Reason.rule("intake-expired"));
                }
            }
            intake.markCleanupCompleted(Instant.now(clock));
            externalIntakeRepository.save(intake);
            auditService.recordSuccess(intake.tenantId(), actorId, AuditAction.EXTERNAL_INTAKE_CLEANED,
                    "ExternalIntake", intake.packageId().toString(), correlationId,
                    "Expired incomplete intake protected binaries cleaned; metadata retained");
            return true;
        } catch (RuntimeException ex) {
            auditService.recordFailure(intake.tenantId(), actorId, AuditAction.EXTERNAL_INTAKE_CLEANED,
                    "ExternalIntake", intake.packageId().toString(), correlationId,
                    "Expired incomplete intake cleanup failed; cleanup remains retryable: " + com.securedoc.platform.application.error.LvErrorCodes.auditDetail(com.securedoc.platform.domain.error.LvErrorCode.SYS_007,
                            ex.getClass().getSimpleName(), null));
            return false;
        }
    }

    public record MaintenanceResult(int expiredIntakes, int cleanedIntakes) { }
}
