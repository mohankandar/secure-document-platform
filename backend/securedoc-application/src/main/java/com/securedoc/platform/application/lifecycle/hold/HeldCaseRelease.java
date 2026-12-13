package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.application.lifecycle.service.PackageLifecycleService;
import com.securedoc.platform.application.port.out.PackageProcessingDispatcher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.processing.command.TriggerPackageProcessingCommand;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Task 0361: after a delivery hold is lifted, every case waiting at Pending final approval that no longer needs
 * approval (no hold covers it, and its entity's policy does not ask, or this cycle was approved) goes on, once: back
 * to processing and triggered, which queues its export or releases its held export job (task 0357). Cases whose entity
 * asks for approval stay for their approver. Every waiting case is reached (a keyset walk, no cap).
 */
public final class HeldCaseRelease implements Consumer<CorrelationId> {

    static final ActorId SYSTEM = ActorId.of(new UUID(0L, 0L));
    static final int PAGE = 200;

    private static final Logger log = LoggerFactory.getLogger(HeldCaseRelease.class);

    private final PackageRepository packages;
    private final PackageLifecycleService lifecycle;
    private final PackageProcessingDispatcher dispatcher;
    private final AuditService audit;

    public HeldCaseRelease(PackageRepository packages, PackageLifecycleService lifecycle,
                           PackageProcessingDispatcher dispatcher, AuditService audit) {
        this.packages = Objects.requireNonNull(packages);
        this.lifecycle = Objects.requireNonNull(lifecycle);
        this.dispatcher = Objects.requireNonNull(dispatcher);
        this.audit = Objects.requireNonNull(audit);
    }

    @Override
    public void accept(CorrelationId correlationId) {
        PackageId after = null;
        int released = 0;
        int waiting = 0;
        while (true) {
            List<DocumentPackage> page = packages.findByStatusAfter(PackageStatus.PENDING_FINAL_APPROVAL, after, PAGE);
            for (DocumentPackage pkg : page) {
                after = pkg.id();
                try {
                    if (release(pkg, correlationId)) released++;
                    else waiting++;
                } catch (RuntimeException failed) {
                    // One case that can't go on never stops the others; it stays held (fail closed).
                    waiting++;
                    log.warn("HELD_CASE_NOT_RELEASED package={} reason={}", pkg.id(), failed.getClass().getSimpleName());
                }
            }
            if (page.size() < PAGE) break;
        }
        log.info("HELD_CASES_RELEASED released={} stillWaiting={}", released, waiting);
    }

    private boolean release(DocumentPackage pkg, CorrelationId correlationId) {
        if (lifecycle.requiresFinalApproval(pkg.id(), pkg.tenantId())) return false;
        pkg.resumeAfterFinalApproval();
        if (!packages.changeStatus(pkg, Set.of(PackageStatus.PENDING_FINAL_APPROVAL))) return false;
        audit.recordSuccess(pkg.tenantId(), SYSTEM, AuditAction.DELIVERY_HOLD_LIFTED, "DocumentPackage",
                pkg.id().toString(), correlationId, "Case released: delivery hold lifted");
        dispatcher.dispatch(TriggerPackageProcessingCommand.of(pkg.id(), pkg.tenantId(), SYSTEM, correlationId));
        return true;
    }
}
