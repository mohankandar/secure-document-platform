package com.securedoc.platform.api.lifecycle;

import com.securedoc.platform.application.port.out.ClientCertificatePort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.api.platform.RunOnce;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Task 0309: connections' client certificates over time, one server at a time ({@link RunOnce}, job
 * {@code client-certificates}), gated like all scheduled work:
 * <ul>
 *   <li>a next certificate whose switch time has come becomes the current one (owner 9 Dec 2026, R1: by hand or at a
 *       set time; no automatic fallback), audited as the system;</li>
 *   <li>a certificate within 30, 7 or 1 days of its end, or past it, gets one audit record per threshold
 *       ({@code INTEGRATION_CLIENT_CERTIFICATE_EXPIRING}); each becomes one message to the entity's IT
 *       ({@code integration.certificate-expiring}). The record holds the connection, the fingerprint and the dates.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "securedoc.integrations.client-certificates-enabled", havingValue = "true", matchIfMissing = true)
public class ClientCertificateScheduler {
    private static final Logger log = LoggerFactory.getLogger(ClientCertificateScheduler.class);
    static final ActorId SYSTEM_ACTOR = ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));

    private final ClientCertificatePort certificates;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final RunOnce runOnce;
    private Clock clock = Clock.systemUTC();

    @Autowired
    public ClientCertificateScheduler(ClientCertificatePort certificates, AuditService audit, JdbcTemplate jdbc,
                                      RunOnce runOnce) {
        this.certificates = certificates;
        this.audit = audit;
        this.jdbc = jdbc;
        this.runOnce = runOnce;
    }

    private com.securedoc.platform.application.port.out.SenderCertificateStore senders;

    /** Task 0309b part 2: the sender certificates receiving connections accept go through the same round. */
    @Autowired(required = false)
    public void setSenders(com.securedoc.platform.application.port.out.SenderCertificateStore senders) {
        this.senders = senders;
    }

    /** Test seam. */
    ClientCertificateScheduler atClock(Clock clock) {
        this.clock = clock;
        return this;
    }

    @Scheduled(initialDelayString = "${securedoc.integrations.client-certificates-initial-delay-ms:90000}",
            fixedDelayString = "${securedoc.integrations.client-certificates-interval-ms:300000}")
    public void clientCertificates() {
        runOnce.run("client-certificates", this::round);
    }

    void round() {
        Instant now = clock.instant();
        try {
            for (ClientCertificatePort.View v : certificates.switchDue(now)) {
                TenantId tenant = tenantOf(v.id());
                if (tenant == null) continue;
                audit.recordSuccess(tenant, SYSTEM_ACTOR, AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED,
                        "IntegrationConnection", connectionOf(v.id()), CorrelationId.generate(),
                        "change=switched-at-time,state=" + v.state() + ",sha256=" + v.sha256() + ",validTo=" + v.validTo());
                log.info("CLIENT_CERTIFICATE_SWITCHED_AT_TIME certificate={}", v.id());
            }
            for (ClientCertificatePort.Expiring w : certificates.expiring(now)) {
                String threshold = w.expired() ? "expired" : String.valueOf(w.threshold());
                String detail = "state=" + w.state() + ",sha256=" + w.sha256() + ",threshold=" + threshold
                        + ",validTo=" + w.validTo();
                if (alreadyTold(w, threshold)) continue;
                audit.recordSuccess(TenantId.of(w.tenantId()), SYSTEM_ACTOR, AuditAction.INTEGRATION_CLIENT_CERTIFICATE_EXPIRING,
                        "IntegrationConnection", w.connectionId().toString(), CorrelationId.generate(), detail);
                log.info("CLIENT_CERTIFICATE_EXPIRING connection={} threshold={}", w.connectionId(), threshold);
            }
        } catch (RuntimeException e) {
            // The type and the LV code, never the message.
            log.warn("CLIENT_CERTIFICATE_ROUND_FAILED exceptionType={} code={}; retried at the next run",
                    e.getClass().getSimpleName(),
                    com.securedoc.platform.application.error.LvErrorCodes.forPlatformFailure(e).code());
        }
        if (senders == null) return;
        // Its own try: a failure on one side never holds up the other.
        try {
            senderRound(now);
        } catch (RuntimeException e) {
            log.warn("SENDER_CERTIFICATE_ROUND_FAILED exceptionType={} code={}; retried at the next run",
                    e.getClass().getSimpleName(),
                    com.securedoc.platform.application.error.LvErrorCodes.forPlatformFailure(e).code());
        }
    }

    /**
     * Task 0309b part 2: a next sender certificate whose time has come becomes the current one; sender certificates near
     * their end are told once per threshold, as for 0309's, with {@code certificate=sender} in the record.
     */
    private void senderRound(Instant now) {
        for (com.securedoc.platform.application.port.out.SenderCertificateStore.View v : senders.switchDue(now)) {
            audit.recordSuccess(TenantId.of(v.tenantId()), SYSTEM_ACTOR, AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED,
                    "IntegrationConnection", v.connectionId().toString(), CorrelationId.generate(),
                    "certificate=sender,change=switched-at-time,state=" + v.state() + ",sha256=" + v.sha256()
                            + ",validTo=" + v.validTo());
            log.info("SENDER_CERTIFICATE_SWITCHED_AT_TIME certificate={}", v.id());
        }
        for (com.securedoc.platform.application.port.out.SenderCertificateStore.Expiring w : senders.expiring(now)) {
            String threshold = w.expired() ? "expired" : String.valueOf(w.threshold());
            String detail = "certificate=sender,state=" + w.state() + ",sha256=" + w.sha256() + ",threshold=" + threshold
                    + ",validTo=" + w.validTo();
            if (alreadyTold(w.tenantId(), w.connectionId(), w.sha256(), threshold)) continue;
            audit.recordSuccess(TenantId.of(w.tenantId()), SYSTEM_ACTOR, AuditAction.INTEGRATION_CLIENT_CERTIFICATE_EXPIRING,
                    "IntegrationConnection", w.connectionId().toString(), CorrelationId.generate(), detail);
            log.info("SENDER_CERTIFICATE_EXPIRING connection={} threshold={}", w.connectionId(), threshold);
        }
    }

    /** One record per certificate and threshold, ever. */
    private boolean alreadyTold(ClientCertificatePort.Expiring w, String threshold) {
        return alreadyTold(w.tenantId(), w.connectionId(), w.sha256(), threshold);
    }

    private boolean alreadyTold(UUID tenant, UUID connection, String sha256, String threshold) {
        Long n = jdbc.queryForObject("select count(*) from audit_records where tenant_id = ? and action = ?"
                + " and resource_id = ? and detail like ?", Long.class, tenant,
                AuditAction.INTEGRATION_CLIENT_CERTIFICATE_EXPIRING.name(), connection.toString(),
                "%sha256=" + sha256 + ",threshold=" + threshold + ",%");
        return n != null && n > 0;
    }

    private TenantId tenantOf(UUID certificate) {
        List<UUID> t = jdbc.queryForList("select tenant_id from integration_client_certificates where id = ?", UUID.class,
                certificate);
        return t.isEmpty() ? null : TenantId.of(t.get(0));
    }

    private String connectionOf(UUID certificate) {
        return jdbc.queryForObject("select connection_id from integration_client_certificates where id = ?", UUID.class,
                certificate).toString();
    }
}
