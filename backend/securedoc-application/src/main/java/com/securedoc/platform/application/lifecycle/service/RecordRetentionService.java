package com.securedoc.platform.application.lifecycle.service;

import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.application.port.out.WorkRecordsPort;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Keeps the records about the work (cases, audit, intake; never document content, which goes within days) for each
 * entity's own retention years, set by its Business admin (1 to 30, 7 when not set), and erases them after, through the
 * erase log. Once a day per server: the lifecycle maintenance runs on one server at a time. Per entity, the cases due
 * go first (a few hundred a day at most, the rest the next day), then the audit and intake rows older than the cutoff.
 * A case whose files were never purged, such as one waiting for IT, is never due. A case that fails is skipped and tried
 * again the next day; any other failure stops only that entity's erasing for the day.
 */
public class RecordRetentionService {
    private static final Logger log = LoggerFactory.getLogger(RecordRetentionService.class);
    static final Duration BETWEEN_RUNS = Duration.ofDays(1);
    static final int MAX_CASES_PER_RUN = 500;
    /** The rule named in the erase log and the audit rows. */
    public static final String RULE = "record-retention";

    private final WorkRecordsPort records;
    private final TenantLifecyclePolicyRepository policies;
    private final ErasurePort erasure;
    private Instant lastRun;

    public RecordRetentionService(WorkRecordsPort records, TenantLifecyclePolicyRepository policies, ErasurePort erasure) {
        this.records = Objects.requireNonNull(records);
        this.policies = Objects.requireNonNull(policies);
        this.erasure = Objects.requireNonNull(erasure);
    }

    /** What one run erased: cases, and entities whose older audit and intake rows went. */
    public record Erased(int cases, int entities) {
    }

    public synchronized Erased run(Instant now) {
        if (lastRun != null && now.isBefore(lastRun.plus(BETWEEN_RUNS))) return new Erased(0, 0);
        lastRun = now;
        ErasurePort.Reason reason = ErasurePort.Reason.rule(RULE);
        int cases = 0;
        int entities = 0;
        for (TenantId tenant : records.entities()) {
            try {
                Instant cutoff = records.cutoff(years(tenant));
                List<PackageId> due = records.dueCases(tenant, cutoff, MAX_CASES_PER_RUN - cases);
                for (PackageId packageId : due) {
                    try {
                        erasure.eraseCaseRecords(tenant, packageId, cutoff, reason);
                        cases++;
                    } catch (RuntimeException failed) {
                        // One case that can't go never holds back the others; it is tried again the next day.
                        log.warn("CASE_RECORDS_NOT_ERASED tenantId={} packageId={} type={}", tenant.value(), packageId.value(),
                                failed.getClass().getSimpleName());
                    }
                }
                WorkRecordsPort.Due left = records.due(tenant, cutoff);
                if (left.auditRows() > 0 || left.intakeRows() > 0) {
                    // At most about one run's rows of each kind, all of them before the run's own cutoff.
                    Instant upTo = records.batchCutoff(tenant, cutoff);
                    if (upTo.isAfter(cutoff)) throw new IllegalStateException("a run's cutoff is never later than the entity's");
                    erasure.eraseWorkRecordsBefore(tenant, upTo, reason);
                    entities++;
                }
            } catch (RuntimeException failed) {
                log.warn("RECORD_RETENTION_FAILED tenantId={} type={}", tenant.value(), failed.getClass().getSimpleName());
            }
        }
        return new Erased(cases, entities);
    }

    /** What would be due if the entity kept its records this many years: shown before a Business admin saves fewer. */
    public WorkRecordsPort.Due due(TenantId tenant, int years) {
        if (years < TenantLifecyclePolicy.MIN_RECORD_RETENTION_YEARS || years > TenantLifecyclePolicy.MAX_RECORD_RETENTION_YEARS) {
            throw new IllegalArgumentException("Records about the work are kept 1 to 30 years");
        }
        return records.due(tenant, records.cutoff(years));
    }

    /** The entity's years; an entity that never saved its keep times has the default. */
    public int years(TenantId tenant) {
        return policies.findByTenantId(tenant).map(TenantLifecyclePolicy::recordRetentionYears)
                .orElse(TenantLifecyclePolicy.DEFAULT_RECORD_RETENTION_YEARS);
    }
}
