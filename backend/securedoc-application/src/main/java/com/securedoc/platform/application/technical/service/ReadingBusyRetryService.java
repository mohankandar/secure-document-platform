package com.securedoc.platform.application.technical.service;

import com.securedoc.platform.application.exception.ApplicationException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.in.RetryTechnicalFailureUseCase;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ProcessingIncidentRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.technical.command.RetryTechnicalFailureCommand;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.processing.ProcessingIncident;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Task 0297 (4) (design chat 9 Dec 02:30, R11): after an overnight batch, IT retries every case that stopped because the
 * text reader was too busy (LV-PRC-012) since a time, in one step. The count is shown first; the retry refuses when the
 * count has changed since (look again); each case is retried once through the existing per-case retry (TECHNICAL_RETRY),
 * nothing else changes; one audit line for the whole step besides each case's own.
 */
public final class ReadingBusyRetryService {

    /** At most this many cases in one step; more → choose a later time (never a silent cut). */
    public static final int MOST = 1000;
    static final String REASON = TechnicalFailureCode.READING_SERVICE_BUSY.name();

    /** The cases a retry would take: still stopped, and stopped last as too busy. */
    public record Preview(Instant since, List<PackageId> cases, boolean more) {
        public int count() {
            return cases.size();
        }
    }

    public record Result(int retried, int notRetried) { }

    private final ProcessingIncidentRepository incidents;
    private final PackageRepository packages;
    private final RetryTechnicalFailureUseCase retry;
    private final AuditService audit;
    private final Clock clock;

    public ReadingBusyRetryService(ProcessingIncidentRepository incidents, PackageRepository packages,
                                   RetryTechnicalFailureUseCase retry, AuditService audit, Clock clock) {
        this.incidents = Objects.requireNonNull(incidents);
        this.packages = Objects.requireNonNull(packages);
        this.retry = Objects.requireNonNull(retry);
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    public Preview preview(TenantId tenantId, Instant since) {
        Objects.requireNonNull(tenantId);
        if (since == null) throw new ValidationException("Choose since when to retry");
        if (since.isAfter(clock.instant())) throw new ValidationException("The time is in the future");
        List<ProcessingIncident> found = incidents.findByReasonCodeSince(tenantId, REASON, since, MOST + 1);
        Set<PackageId> seen = new LinkedHashSet<>();
        for (ProcessingIncident incident : found) seen.add(incident.packageId());
        List<PackageId> cases = new ArrayList<>();
        for (PackageId packageId : seen) {
            boolean stopped = packages.findByIdAndTenantId(packageId, tenantId)
                    .map(p -> p.status() == PackageStatus.FAILED).orElse(false);
            // Stopped last as too busy: a case retried since and stopped for another reason is not this step's.
            boolean lastBusy = incidents.findLatestByPackageIdAndTenantId(packageId, tenantId)
                    .map(i -> REASON.equals(i.reasonCode())).orElse(false);
            if (stopped && lastBusy) cases.add(packageId);
        }
        boolean more = found.size() > MOST;
        return new Preview(since, List.copyOf(cases), more);
    }

    /**
     * Retries the cases {@link #preview} shows, when there are exactly {@code expectedCount} (what the person saw).
     * A case that can no longer be retried (someone retried it meanwhile) is counted, never fails the rest.
     */
    public Result retryAll(TenantId tenantId, ActorId actorId, Instant since, int expectedCount,
                           CorrelationId correlationId) {
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(correlationId);
        Preview preview = preview(tenantId, since);
        if (preview.more()) {
            throw new ValidationException("More than " + MOST + " cases: choose a later time and retry in parts");
        }
        if (preview.count() != expectedCount) {
            throw new ValidationException("The number of cases has changed: look again before retrying");
        }
        int retried = 0;
        int notRetried = 0;
        for (PackageId packageId : preview.cases()) {
            try {
                retry.execute(new RetryTechnicalFailureCommand(packageId, tenantId, actorId, correlationId));
                retried++;
            } catch (ApplicationException cannot) {
                notRetried++;
            }
        }
        audit.recordSuccess(tenantId, actorId, AuditAction.READING_BUSY_RETRY_REQUESTED, "Tenant", tenantId.toString(),
                correlationId, "lvCode=LV-PRC-012 since=" + since + " cases=" + preview.count() + " retried=" + retried
                        + " notRetried=" + notRetried);
        return new Result(retried, notRetried);
    }
}
