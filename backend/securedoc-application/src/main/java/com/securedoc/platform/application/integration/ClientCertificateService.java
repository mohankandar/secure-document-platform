package com.securedoc.platform.application.integration;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ClientCertificatePort;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Task 0309: IT manages a connection's client certificates (mutual TLS) on platform-core's credential model. Only the
 * entity's own connections; every change is audited with the state and the fingerprint (public values), never a
 * reference's value or a secret. Switching (owner 9 Dec 2026, R1): by hand ("Switch now") or at a time IT sets, run by
 * the gated job; no automatic fallback.
 */
public final class ClientCertificateService {

    /** What the screen gets: the certificates and whether the connection presents one at all. */
    public record Certificates(boolean presents, List<ClientCertificatePort.View> certificates,
                               List<ClientCertificatePort.Change> history) {
    }

    /** The Test of the next certificate: works, or a fixed LV code with the platform's code as detail. */
    public record TestResult(boolean works, String lvCode, String detail) {
    }

    private final IntegrationConnectionRepository connections;
    private final ClientCertificatePort certificates;
    private final AuditService audit;

    public ClientCertificateService(IntegrationConnectionRepository connections, ClientCertificatePort certificates,
                                    AuditService audit) {
        this.connections = Objects.requireNonNull(connections);
        this.certificates = Objects.requireNonNull(certificates);
        this.audit = Objects.requireNonNull(audit);
    }

    public Certificates list(TenantId tenant, IntegrationConnectionId id) {
        IntegrationConnection c = connection(tenant, id);
        return new Certificates(c.presentsClientCertificate(), certificates.list(c), certificates.history(c));
    }

    public ClientCertificatePort.View add(TenantId tenant, IntegrationConnectionId id, String keystoreReference,
                                          String passwordReference, String alias, Instant switchAt, ActorId actor,
                                          CorrelationId correlation) {
        IntegrationConnection c = connection(tenant, id);
        ClientCertificatePort.View v = run(() -> certificates.useKeystore(c, keystoreReference, passwordReference, alias,
                switchAt, by(actor)));
        audited(c, actor, correlation, "added", v);
        return v;
    }

    public ClientCertificatePort.View switchNow(TenantId tenant, IntegrationConnectionId id, ActorId actor,
                                                CorrelationId correlation) {
        IntegrationConnection c = connection(tenant, id);
        ClientCertificatePort.View v = run(() -> certificates.switchNow(c, by(actor)));
        audited(c, actor, correlation, "switched", v);
        return v;
    }

    public ClientCertificatePort.View scheduleSwitch(TenantId tenant, IntegrationConnectionId id, Instant at,
                                                     ActorId actor, CorrelationId correlation) {
        IntegrationConnection c = connection(tenant, id);
        ClientCertificatePort.View v = run(() -> certificates.scheduleSwitch(c, at, by(actor)));
        audited(c, actor, correlation, "switch-scheduled", v);
        return v;
    }

    public ClientCertificatePort.View discardNext(TenantId tenant, IntegrationConnectionId id, ActorId actor,
                                                  CorrelationId correlation) {
        IntegrationConnection c = connection(tenant, id);
        ClientCertificatePort.View v = run(() -> certificates.discardNext(c, by(actor)));
        audited(c, actor, correlation, "next-discarded", v);
        return v;
    }

    /** A real secure connection to the connection's address with the NEXT certificate, before the switch. */
    public TestResult testNext(TenantId tenant, IntegrationConnectionId id, ActorId actor, CorrelationId correlation) {
        IntegrationConnection c = connection(tenant, id);
        OutboundAddressRule.check(c.endpoint(), c.allowedHosts()).ifPresent(refusal -> {
            throw new ValidationException(LvErrorCode.CFG_003, "The connection's address is not allowed");
        });
        ClientCertificatePort.Refused r = certificates.testNext(c);
        TestResult result = r == null ? new TestResult(true, null, null)
                : new TestResult(false, lvCode(r).code(), r.code());
        String detail = "certificate=NEXT,works=" + result.works() + (r == null ? "" : ",code=" + r.code());
        if (result.works()) {
            audit.recordSuccess(tenant, actor, AuditAction.INTEGRATION_CONNECTION_TESTED, "IntegrationConnection",
                    c.id().toString(), correlation, detail);
        } else {
            audit.recordFailure(tenant, actor, AuditAction.INTEGRATION_CONNECTION_TESTED, "IntegrationConnection",
                    c.id().toString(), correlation, detail);
        }
        return result;
    }

    /** The LV code for a refusal: refused by the far end (017), not usable here (016), or a setting (003). */
    public static LvErrorCode lvCode(ClientCertificatePort.Refused r) {
        if ("INT_CREDENTIAL_REFUSED".equals(r.code())) return LvErrorCode.CFG_017;
        return r.notUsable() ? LvErrorCode.CFG_016 : LvErrorCode.CFG_003;
    }

    // ---------------------------------------------------------------- inside

    private IntegrationConnection connection(TenantId tenant, IntegrationConnectionId id) {
        return connections.findByTenantIdAndId(Objects.requireNonNull(tenant), Objects.requireNonNull(id))
                .orElseThrow(() -> new NotFoundException("IntegrationConnection", id.toString()));
    }

    private interface Change {
        ClientCertificatePort.View run();
    }

    private static ClientCertificatePort.View run(Change change) {
        try {
            return change.run();
        } catch (ClientCertificatePort.Refused r) {
            throw new ValidationException(lvCode(r), r.getMessage() + " (" + r.code() + ")");
        }
    }

    private void audited(IntegrationConnection c, ActorId actor, CorrelationId correlation, String what,
                         ClientCertificatePort.View v) {
        audit.recordSuccess(c.tenantId(), actor, AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED,
                "IntegrationConnection", c.id().toString(), correlation,
                "change=" + what + ",state=" + v.state() + ",sha256=" + v.sha256() + ",validTo=" + v.validTo());
    }

    private static String by(ActorId actor) {
        return actor.value().toString();
    }
}
