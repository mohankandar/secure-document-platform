package com.securedoc.platform.infrastructure.operations;

import com.securedoc.platform.application.operations.model.DashboardColumnDefinition;
import com.securedoc.platform.application.operations.model.DashboardIdentifierValue;
import com.securedoc.platform.application.operations.model.DashboardItem;
import com.securedoc.platform.application.operations.model.DashboardOverview;
import com.securedoc.platform.application.operations.model.DashboardPage;
import com.securedoc.platform.application.operations.model.DashboardStage;
import com.securedoc.platform.application.compliance.SensitiveTypeNames;
import com.securedoc.platform.application.operations.TimeSavedRule;
import com.securedoc.platform.application.operations.model.OperationalReportSnapshot;
import com.securedoc.platform.application.operations.model.ReportScope;
import com.securedoc.platform.application.port.out.OperationsReadPort;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import com.securedoc.platform.application.port.out.EntityTimeZonePort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PostgreSQL/JPA read adapter for the Unit 23 shared dashboard and compact operational reports.
 * It intentionally queries structured operational tables rather than parsing audit/log text.
 */
@Component
public class JpaOperationsReadAdapter implements OperationsReadPort {

    @PersistenceContext
    private EntityManager entityManager;

    /** Task 0058: the entity's time zone, whose days the trend counts. */
    private EntityTimeZonePort zones = EntityTimeZonePort.NONE;

    @Autowired(required = false)
    void useEntityTimeZones(EntityTimeZonePort zones) {
        this.zones = zones;
    }

    private java.util.function.BiFunction<TenantId, String, List<UUID>> sensitiveSearch = (tenant, term) -> List.of();

    @Autowired(required = false)
    void useCaseFields(com.securedoc.platform.application.casefields.CaseFieldService caseFields) {
        this.sensitiveSearch = caseFields::findSensitive;
    }

    @Override
    public DashboardPage loadDashboard(TenantId tenantId, DashboardStage stage, String search,
                                       int offset, int limit, String sortField, boolean descending) {
        UUID tenant = tenantId.value();
        DashboardOverview overview = loadOverview(tenant, true);
        List<DashboardColumnDefinition> columns = loadColumns(tenant);

        // Task 0061: records whose sensitive field holds exactly this (the dashboard is for the roles that see the values).
        List<UUID> sensitive = search == null || search.isBlank() ? List.of() : sensitiveSearch.apply(tenantId, search);
        String where = " p.tenant_id = :tenant and p.dashboard_hidden_at is null " + stageClause(stage)
                + (search == null || search.isBlank() ? "" : searchClause(sensitive));

        // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
        Query countQuery = entityManager.createNativeQuery("select count(*) from document_packages p where " + where); // nosemgrep
        bindCommon(countQuery, tenant, search, sensitive);
        long totalItems = number(countQuery.getSingleResult());

        String sql = """
                select p.id, p.business_record_id, p.package_type, p.status,
                       (select count(*) from documents d where d.package_id=p.id and d.tenant_id=p.tenant_id) as document_count,
                       coalesce(pl.successful_export_cycles,0), pl.last_exported_at,
                       pl.original_delete_at, pl.technical_hold_until,
                       p.created_at, p.updated_at
                  from document_packages p
                  left join package_lifecycles pl on pl.package_id=p.id and pl.tenant_id=p.tenant_id
                 where %s
                 order by %s %s, p.id desc
                """.formatted(where, orderExpression(sortField), descending ? "desc" : "asc");

        // Hardening (task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
        Query query = entityManager.createNativeQuery(sql); // nosemgrep
        bindCommon(query, tenant, search, sensitive);
        query.setFirstResult(offset);
        query.setMaxResults(limit);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        Map<UUID, List<DashboardIdentifierValue>> identifiers = loadIdentifiers(tenant, rows, columns);
        List<DashboardItem> items = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            UUID packageId = uuid(row[0]);
            UUID businessRecordId = row[1] == null ? null : uuid(row[1]);
            String status = string(row[3]);
            items.add(new DashboardItem(
                    packageId,
                    string(row[2]),
                    status,
                    mapStage(status),
                    attention(status),
                    businessRecordId == null ? List.of() : identifiers.getOrDefault(businessRecordId, List.of()),
                    integer(row[4]),
                    integer(row[5]),
                    instant(row[6]),
                    instant(row[7]),
                    instant(row[8]),
                    instant(row[9]),
                    instant(row[10])
            ));
        }
        return new DashboardPage(overview, columns, items, totalItems, offset, limit);
    }

    @Override
    public OperationalReportSnapshot loadReports(TenantId tenantId, Instant now, Instant from, Instant to,
                                                  String source, String outcome) {
        return loadReports(tenantId, now, from, to, source, outcome, ReportScope.EVERYTHING);
    }

    @Override
    public OperationalReportSnapshot loadReports(TenantId tenantId, Instant now, Instant from, Instant to,
                                                  String packageType, String outcome, ReportScope scope) {
        CaseFilter source = new CaseFilter(packageType, scope);
        UUID tenant = tenantId.value();
        DashboardOverview overview = loadReportOverview(tenant, source, outcome);
        long seconds = Math.max(1L, to.getEpochSecond() - from.getEpochSecond());
        Instant previousFrom = from.minusSeconds(seconds);
        String sourceClause = sourceClause("p", source);
        String outcomeClause = outcomeClause("p", outcome);

        Object[] periodVolumes = periodVolumes(tenant, from, to, source, outcome);
        Object[] previousVolumes = periodVolumes(tenant, previousFrom, from, source, outcome);

        Query durationQuery = entityManager.createNativeQuery("""
                select extract(epoch from (f.first_delivered_at-f.received_at))/3600.0
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.received_at>=:from and f.received_at<:to
                   and f.first_delivered_at is not null%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(durationQuery, tenant, from, to, source);
        List<?> durationRows = durationQuery.getResultList();
        List<Double> durations = durationRows.stream().map(r -> ((Number) row(r)[0]).doubleValue()).sorted().toList();

        Query automationQuery = entityManager.createNativeQuery("""
                select count(*),
                       coalesce(sum(case when f.reviewed_flag then 1 else 0 end),0)
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.first_delivered_at>=:from and f.first_delivered_at<:to%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(automationQuery, tenant, from, to, source);
        Object[] automation = row(automationQuery.getSingleResult());

        Query activeProcessingQuery = entityManager.createNativeQuery("""
                select f.active_processing_seconds/3600.0
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.received_at>=:from and f.received_at<:to
                   and f.active_processing_seconds>0%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(activeProcessingQuery, tenant, from, to, source);
        List<?> activeProcessingRows = activeProcessingQuery.getResultList();
        List<Double> activeProcessingDurations = activeProcessingRows.stream()
                .map(r -> ((Number) row(r)[0]).doubleValue())
                .sorted().toList();

        Query reviewTimingQuery = entityManager.createNativeQuery("""
                select
                  extract(epoch from (f.first_review_started_at-f.first_review_created_at))/3600.0 review_wait_hours,
                  extract(epoch from (f.first_review_completed_at-f.first_review_started_at))/3600.0 review_handling_hours
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.received_at>=:from and f.received_at<:to%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(reviewTimingQuery, tenant, from, to, source);
        @SuppressWarnings("unchecked")
        List<Object[]> reviewTimingRows = reviewTimingQuery.getResultList();
        List<Double> reviewWaitDurations = reviewTimingRows.stream().map(r -> r[0])
                .filter(java.util.Objects::nonNull).map(v -> ((Number) v).doubleValue())
                .filter(v -> v >= 0).sorted().toList();
        List<Double> reviewHandlingDurations = reviewTimingRows.stream().map(r -> r[1])
                .filter(java.util.Objects::nonNull).map(v -> ((Number) v).doubleValue())
                .filter(v -> v >= 0).sorted().toList();

        Query backlogQuery = entityManager.createNativeQuery("""
                select count(*),
                       coalesce(sum(case when status in ('PENDING_REVIEW','IN_REVIEW','PENDING_FINAL_APPROVAL','FAILED') then 1 else 0 end),0),
                       coalesce(extract(epoch from (:now-min(created_at)))/3600.0,0)
                  from document_packages p
                 where p.tenant_id=:tenant and p.dashboard_hidden_at is null and p.status not in ('COMPLETED','REJECTED','CANCELLED')%s%s
                """.formatted(sourceClause, outcomeClause));
        bindCurrent(backlogQuery, tenant, now, source);
        Object[] backlog = row(backlogQuery.getSingleResult());

        Query backlogAgingQuery = entityManager.createNativeQuery("""
                select
                  coalesce(sum(case when :now-p.created_at < interval '1 hour' then 1 else 0 end),0),
                  coalesce(sum(case when :now-p.created_at >= interval '1 hour' and :now-p.created_at < interval '4 hours' then 1 else 0 end),0),
                  coalesce(sum(case when :now-p.created_at >= interval '4 hours' and :now-p.created_at < interval '24 hours' then 1 else 0 end),0),
                  coalesce(sum(case when :now-p.created_at >= interval '24 hours' and :now-p.created_at < interval '72 hours' then 1 else 0 end),0),
                  coalesce(sum(case when :now-p.created_at >= interval '72 hours' then 1 else 0 end),0),
                  coalesce(extract(epoch from (:now-min(p.created_at)))/3600.0,0)
                  from document_packages p
                 where p.tenant_id=:tenant and p.dashboard_hidden_at is null and p.status not in ('COMPLETED','REJECTED','CANCELLED')%s%s
                """.formatted(sourceClause, outcomeClause));
        bindCurrent(backlogAgingQuery, tenant, now, source);
        Object[] backlogAging = row(backlogAgingQuery.getSingleResult());

        Query channelsQuery = entityManager.createNativeQuery("""
                select count(*),
                       coalesce(sum(case when package_type='MANUAL_UPLOAD' then 1 else 0 end),0),
                       coalesce(sum(case when package_type='API_SUBMISSION' then 1 else 0 end),0),
                       coalesce(sum(case when package_type='FOLDER_INTAKE' then 1 else 0 end),0),
                       coalesce(sum(case when package_type='SCANNER_INTAKE' then 1 else 0 end),0)
                  from reporting_package_facts f where tenant_id=:tenant and f.received_at>=:from and f.received_at<:to%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(channelsQuery, tenant, from, to, source);
        Object[] channels = row(channelsQuery.getSingleResult());

        Object[] observations = row(entityManager.createNativeQuery("""
                select
                  (select count(*) from (
                     select distinct on (source_reference) status, visible_after
                       from intake_observations
                      where tenant_id=:tenant
                      order by source_reference, updated_at desc
                   ) latest where latest.status='WAITING_FOR_TRIGGER' and latest.visible_after <= :now),
                  (select count(*) from intake_observations where tenant_id=:tenant and status='DUPLICATE'),
                  (select count(*) from intake_observations where tenant_id=:tenant and status='REJECTED')
                """).setParameter("tenant", tenant).setParameter("now", now).getSingleResult());

        Query exportQuery = entityManager.createNativeQuery("""
                select coalesce(sum(case when f.first_delivered_at is not null then 1 else 0 end),0),
                       coalesce(sum(f.successful_export_cycles),0)
                  from reporting_package_facts f
                 where f.tenant_id=:tenant%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindTenantAndSource(exportQuery, tenant, source);
        Object[] export = row(exportQuery.getSingleResult());

        Instant due = now.plusSeconds(24L * 60L * 60L);
        Query retentionQuery = entityManager.createNativeQuery("""
                select
                  coalesce(sum(case when pl.original_purged_at is null and pl.original_delete_at > :now and pl.original_delete_at <= :due then 1 else 0 end),0),
                  coalesce(sum(case when pl.redacted_purged_at is null and pl.redacted_delete_at > :now and pl.redacted_delete_at <= :due then 1 else 0 end),0),
                  coalesce(sum(case when pl.purged_at is null and pl.successful_export_cycles=0 and pl.technical_hold_until > :now and pl.technical_hold_until <= :due then 1 else 0 end),0),
                  coalesce(sum(case when pl.purged_at is not null then 1 else 0 end),0),
                  coalesce(sum(case when pl.original_purged_at is null and pl.original_delete_at is not null and pl.original_delete_at < :now then 1 else 0 end),0),
                  coalesce(sum(case when pl.redacted_purged_at is null and pl.redacted_delete_at is not null and pl.redacted_delete_at < :now then 1 else 0 end),0)
                  from package_lifecycles pl
                  join document_packages p on p.id=pl.package_id and p.tenant_id=pl.tenant_id
                 where pl.tenant_id=:tenant%s%s
                """.formatted(sourceClause, outcomeClause));
        bindTenantAndSource(retentionQuery, tenant, source);
        retentionQuery.setParameter("due", due).setParameter("now", now);
        Object[] retention = row(retentionQuery.getSingleResult());

        // The days of the entity's time zone (task 0058), each from its own start to the next day's: 23 or 25 hours long where
        // the clocks change. Without a zone the database session's days, as before.
        String zone = zones.effective(tenantId).map(java.time.ZoneId::getId).orElse("");
        Query trendQuery = entityManager.createNativeQuery("""
                select lower_bound,
                       (select count(*) from reporting_package_facts f where f.tenant_id=:tenant
                         and f.received_at>=lower_bound and f.received_at<upper_bound%s%s),
                       (select count(*) from reporting_package_facts f where f.tenant_id=:tenant
                         and f.first_delivered_at>=lower_bound and f.first_delivered_at<upper_bound%s%s)
                  from (select local_day at time zone z.name as lower_bound,
                               (local_day + interval '1 day') at time zone z.name as upper_bound
                          from (select coalesce(nullif(cast(:zone as text), ''), current_setting('TimeZone')) as name) z,
                               generate_series(date_trunc('day', cast(:from as timestamptz) at time zone z.name),
                                   date_trunc('day', (cast(:to as timestamptz) - interval '1 second') at time zone z.name),
                                   interval '1 day') local_day) days
                 order by lower_bound
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome),
                        sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(trendQuery, tenant, from, to, source);
        trendQuery.setParameter("zone", zone);
        @SuppressWarnings("unchecked")
        List<Object[]> trendRows = trendQuery.getResultList();
        List<OperationalReportSnapshot.TrendPoint> trend = trendRows.stream().map(r ->
                new OperationalReportSnapshot.TrendPoint(instant(r[0]), number(r[1]), number(r[2]))).toList();

        Query reprocessQuery = entityManager.createNativeQuery("""
                select count(distinct ev.package_id)
                  from reporting_package_events ev
                  join reporting_package_facts f on f.tenant_id=ev.tenant_id and f.package_id=ev.package_id
                 where ev.tenant_id=:tenant and ev.event_type='REPROCESS_REQUESTED'
                   and ev.occurred_at>=:from and ev.occurred_at<:to%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(reprocessQuery, tenant, from, to, source);
        long reprocessedPackages = number(reprocessQuery.getSingleResult());

        long batches = number(periodVolumes[0]);
        long completed = number(periodVolumes[3]);
        long delivered = number(periodVolumes[4]);
        long periodIntakeDelivered = number(periodVolumes[5]);
        long reviewed = number(automation[1]);
        long deliveredSample = number(automation[0]);
        long documents = number(periodVolumes[1]);
        long pages = number(periodVolumes[2]);

        Object[] reportingSettings = reportingSettings(tenant);
        int deliveryTargetMinutes = ((Number) reportingSettings[0]).intValue();
        double deliveryTargetPercent = ((Number) reportingSettings[1]).doubleValue();
        double straightThroughTargetPercent = ((Number) reportingSettings[2]).doubleValue();
        int reviewWaitTargetMinutes = ((Number) reportingSettings[3]).intValue();
        int reviewWaitTargetPercent = ((Number) reportingSettings[4]).intValue();
        double minutesPerPage = ((Number) reportingSettings[5]).doubleValue();

        // U024 step 0: "No review needed" is "Handled without a person", by the one rule in ReportingCaseRules.
        OperationalReportSnapshot.TimeSaved timeSaved = timeSaved(tenant, from, to, source, outcome, minutesPerPage);
        long straightThrough = timeSaved.casesNoPerson();

        Query deliverySlaQuery = entityManager.createNativeQuery("""
                select count(*) filter (where f.first_delivered_at is not null and f.first_delivered_at<:to),
                       count(*) filter (where f.first_delivered_at is not null and f.first_delivered_at<:to
                           and extract(epoch from (f.first_delivered_at-f.received_at)) <= :deliveryTargetSeconds)
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.received_at>=:from and f.received_at<:to%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(deliverySlaQuery, tenant, from, to, source);
        deliverySlaQuery.setParameter("deliveryTargetSeconds", deliveryTargetMinutes * 60L);
        Object[] deliverySla = row(deliverySlaQuery.getSingleResult());
        long deliveryEligible = number(deliverySla[0]);
        long deliveryWithinTarget = number(deliverySla[1]);

        Query reviewSlaQuery = entityManager.createNativeQuery("""
                select count(*) filter (where f.first_review_created_at is not null and f.first_review_started_at is not null),
                       count(*) filter (where f.first_review_created_at is not null and f.first_review_started_at is not null
                           and extract(epoch from (f.first_review_started_at-f.first_review_created_at)) <= :reviewTargetSeconds)
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.received_at>=:from and f.received_at<:to%s%s
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(reviewSlaQuery, tenant, from, to, source);
        reviewSlaQuery.setParameter("reviewTargetSeconds", reviewWaitTargetMinutes * 60L);
        Object[] reviewSla = row(reviewSlaQuery.getSingleResult());
        long reviewEligible = number(reviewSla[0]);
        long reviewWithinTarget = number(reviewSla[1]);

        List<OperationalReportSnapshot.DimensionBreakdown> dimensions = dimensionBreakdowns(tenant, from, to, source, outcome);

        return new OperationalReportSnapshot(
                now,
                new OperationalReportSnapshot.Period(from, to, previousFrom, from, source.packageType(), outcome),
                new OperationalReportSnapshot.Executive(
                        batches, number(previousVolumes[0]), number(periodVolumes[1]), number(periodVolumes[2]),
                        completed, number(previousVolumes[3]), delivered, number(previousVolumes[4]),
                        periodIntakeDelivered, number(previousVolumes[5]),
                        percent(completed, batches), percent(delivered, batches), percent(periodIntakeDelivered, batches), percentile(durations, .50),
                        percentile(durations, .95), percent(straightThrough, deliveredSample),
                        percent(reviewed, number(automation[0])), number(backlog[0]), number(backlog[1]),
                        ((Number) backlog[2]).doubleValue(), trend),
                new OperationalReportSnapshot.Intake(
                        number(channels[0]), number(channels[1]), number(channels[2]), number(channels[3]), number(channels[4]),
                        includeObservations(source, outcome) ? number(observations[0]) : 0,
                        includeObservations(source, outcome) ? number(observations[1]) : 0,
                        includeObservations(source, outcome) ? number(observations[2]) : 0),
                processingWithWaitingForIt(tenantId, now, overview),
                new OperationalReportSnapshot.Export(number(export[0]), number(export[1]), overview.needsApproval()),
                new OperationalReportSnapshot.Retention(
                        number(retention[0]), number(retention[1]), number(retention[2]), number(retention[3]),
                        number(retention[4]), number(retention[5])),
                new OperationalReportSnapshot.Timing(
                        percentile(durations, .50), percentile(durations, .95),
                        percentile(activeProcessingDurations, .50), percentile(activeProcessingDurations, .95),
                        percentile(reviewWaitDurations, .50), percentile(reviewHandlingDurations, .50),
                        durations.size(), activeProcessingDurations.size(),
                        reviewWaitDurations.size(), reviewHandlingDurations.size()),
                new OperationalReportSnapshot.Backlog(
                        number(backlogAging[0]), number(backlogAging[1]), number(backlogAging[2]),
                        number(backlogAging[3]), number(backlogAging[4]), ((Number) backlogAging[5]).doubleValue()),
                new OperationalReportSnapshot.Usage(
                        batches, documents, pages, batches == 0 ? 0 : documents * 1.0 / batches,
                        batches == 0 ? 0 : pages * 1.0 / batches, reviewed, straightThrough, reprocessedPackages),
                new OperationalReportSnapshot.ServiceLevel(
                        deliveryTargetMinutes, deliveryTargetPercent, percent(deliveryWithinTarget, deliveryEligible),
                        deliveryEligible, Math.max(0, deliveryEligible - deliveryWithinTarget),
                        straightThroughTargetPercent, percent(straightThrough, deliveredSample),
                        reviewWaitTargetMinutes, reviewWaitTargetPercent, percent(reviewWithinTarget, reviewEligible),
                        reviewEligible, Math.max(0, reviewEligible - reviewWithinTarget)),
                dimensions,
                timeSaved
        );
    }

    /** Task 0154: scans waiting for IT (not known until the scanner's service is connected). */
    private com.securedoc.platform.application.port.out.ScanAttentionPort scans =
            com.securedoc.platform.application.port.out.ScanAttentionPort.NOT_KNOWN;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void scans(com.securedoc.platform.application.port.out.ScanAttentionPort scans) {
        if (scans != null) this.scans = scans;
    }

    /**
     * Task 0154 (owner 30 Nov 2026): the report line "Waiting for IT": the entity's cases that wait for IT now (the same
     * cases as the daily "Stuck cases" summary: an export stopped for IT, or a failure with an open problem, not closed
     * and not deleted), each once, and the oldest wait; plus the scans waiting for IT when their count is known.
     */
    private OperationalReportSnapshot.Processing processingWithWaitingForIt(TenantId tenantId, Instant now,
                                                                         DashboardOverview overview) {
        Query waiting = entityManager.createNativeQuery(WAITING_FOR_IT_SQL).setParameter("tenant", tenantId.value());
        Object[] row = row(waiting.getSingleResult());
        long cases = number(row[0]);
        double oldestHours = hoursSince(row[1], now);
        var scanWait = scans.waiting(tenantId);
        Long scanCount = scanWait.map(com.securedoc.platform.application.port.out.ScanAttentionPort.Waiting::count).orElse(null);
        double scanOldest = scanWait.map(w -> w.oldest() == null ? 0.0 : hoursSince(w.oldest(), now)).orElse(0.0);
        return new OperationalReportSnapshot.Processing(
                overview.processing(), overview.needsReview(), overview.needsApproval(), overview.exported(),
                overview.technicalAttention(), overview.rejected(), cases, oldestHours, scanCount, scanOldest,
                scans.anyScanner(tenantId));
    }

    static final String WAITING_FOR_IT_SQL = """
            select count(distinct w.package_id), min(w.since) from (
              select package_id, coalesce(first_failed_at, updated_at) as since from pipeline_jobs
               where tenant_id = :tenant and stage in ('EXPORT', 'SPLIT_EXPORT', 'SPLIT_STORE_EXPORT') and status = 'NEEDS_IT'
                 and last_lv_code is not null
              union all
              select i.package_id, i.first_observed_at from processing_incidents i
                join document_packages p on p.id = i.package_id and p.tenant_id = i.tenant_id
                left join package_lifecycles l on l.package_id = p.id
               where i.tenant_id = :tenant and i.status not in ('RESOLVED', 'AUTO_CLOSED') and p.status = 'FAILED'
                 and l.technical_hold_until is null and l.purged_at is null
            ) w
            """;

    private static double hoursSince(Object at, Instant now) {
        Instant since = at instanceof java.sql.Timestamp t ? t.toInstant()
                : at instanceof java.time.OffsetDateTime o ? o.toInstant()
                : at instanceof Instant i ? i : null;
        if (since == null || since.isAfter(now)) return 0.0;
        return java.time.Duration.between(since, now).toMinutes() / 60.0;
    }

    private Object[] reportingSettings(UUID tenant) {
        Query query = entityManager.createNativeQuery("""
                select delivery_target_minutes, delivery_target_percent,
                       straight_through_target_percent, review_wait_target_minutes, review_wait_target_percent,
                       minutes_per_page
                  from reporting_tenant_settings where tenant_id=:tenant
                """).setParameter("tenant", tenant);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        if (rows.isEmpty()) return new Object[]{240, 95.0, 90.0, 60, 80, TimeSavedRule.DEFAULT_MINUTES_PER_PAGE};
        return rows.get(0);
    }

    /**
     * Task 0020 B1. The delivered set is Reports' "Delivered": facts first delivered in [from, to), with the same
     * source and outcome filters. A case was handled without a person by {@link ReportingCaseRules#NO_PERSON}; Reports'
     * "No review needed" is the same number (U024 step 0).
     * Columns: cases, cases with no person, pages, documents, pages in cases with no person.
     */
    static final String TIME_SAVED_CASES_SQL = """
            with delivered as (
                select f.package_id, f.page_count, f.document_count, {NO_PERSON} as no_person
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.first_delivered_at>=:from and f.first_delivered_at<:to%s%s
            )
            select count(*),
                   coalesce(sum(case when no_person then 1 else 0 end),0),
                   coalesce(sum(page_count),0),
                   coalesce(sum(document_count),0),
                   coalesce(sum(case when no_person then page_count else 0 end),0)
              from delivered
            """.replace("{NO_PERSON}", ReportingCaseRules.NO_PERSON);

    /**
     * Task 0020 B1: findings in the same delivered cases that were redacted, decided by a person or automatically:
     * status CONFIRMED, or REDACTED (a confirmed finding becomes REDACTED once its redaction is applied). Rows:
     * entity type and count.
     */
    static final String TIME_SAVED_ITEMS_SQL = """
            select fi.entity_type, count(*)
              from reporting_package_facts f
              join documents d on d.package_id=f.package_id and d.tenant_id=f.tenant_id
              join findings fi on fi.document_id=d.id and fi.tenant_id=f.tenant_id
             where f.tenant_id=:tenant and f.first_delivered_at>=:from and f.first_delivered_at<:to%s%s
               and fi.status in ('CONFIRMED','REDACTED')
             group by fi.entity_type
            """;

    private OperationalReportSnapshot.TimeSaved timeSaved(UUID tenant, Instant from, Instant to, CaseFilter source,
                                                          String outcome, double minutesPerPage) {
        Query casesQuery = entityManager.createNativeQuery(TIME_SAVED_CASES_SQL.formatted(
                sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(casesQuery, tenant, from, to, source);
        Object[] cases = row(casesQuery.getSingleResult());
        Query itemsQuery = entityManager.createNativeQuery(TIME_SAVED_ITEMS_SQL.formatted(
                sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(itemsQuery, tenant, from, to, source);
        @SuppressWarnings("unchecked")
        List<Object[]> itemRows = itemsQuery.getResultList();
        long items = 0;
        java.util.TreeSet<String> names = new java.util.TreeSet<>(SensitiveTypeNames.order());
        for (Object[] r : itemRows) {
            items += number(r[1]);
            names.add(string(r[0]));
        }
        long delivered = number(cases[0]);
        long noPerson = number(cases[1]);
        long pagesNoPerson = number(cases[4]);
        return new OperationalReportSnapshot.TimeSaved(delivered, noPerson,
                TimeSavedRule.percentRoundedDown(noPerson, delivered), number(cases[2]), number(cases[3]), items,
                names.stream().map(SensitiveTypeNames::name).distinct().toList(),
                pagesNoPerson, minutesPerPage, TimeSavedRule.minutesSaved(pagesNoPerson, minutesPerPage));
    }

    private static final String LEGACY_DIMENSION_VALUE = "Legacy / Unmapped";
    private static final String UNKNOWN_DIMENSION_VALUE = "Not provided / Unknown";

    private List<OperationalReportSnapshot.DimensionBreakdown> dimensionBreakdowns(
            UUID tenant, Instant from, Instant to, CaseFilter source, String outcome) {
        Query definitionQuery = entityManager.createNativeQuery("""
                select rd.dimension_key, rd.dimension_label, array_to_string(bid.options, chr(10)), rd.display_order
                  from reporting_dimension_definitions rd
                  join fld_field_definition bid
                    on bid.entity_uuid=rd.tenant_id and bid.product_code='LEXAVAULT'
                   and lower(bid.field_key)=lower(rd.dimension_key)
                 where rd.tenant_id=:tenant and rd.enabled_flag=true
                 order by rd.display_order, rd.dimension_label
                """).setParameter("tenant", tenant);
        @SuppressWarnings("unchecked")
        List<Object[]> definitionRows = definitionQuery.getResultList();
        if (definitionRows.isEmpty()) return List.of();

        Query query = entityManager.createNativeQuery("""
                with normalized_dimension_rows as (
                    select rd.dimension_key,
                           rd.dimension_label,
                           rd.display_order,
                           case
                             when d.dimension_value is null
                               then cast(:unknownValue as varchar)
                             when d.dimension_value = any(coalesce(bid.options, cast(array[] as text[])))
                               then d.dimension_value
                             else cast(:legacyValue as varchar)
                           end as normalized_value,
                           f.received_at,
                           f.first_delivered_at
                      from reporting_dimension_definitions rd
                      join fld_field_definition bid
                        on bid.entity_uuid=rd.tenant_id and bid.product_code='LEXAVAULT'
                       and lower(bid.field_key)=lower(rd.dimension_key)
                      join reporting_package_facts f
                        on f.tenant_id=rd.tenant_id
                      left join reporting_package_dimensions d
                        on d.tenant_id=f.tenant_id and d.package_id=f.package_id
                       and d.dimension_key=rd.dimension_key
                     where rd.tenant_id=:tenant and rd.enabled_flag=true
                       and f.received_at>=:from and f.received_at<:to%s%s
                )
                select dimension_key,
                       max(dimension_label),
                       normalized_value,
                       count(*),
                       coalesce(sum(case when first_delivered_at is not null and first_delivered_at<:to then 1 else 0 end),0),
                       percentile_cont(0.5) within group (order by extract(epoch from (first_delivered_at-received_at))/3600.0)
                           filter (where first_delivered_at is not null and first_delivered_at<:to),
                       min(display_order)
                  from normalized_dimension_rows
                 group by dimension_key, normalized_value
                 order by min(display_order), normalized_value
                """.formatted(sourceClause("f", source), outcomeClause("f", outcome)));
        bindReport(query, tenant, from, to, source);
        query.setParameter("legacyValue", LEGACY_DIMENSION_VALUE);
        query.setParameter("unknownValue", UNKNOWN_DIMENSION_VALUE);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();

        Map<String, Map<String, OperationalReportSnapshot.DimensionValue>> actual = new LinkedHashMap<>();
        for (Object[] r : rows) {
            String key = string(r[0]);
            long packages = number(r[3]);
            long delivered = number(r[4]);
            double median = r[5] == null ? 0 : ((Number) r[5]).doubleValue();
            actual.computeIfAbsent(key, ignored -> new LinkedHashMap<>()).put(string(r[2]),
                    new OperationalReportSnapshot.DimensionValue(string(r[2]), packages, delivered,
                            percent(delivered, packages), Math.round(median * 1000.0) / 1000.0));
        }

        List<OperationalReportSnapshot.DimensionBreakdown> result = new ArrayList<>();
        for (Object[] definition : definitionRows) {
            String key = string(definition[0]);
            String label = string(definition[1]);
            List<String> allowedValues = allowedDimensionValues(definition[2]);
            Map<String, OperationalReportSnapshot.DimensionValue> observed = actual.getOrDefault(key, Map.of());
            boolean hasLegacy = observed.containsKey(LEGACY_DIMENSION_VALUE);
            boolean hasUnknown = observed.containsKey(UNKNOWN_DIMENSION_VALUE);
            int specialRows = (hasLegacy ? 1 : 0) + (hasUnknown ? 1 : 0);
            int allowedLimit = Math.max(0, 12 - specialRows);
            List<OperationalReportSnapshot.DimensionValue> values = new ArrayList<>();
            for (String allowed : allowedValues) {
                if (values.size() >= allowedLimit) break;
                values.add(observed.getOrDefault(allowed,
                        new OperationalReportSnapshot.DimensionValue(allowed, 0, 0, 0, 0)));
            }
            if (hasLegacy) values.add(observed.get(LEGACY_DIMENSION_VALUE));
            if (hasUnknown) values.add(observed.get(UNKNOWN_DIMENSION_VALUE));
            result.add(new OperationalReportSnapshot.DimensionBreakdown(key, label, values));
        }
        return result;
    }

    private static List<String> allowedDimensionValues(Object encodedAllowedValues) {
        if (encodedAllowedValues == null) return List.of();
        return java.util.Arrays.stream(encodedAllowedValues.toString().split("\n", -1))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    private Object[] periodVolumes(UUID tenant, Instant from, Instant to, CaseFilter source, String outcome) {
        String factSource = sourceClause("f", source);
        String factOutcome = outcomeClause("f", outcome);
        String deliveredSource = sourceClause("df", source);
        String deliveredOutcome = outcomeClause("df", outcome);
        Query query = entityManager.createNativeQuery("""
                select count(*),
                       coalesce(sum(f.document_count),0),
                       coalesce(sum(f.page_count),0),
                       coalesce(sum(case when f.status='COMPLETED' then 1 else 0 end),0),
                       (select count(*) from reporting_package_facts df
                         where df.tenant_id=:tenant and df.first_delivered_at>=:from and df.first_delivered_at<:to%s%s),
                       coalesce(sum(case when f.first_delivered_at is not null and f.first_delivered_at<:to then 1 else 0 end),0)
                  from reporting_package_facts f
                 where f.tenant_id=:tenant and f.received_at>=:from and f.received_at<:to%s%s
                """.formatted(deliveredSource, deliveredOutcome, factSource, factOutcome));
        query.setParameter("tenant", tenant).setParameter("from", from).setParameter("to", to);
        source.bind(query);
        return row(query.getSingleResult());
    }

    private static void bindReport(Query query, UUID tenant, Instant from, Instant to, CaseFilter source) {
        query.setParameter("tenant", tenant).setParameter("from", from).setParameter("to", to);
        source.bind(query);
    }

    private static void bindCurrent(Query query, UUID tenant, Instant now, CaseFilter source) {
        bindTenantAndSource(query, tenant, source);
        query.setParameter("now", now);
    }

    private static void bindTenantAndSource(Query query, UUID tenant, CaseFilter source) {
        query.setParameter("tenant", tenant);
        source.bind(query);
    }

    /** Task 0081: how a case came in, and its source system and level. */
    private record CaseFilter(String packageType, ReportScope scope) {
        void bind(Query query) {
            if (!"ALL".equals(packageType)) query.setParameter("source", packageType);
            if (!scope.everySource()) query.setParameter("sourceSystem", scope.sourceSystem());
            if (!scope.everyLevel()) query.setParameter("levelRank", ReportCaseSql.levelRank(scope));
        }
    }

    /** {@code alias}: p for document_packages, else a reporting_package_facts row. */
    private static String sourceClause(String alias, CaseFilter source) {
        return ("ALL".equals(source.packageType()) ? "" : " and " + alias + ".package_type=:source")
                + ReportCaseSql.clause(source.scope(), alias, alias + ("p".equals(alias) ? ".id" : ".package_id"));
    }

    private static String outcomeClause(String alias, String outcome) {
        return switch (outcome) {
            case "PROCESSING" -> " and " + alias + ".status in ('CREATED','SUBMITTED','PROCESSING','APPROVED','VAULTED')";
            case "NEEDS_REVIEW" -> " and " + alias + ".status in ('PENDING_REVIEW','IN_REVIEW')";
            case "NEEDS_APPROVAL" -> " and " + alias + ".status='PENDING_FINAL_APPROVAL'";
            case "COMPLETED" -> " and " + alias + ".status='COMPLETED'";
            case "TECHNICAL_ATTENTION" -> " and " + alias + ".status='FAILED'";
            case "REJECTED" -> " and " + alias + ".status in ('REJECTED','CANCELLED')";
            default -> "";
        };
    }

    private static boolean includeObservations(CaseFilter source, String outcome) {
        return "ALL".equals(outcome) && ("ALL".equals(source.packageType()) || "FOLDER_INTAKE".equals(source.packageType()))
                && source.scope().everyLevel() && (source.scope().everySource() || source.scope().sourceSystem().startsWith("folder:"));
    }

    private static double percent(long numerator, long denominator) {
        return denominator <= 0 ? 0 : Math.round((numerator * 1000.0 / denominator)) / 10.0;
    }

    private static double percentile(List<Double> values, double percentile) {
        if (values.isEmpty()) return 0;
        int index = (int) Math.ceil(percentile * values.size()) - 1;
        return Math.round(values.get(Math.max(0, Math.min(index, values.size() - 1))) * 1000.0) / 1000.0;
    }

    private DashboardOverview loadOverview(UUID tenant, boolean dashboardVisibleOnly) {
        String visibilityClause = dashboardVisibleOnly ? " and dashboard_hidden_at is null" : "";
        Object[] counts = row(entityManager.createNativeQuery("""
                select count(*),
                       coalesce(sum(case when status in ('CREATED','SUBMITTED','PROCESSING','APPROVED','VAULTED') then 1 else 0 end),0),
                       coalesce(sum(case when status in ('PENDING_REVIEW','IN_REVIEW') then 1 else 0 end),0),
                       coalesce(sum(case when status='PENDING_FINAL_APPROVAL' then 1 else 0 end),0),
                       coalesce(sum(case when status='COMPLETED' then 1 else 0 end),0),
                       coalesce(sum(case when status='FAILED' then 1 else 0 end),0),
                       coalesce(sum(case when status in ('REJECTED','CANCELLED') then 1 else 0 end),0)
                  from document_packages where tenant_id=:tenant%s
                """.formatted(visibilityClause)).setParameter("tenant", tenant).getSingleResult());
        return new DashboardOverview(number(counts[0]), number(counts[1]), number(counts[2]), number(counts[3]),
                number(counts[4]), number(counts[5]), number(counts[6]));
    }

    private DashboardOverview loadReportOverview(UUID tenant, CaseFilter source, String outcome) {
        String filter = sourceClause("p", source) + outcomeClause("p", outcome);
        // nosemgrep (hardening, task 0051): checked, no injection: only fixed SQL text is joined here; every value is bound.
        Query query = entityManager.createNativeQuery("""
                select count(*),
                       coalesce(sum(case when p.status in ('CREATED','SUBMITTED','PROCESSING','APPROVED','VAULTED') then 1 else 0 end),0),
                       coalesce(sum(case when p.status in ('PENDING_REVIEW','IN_REVIEW') then 1 else 0 end),0),
                       coalesce(sum(case when p.status='PENDING_FINAL_APPROVAL' then 1 else 0 end),0),
                       coalesce(sum(case when p.status='COMPLETED' then 1 else 0 end),0),
                       coalesce(sum(case when p.status='FAILED' then 1 else 0 end),0),
                       coalesce(sum(case when p.status in ('REJECTED','CANCELLED') then 1 else 0 end),0)
                  from document_packages p
                 where p.tenant_id=:tenant%s
                """.formatted(filter));
        bindTenantAndSource(query, tenant, source);
        Object[] counts = row(query.getSingleResult());
        return new DashboardOverview(number(counts[0]), number(counts[1]), number(counts[2]), number(counts[3]),
                number(counts[4]), number(counts[5]), number(counts[6]));
    }

    private List<DashboardColumnDefinition> loadColumns(UUID tenant) {
        Map<String, ColumnPolicy> policies = loadColumnPolicies(tenant);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                select field_key,label,primary_flag,searchable,display_order
                  from fld_field_definition
                 where entity_uuid=:tenant and product_code='LEXAVAULT' and active and displayable
                 order by display_order asc, label asc
                """).setParameter("tenant", tenant).getResultList();
        List<DashboardColumnDefinition> result = new ArrayList<>();
        // Task 0038, as DashboardColumnConfigurationService: unsaved columns after every saved one; ties by key.
        int fallbackOrder = policies.values().stream().mapToInt(ColumnPolicy::displayOrder).max().orElse(-1) + 1;
        for (Object[] row : rows) {
            String key = "identifier:" + string(row[0]);
            boolean primary = bool(row[2]);
            ColumnPolicy policy = policies.get(key);
            boolean allowed = primary || policy == null || policy.allowed();
            boolean defaultVisible = primary || policy == null || policy.defaultVisible();
            int order = policy == null ? fallbackOrder : policy.displayOrder();
            if (allowed) {
                result.add(new DashboardColumnDefinition(
                        key, string(row[1]), "IDENTIFIER", primary, bool(row[3]), defaultVisible, order));
            }
            fallbackOrder++;
        }
        fallbackOrder = addSystemColumn(result, policies, "received", "Received", true, fallbackOrder);
        fallbackOrder = addSystemColumn(result, policies, "stage", "Stage", true, fallbackOrder);
        fallbackOrder = addSystemColumn(result, policies, "documents", "Documents", true, fallbackOrder);
        fallbackOrder = addSystemColumn(result, policies, "attention", "Attention", true, fallbackOrder);
        fallbackOrder = addSystemColumn(result, policies, "intakeSource", "Intake Source", false, fallbackOrder);
        fallbackOrder = addSystemColumn(result, policies, "exportStatus", "Export Status", false, fallbackOrder);
        fallbackOrder = addSystemColumn(result, policies, "lastUpdated", "Last Updated", false, fallbackOrder);
        addSystemColumn(result, policies, "exportCycles", "Export Cycles", false, fallbackOrder);
        return result.stream().sorted(java.util.Comparator.comparingInt(DashboardColumnDefinition::displayOrder)
                .thenComparing(DashboardColumnDefinition::key)).toList();
    }

    private Map<String, ColumnPolicy> loadColumnPolicies(UUID tenant) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                select column_key,allowed_flag,default_visible_flag,display_order
                  from dashboard_column_settings
                 where tenant_id=:tenant
                """).setParameter("tenant", tenant).getResultList();
        Map<String, ColumnPolicy> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            result.put(string(row[0]), new ColumnPolicy(bool(row[1]), bool(row[2]), integer(row[3])));
        }
        return result;
    }

    private int addSystemColumn(List<DashboardColumnDefinition> columns, Map<String, ColumnPolicy> policies,
                                String key, String label, boolean defaultVisible, int fallbackOrder) {
        ColumnPolicy policy = policies.get(key);
        boolean allowed = policy == null || policy.allowed();
        if (allowed) {
            columns.add(new DashboardColumnDefinition(key, label, "SYSTEM", false, false,
                    policy == null ? defaultVisible : policy.defaultVisible(),
                    policy == null ? fallbackOrder : policy.displayOrder()));
        }
        return fallbackOrder + 1;
    }

    private record ColumnPolicy(boolean allowed, boolean defaultVisible, int displayOrder) {}

    private Map<UUID, List<DashboardIdentifierValue>> loadIdentifiers(UUID tenant, List<Object[]> packageRows,
                                                                        List<DashboardColumnDefinition> columns) {
        Set<UUID> ids = packageRows.stream().filter(r -> r[1] != null).map(r -> uuid(r[1]))
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
        if (ids.isEmpty()) return Map.of();
        StringBuilder sql = new StringBuilder("""
                select r.record_id, d.field_key, d.label, v.display_value, d.primary_flag, d.display_order, v.sensitive
                  from fld_value v
                  join fld_record r on r.record_uuid = v.record_uuid
                  join fld_field_definition d on d.entity_uuid = v.entity_uuid and d.product_code = v.product_code
                                             and lower(d.field_key) = lower(v.field_key)
                 where v.entity_uuid=?1 and v.product_code='LEXAVAULT' and v.record_type='business-record'
                   and d.active and d.displayable
                   and r.record_id in (
                """);
        int parameter = 1;
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sql.append(',');
            sql.append('?').append(++parameter);
        }
        sql.append(") order by d.display_order asc, d.label asc, v.position asc");
        Query query = entityManager.createNativeQuery(sql.toString());
        query.setParameter(1, tenant);
        parameter = 1;
        for (UUID id : ids) query.setParameter(++parameter, id.toString());
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        Set<String> allowedIdentifierKeys = columns.stream()
                .filter(column -> "IDENTIFIER".equals(column.kind()) && column.key().startsWith("identifier:"))
                .map(column -> column.key().substring("identifier:".length()))
                .collect(java.util.stream.Collectors.toSet());
        Map<UUID, List<DashboardIdentifierValue>> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            String identifierKey = string(row[1]);
            if (!allowedIdentifierKeys.contains(identifierKey)) continue;
            UUID businessRecordId = uuid(row[0]);
            // Task 0061: a sensitive value is never read here; a list shows that there is one.
            String shown = bool(row[6]) ? com.securedoc.platform.application.casefields.CaseFieldSnapshot.HIDDEN
                    : com.securedoc.platform.application.casefields.CaseFieldText.shown(string(row[3]));
            List<DashboardIdentifierValue> values = result.computeIfAbsent(businessRecordId, ignored -> new ArrayList<>());
            DashboardIdentifierValue last = values.isEmpty() ? null : values.getLast();
            if (last != null && last.key().equals(identifierKey)) {
                // A further value of a field that takes several.
                if (!bool(row[6])) values.set(values.size() - 1, new DashboardIdentifierValue(identifierKey, last.label(),
                        last.value() + "; " + shown, last.primary(), last.displayOrder()));
            } else {
                values.add(new DashboardIdentifierValue(identifierKey, string(row[2]), shown, bool(row[4]), integer(row[5])));
            }
        }
        return result;
    }

    private String stageClause(DashboardStage stage) {
        return switch (stage == null ? DashboardStage.ALL : stage) {
            case ALL -> "";
            case PROCESSING -> " and p.status in ('CREATED','SUBMITTED','PROCESSING','APPROVED','VAULTED') ";
            case NEEDS_REVIEW -> " and p.status in ('PENDING_REVIEW','IN_REVIEW') ";
            case NEEDS_APPROVAL -> " and p.status='PENDING_FINAL_APPROVAL' ";
            case EXPORTED -> " and p.status='COMPLETED' ";
            case TECHNICAL_ATTENTION -> " and p.status='FAILED' ";
            case REJECTED -> " and p.status in ('REJECTED','CANCELLED') ";
        };
    }

    /** As each field's search mode says: exact, its beginning, or a part. A sensitive value only by its fingerprint. */
    private String searchClause(List<UUID> sensitive) {
        return """
                 and (exists (
                   select 1
                     from fld_value v
                     join fld_record r on r.record_uuid = v.record_uuid
                     join fld_field_definition d on d.entity_uuid = v.entity_uuid and d.product_code = v.product_code
                                                and lower(d.field_key) = lower(v.field_key)
                    where v.entity_uuid=p.tenant_id and v.product_code='LEXAVAULT' and v.record_type='business-record'
                      and r.record_id=cast(p.business_record_id as text)
                      and d.active and d.searchable and not v.sensitive
                      and case d.search_mode
                            when 'EXACT' then v.search_value = case when d.strip='SEPARATORS' then :stripped else :term end
                            when 'PREFIX' then v.search_value like case when d.strip='SEPARATORS' then :strippedPrefix else :prefix end escape '!'
                            else v.search_value like case when d.strip='SEPARATORS' then :strippedPart else :part end escape '!'
                          end
                 )%s)
                """.formatted(sensitive.isEmpty() ? "" : " or p.business_record_id in (:sensitive)");
    }

    private void bindCommon(Query query, UUID tenant, String search, List<UUID> sensitive) {
        query.setParameter("tenant", tenant);
        if (search == null || search.isBlank()) return;
        String term = search.trim().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
        String stripped = term.replace("-", "").replace(" ", "");
        query.setParameter("term", term);
        query.setParameter("stripped", stripped);
        query.setParameter("prefix", likeContains(term).substring(1));
        query.setParameter("strippedPrefix", likeContains(stripped).substring(1));
        query.setParameter("part", likeContains(term));
        query.setParameter("strippedPart", likeContains(stripped));
        if (!sensitive.isEmpty()) query.setParameter("sensitive", sensitive);
    }

    private static String likeContains(String value) {
        String normalized = value.toLowerCase(java.util.Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + normalized + "%";
    }

    private String orderExpression(String sortField) {
        return switch (sortField) {
            case "updatedAt" -> "p.updated_at";
            case "stage" -> "case p.status when 'FAILED' then 1 when 'PENDING_REVIEW' then 2 when 'IN_REVIEW' then 2 when 'PENDING_FINAL_APPROVAL' then 3 when 'PROCESSING' then 4 when 'SUBMITTED' then 4 when 'CREATED' then 4 when 'APPROVED' then 4 when 'VAULTED' then 4 when 'COMPLETED' then 5 else 6 end";
            default -> "p.created_at";
        };
    }

    private DashboardStage mapStage(String status) {
        return switch (status) {
            case "PENDING_REVIEW", "IN_REVIEW" -> DashboardStage.NEEDS_REVIEW;
            case "PENDING_FINAL_APPROVAL" -> DashboardStage.NEEDS_APPROVAL;
            case "COMPLETED" -> DashboardStage.EXPORTED;
            case "FAILED" -> DashboardStage.TECHNICAL_ATTENTION;
            case "REJECTED", "CANCELLED" -> DashboardStage.REJECTED;
            default -> DashboardStage.PROCESSING;
        };
    }

    private String attention(String status) {
        return switch (status) {
            case "PENDING_REVIEW", "IN_REVIEW" -> "REVIEW";
            case "PENDING_FINAL_APPROVAL" -> "APPROVAL";
            case "FAILED" -> "TECHNICAL";
            case "REJECTED", "CANCELLED" -> "REJECTED";
            default -> "NONE";
        };
    }

    private static Object[] row(Object value) {
        return value instanceof Object[] values ? values : new Object[]{value};
    }

    private static long number(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    private static int integer(Object value) {
        return value == null ? 0 : ((Number) value).intValue();
    }

    private static boolean bool(Object value) {
        if (value instanceof Boolean b) return b;
        return value != null && Boolean.parseBoolean(value.toString());
    }

    private static String string(Object value) {
        return value == null ? "" : value.toString();
    }

    private static UUID uuid(Object value) {
        return value instanceof UUID id ? id : UUID.fromString(value.toString());
    }

    private static Instant instant(Object value) {
        if (value == null) return null;
        if (value instanceof Instant i) return i;
        if (value instanceof Timestamp t) return t.toInstant();
        if (value instanceof java.time.OffsetDateTime o) return o.toInstant();
        if (value instanceof java.time.LocalDateTime l) return l.toInstant(java.time.ZoneOffset.UTC);
        return Instant.parse(value.toString());
    }
}
