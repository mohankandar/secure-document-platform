package com.securedoc.platform.api.notifications;

import com.documentplatform.monitoring.CheckResult;
import com.documentplatform.monitoring.CheckState;
import com.documentplatform.monitoring.DependencyStatus;
import com.documentplatform.monitoring.MonitoringCode;
import com.documentplatform.notifications.AppLink;
import com.documentplatform.notifications.EventTypeId;
import com.documentplatform.notifications.NotificationEvent;
import com.documentplatform.notifications.NotificationSettings;
import com.documentplatform.notifications.Notifier;
import com.documentplatform.notifications.RecordIdentifier;
import com.securedoc.platform.application.intake.IntakeGate;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Task 0059: the other events of the agreed catalogue, read from what LexaVault already stores (cases, incidents, polling runs,
 * audit records) and from its own health checks. Counts and internal ids only.
 */
@NotificationsOn
@Component
public class StoredNotices {

    /** A failed folder scan counts as still failing this long (the folder is scanned every minute). */
    private static final String SCAN_FRESH = "interval '5 minutes'";

    private final JdbcTemplate jdbc;
    private final NotificationSettings settings;
    private final ObjectProvider<DependencyStatus> health;
    private final ObjectProvider<IntakeGate> space;
    private final TransactionTemplate transaction;
    private final String node;
    /** Task 0154: the entity's time zone for the daily summary (else the server's). */
    private com.securedoc.platform.application.port.out.EntityTimeZonePort zones =
            com.securedoc.platform.application.port.out.EntityTimeZonePort.NONE;
    /** Task 0154: scans waiting for IT (not known until the scanner's service is connected). */
    private com.securedoc.platform.application.port.out.ScanAttentionPort scans =
            com.securedoc.platform.application.port.out.ScanAttentionPort.NOT_KNOWN;
    private java.time.Clock clock = java.time.Clock.systemUTC();

    /** Test seam (task 0154): the time the daily summary is checked against. */
    public StoredNotices atClock(java.time.Clock clock) {
        this.clock = java.util.Objects.requireNonNull(clock);
        return this;
    }

    public StoredNotices(JdbcTemplate jdbc, NotificationSettings settings, ObjectProvider<DependencyStatus> health, ObjectProvider<IntakeGate> space,
                         PlatformTransactionManager transactions, @Value("${securedoc.logging.node-id:unknown}") String node) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.health = health;
        this.space = space;
        this.transaction = new TransactionTemplate(transactions);
        this.node = node != null && node.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}") ? node : "server";
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void zones(com.securedoc.platform.application.port.out.EntityTimeZonePort zones) {
        if (zones != null) this.zones = zones;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void scans(com.securedoc.platform.application.port.out.ScanAttentionPort scans) {
        if (scans != null) this.scans = scans;
    }

    /** What is going on in the entity now. */
    public List<NotificationEvent> goingOn(TenantId entity) {
        List<NotificationEvent> out = new ArrayList<>();
        count(out, entity, LexaVaultEvents.REVIEW_WAITING, "/review", "select count(*) from document_packages where tenant_id = ?"
                + " and status in ('PENDING_REVIEW', 'IN_REVIEW')", entity.value());
        // The target Reports measures against (60 minutes unless the Business Admin chose another).
        count(out, entity, LexaVaultEvents.REVIEW_PAST_TARGET, "/review", "select count(*) from document_packages p"
                + " join reporting_package_facts f on f.package_id = p.id left join reporting_tenant_settings s on s.tenant_id = p.tenant_id"
                + " where p.tenant_id = ? and p.status = 'PENDING_REVIEW' and f.first_review_started_at is null"
                + " and f.first_review_created_at < now() - coalesce(s.review_wait_target_minutes, 60) * interval '1 minute'", entity.value());
        count(out, entity, LexaVaultEvents.APPROVALS_WAITING, "/", "select count(*) from document_packages where tenant_id = ?"
                + " and status = 'PENDING_FINAL_APPROVAL'", entity.value());
        count(out, entity, LexaVaultEvents.OVER_TARGET, "/support/incidents", "select count(*) from document_packages p"
                + " join reporting_package_facts f on f.package_id = p.id left join reporting_tenant_settings s on s.tenant_id = p.tenant_id"
                + " where p.tenant_id = ? and p.status in ('SUBMITTED', 'PROCESSING') and f.first_delivered_at is null"
                + " and f.received_at < now() - coalesce(s.delivery_target_minutes, 240) * interval '1 minute'", entity.value());

        out.addAll(stuck(entity));

        long failures = settings.threshold(EntityNotifications.tenant(entity), EntityNotifications.entity(entity),
                LexaVaultEvents.REPEATED_FAILURES, LexaVaultEvents.FAILURES_IN_AN_HOUR);
        long now = number("select count(*) from processing_incidents where tenant_id = ? and stage <> 'DELIVERY'"
                + " and last_observed_at > now() - interval '1 hour'", entity.value());
        if (now >= failures) out.add(event(entity, LexaVaultEvents.REPEATED_FAILURES, "/support/incidents").count("cases", now).build());

        // Polling: the last finished run of an enabled source failed.
        for (UUID source : jdbc.queryForList("select c.id from integration_connections c join lateral (select r.status from"
                + " polling_runs r where r.integration_connection_id = c.id and r.completed_at is not null order by r.started_at desc"
                + " limit 1) last on true where c.tenant_id = ? and c.enabled and last.status = 'FAILED'", UUID.class, entity.value())) {
            out.add(event(entity, LexaVaultEvents.SOURCE_UNREACHABLE, "/admin/integrations")
                    .identifier(RecordIdentifier.of(source.toString())).build());
        }
        if (number("select count(*) from audit_records where tenant_id = ? and action = 'WATCHED_FOLDER_SCAN_TRIGGERED'"
                + " and outcome = 'FAILURE' and occurred_at > now() - " + SCAN_FRESH, entity.value()) > 0) {
            out.add(event(entity, LexaVaultEvents.SOURCE_UNREACHABLE, "/support/status")
                    .identifier(RecordIdentifier.of("watched-folder")).build());
        }

        out.addAll(ownChecks(entity));
        return out;
    }

    /**
     * Task 0141 (owner Q2, Q12): cases that can't be delivered until IT acts; a case not delivered is never deleted
     * automatically, so IT hears of it. A problem is an export to one destination that failed with one code (its jobs
     * wait for IT), or one kind of processing failure (stage and reason) of failed cases not yet closed.
     * Task 0154 (owner 30 Nov 2026): no message per problem (an outage mails at once); one summary a day at the set hour
     * in the entity's time zone ({@link StuckSummaryTime}): how many cases, how many problems, the oldest wait, and the
     * scans waiting for IT. Only while something waits; no names, no content.
     */
    List<NotificationEvent> stuck(TenantId entity) {
        long problems = 0;
        java.time.Instant oldest = null;
        for (var row : jdbc.queryForList(STUCK_EXPORTS_SQL, entity.value())) {
            problems++;
            oldest = earlier(oldest, row.get("since"));
        }
        for (var row : jdbc.queryForList(STUCK_PROCESSING_SQL, entity.value())) {
            problems++;
            oldest = earlier(oldest, row.get("since"));
        }
        long cases = problems == 0 ? 0 : number(STUCK_CASES_SQL, entity.value(), entity.value());
        var waitingScans = scans.waiting(entity);
        long scanCount = waitingScans.map(com.securedoc.platform.application.port.out.ScanAttentionPort.Waiting::count).orElse(0L);
        if (scanCount > 0 && waitingScans.get().oldest() != null) {
            oldest = oldest == null || waitingScans.get().oldest().isBefore(oldest) ? waitingScans.get().oldest() : oldest;
        }
        if (cases + scanCount == 0) return List.of();
        long hour = settings == null ? StuckSummaryTime.DEFAULT_HOUR : settings.threshold(EntityNotifications.tenant(entity),
                EntityNotifications.entity(entity), LexaVaultEvents.STUCK_CASES, StuckSummaryTime.HOUR);
        var day = StuckSummaryTime.dayKey(clock.instant(), zones.effective(entity).orElse(java.time.ZoneId.systemDefault()), hour);
        if (day.isEmpty()) return List.of();
        var summary = event(entity, LexaVaultEvents.STUCK_CASES, "/support/incidents").identifier(RecordIdentifier.of(day.get()))
                .count("cases", cases).count("problems", problems);
        if (waitingScans.isPresent()) summary.count("scans", scanCount);
        if (oldest != null) summary.time("oldest", oldest);
        return List.of(summary.build());
    }

    /** Export jobs waiting for IT, per destination and code: the cases and since when. */
    static final String STUCK_EXPORTS_SQL = "select destination_id, last_lv_code, count(distinct package_id) as cases,"
            + " min(coalesce(first_failed_at, updated_at)) as since from pipeline_jobs where tenant_id = ?"
            + " and stage in ('EXPORT', 'SPLIT_EXPORT', 'SPLIT_STORE_EXPORT') and status = 'NEEDS_IT' and last_lv_code is not null"
            + " group by destination_id, last_lv_code";
    /** Failed cases not delivered, not closed and not deleted, per stage and reason of their open incident. */
    static final String STUCK_PROCESSING_SQL = "select i.stage, i.reason_code, count(distinct i.package_id) as cases,"
            + " min(i.first_observed_at) as since from processing_incidents i"
            + " join document_packages p on p.id = i.package_id and p.tenant_id = i.tenant_id"
            + " left join package_lifecycles l on l.package_id = p.id"
            + " where i.tenant_id = ? and i.status not in ('RESOLVED', 'AUTO_CLOSED') and p.status = 'FAILED'"
            + " and l.technical_hold_until is null and l.purged_at is null"
            + " group by i.stage, i.reason_code";
    /** The stuck cases, each once (a case may wait on an export and on a processing failure). */
    static final String STUCK_CASES_SQL = "select count(*) from (select package_id from pipeline_jobs where tenant_id = ?"
            + " and stage in ('EXPORT', 'SPLIT_EXPORT', 'SPLIT_STORE_EXPORT') and status = 'NEEDS_IT' and last_lv_code is not null"
            + " union select i.package_id from processing_incidents i"
            + " join document_packages p on p.id = i.package_id and p.tenant_id = i.tenant_id"
            + " left join package_lifecycles l on l.package_id = p.id"
            + " where i.tenant_id = ? and i.status not in ('RESOLVED', 'AUTO_CLOSED') and p.status = 'FAILED'"
            + " and l.technical_hold_until is null and l.purged_at is null) stuck";

    private static java.time.Instant earlier(java.time.Instant oldest, Object since) {
        java.time.Instant at = since instanceof java.sql.Timestamp t ? t.toInstant()
                : since instanceof java.time.OffsetDateTime o ? o.toInstant() : null;
        return at == null ? oldest : oldest == null || at.isBefore(oldest) ? at : oldest;
    }

    /** This server's own checks: each server reports as itself. */
    public List<NotificationEvent> ownChecks(TenantId entity) {
        List<NotificationEvent> out = new ArrayList<>();
        IntakeGate gate = space.getIfAvailable();
        if (gate != null && gate.full()) {
            out.add(event(entity, LexaVaultEvents.INTAKE_STOPPED, "/support/status").identifier(RecordIdentifier.of(node)).build());
        }
        DependencyStatus checks = health.getIfAvailable();
        for (CheckResult r : checks == null ? List.<CheckResult>of() : checks.results()) {
            if (r.name().equals(com.securedoc.platform.api.monitoring.ModelServerCheck.NAME) && r.state() == CheckState.DOWN) {
                out.add(event(entity, LexaVaultEvents.AI_MODEL_DOWN, "/support/status").identifier(RecordIdentifier.of(node)).build());
            }
            // Task 0263: the reading service, checked only when it is the platform's reading.
            if (r.name().equals(com.securedoc.platform.api.monitoring.ReadingServiceCheck.NAME) && r.state() == CheckState.DOWN) {
                out.add(event(entity, LexaVaultEvents.READING_SERVICE_DOWN, "/support/status").identifier(RecordIdentifier.of(node)).build());
            }
            if (r.name().equals("key-service") && r.state() != CheckState.WORKING) {
                out.add(event(entity, LexaVaultEvents.KEY_SERVICE_DOWN, "/support/status").identifier(RecordIdentifier.of(node)).build());
            }
            // Task 0345: a stage with work waiting and nobody taking it, or a worker of it dead on this server.
            if (r.name().equals(com.securedoc.platform.api.processing.StageWorkCheck.NAME) && r.state() == CheckState.DOWN) {
                out.add(event(entity, LexaVaultEvents.STAGE_NOT_TAKING_WORK, "/support/status").identifier(RecordIdentifier.of(node)).build());
            }
            if (r.name().equals(com.securedoc.platform.api.monitoring.StoredFilesCheck.NAME) && r.state() != CheckState.WORKING) {
                out.add(event(entity, LexaVaultEvents.STORED_FILES_MISSING, "/support/status").identifier(RecordIdentifier.of(node)).build());
            }
            if (r.name().equals("erase-log") && r.state() != CheckState.WORKING) {
                out.add(event(entity, LexaVaultEvents.ERASE_LOG_STOP, "/support/status").identifier(RecordIdentifier.of(node)).build());
            }
            if (r.code() == MonitoringCode.MON_DISK_ALMOST_FULL || r.code() == MonitoringCode.MON_DISK_FULL) {
                out.add(event(entity, LexaVaultEvents.DISK_ALMOST_FULL, "/support/status").identifier(RecordIdentifier.of(node)).build());
            }
        }
        return out;
    }

    /** Whether a condition of this server's checks is this server's to clear. */
    boolean mine(EventTypeId type, RecordIdentifier identifier) {
        return type != null && !(type.equals(LexaVaultEvents.AI_MODEL_DOWN) || type.equals(LexaVaultEvents.READING_SERVICE_DOWN)
                || type.equals(LexaVaultEvents.DISK_ALMOST_FULL)
                || type.equals(LexaVaultEvents.INTAKE_STOPPED) || type.equals(LexaVaultEvents.KEY_SERVICE_DOWN)
                || type.equals(LexaVaultEvents.ERASE_LOG_STOP) || type.equals(LexaVaultEvents.STAGE_NOT_TAKING_WORK)
                || type.equals(LexaVaultEvents.STORED_FILES_MISSING))
                || identifier != null && identifier.value().equals(node);
    }

    /** What happened since the last round, each told once (by one server). */
    public void publishNew(TenantId entity, Notifier notifier) {
        each(entity, notifier, LexaVaultEvents.FILES_REJECTED, "INTAKE_REJECTED", "/admin/audit");
        each(entity, notifier, LexaVaultEvents.POLICY_CHANGED, "SENSITIVE_DATA_POLICY_CHANGED", "/admin/policy");
        // Task 0309: one message per client certificate and threshold (30, 7, 1 days, ended); the job records each once.
        each(entity, notifier, LexaVaultEvents.CERTIFICATE_EXPIRING, "INTEGRATION_CLIENT_CERTIFICATE_EXPIRING",
                "/admin/integrations");
    }

    private void each(TenantId entity, Notifier notifier, EventTypeId type, String action, String link) {
        for (UUID record : jdbc.queryForList("select a.id from audit_records a join notification_mail_settings m on m.tenant_id = a.tenant_id"
                + " where a.tenant_id = ? and a.action = ? and a.outcome = 'SUCCESS' and a.occurred_at > now() - interval '1 hour'"
                + " and a.occurred_at > m.updated_at and not exists (select 1 from notification_published n where n.event_type = ?"
                + " and n.item_id = a.id) order by a.occurred_at limit 200", UUID.class, entity.value(), action, type.value())) {
            once(entity, type, record, () -> notifier.publish(event(entity, type, link).build()));
        }
    }

    /** Claims the item and publishes in one transaction: told once, also with several servers. */
    void once(TenantId entity, EventTypeId type, UUID item, Runnable publish) {
        transaction.executeWithoutResult(status -> {
            if (jdbc.update("insert into notification_published (event_type, item_id, tenant_id, published_at) values (?, ?, ?, now())"
                    + " on conflict do nothing", type.value(), item, entity.value()) == 1) publish.run();
        });
    }

    void removeOld() {
        jdbc.update("delete from notification_published where published_at < now() - interval '3 days'");
    }

    private void count(List<NotificationEvent> out, TenantId entity, EventTypeId type, String link, String sql, Object... args) {
        long cases = number(sql, args);
        if (cases > 0) out.add(event(entity, type, link).count("cases", cases).build());
    }

    private long number(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    private static NotificationEvent.Builder event(TenantId entity, EventTypeId type, String link) {
        return NotificationEvent.builder(type, EntityNotifications.tenant(entity)).entity(EntityNotifications.entity(entity))
                .link(AppLink.of(link));
    }
}
