package com.securedoc.platform.application.integration;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.SenderCertificateStore;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0309b part 2 (owner 10 Dec 2026, option (a)): IT keeps the sender certificates a receiving connection accepts,
 * and switches "Require the sender's certificate" on or off. IT pastes the sender's public certificate (PEM); LexaVault
 * reads it here and keeps only its SHA-256 fingerprint and its dates. Every change is audited with the fingerprint and
 * dates only. It is also the sign-in check's {@link SenderCertificates}: a connection with the switch off asks for
 * nothing, exactly as before.
 */
public final class SenderCertificateService implements SenderCertificates {

    /** What the screen gets. */
    public record Certificates(boolean receives, boolean required, List<SenderCertificateStore.View> certificates,
                               List<SenderCertificateStore.Change> history) {
    }

    /** At most this much text is read as a certificate (a PEM certificate is a few kilobytes). */
    static final int MAX_PEM_CHARS = 20_000;
    private static final Pattern PEM = Pattern.compile(
            "-----BEGIN CERTIFICATE-----([A-Za-z0-9+/=\\s]+)-----END CERTIFICATE-----");

    private final IntegrationConnectionRepository connections;
    private final SenderCertificateStore store;
    private final AuditService audit;
    private final Clock clock;

    public SenderCertificateService(IntegrationConnectionRepository connections, SenderCertificateStore store,
                                    AuditService audit, Clock clock) {
        this.connections = Objects.requireNonNull(connections);
        this.store = Objects.requireNonNull(store);
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    /** The sign-in check: empty when the connection does not require a certificate. */
    @Override
    public Optional<Set<String>> acceptedAt(TenantId tenant, IntegrationConnectionId connection, Instant now) {
        return Optional.ofNullable(store.acceptedIfRequired(tenant, connection, now));
    }

    public Certificates list(TenantId tenant, IntegrationConnectionId id) {
        IntegrationConnection c = connection(tenant, id);
        return new Certificates(receivesFromSenders(c), store.required(tenant, id), store.list(tenant, id),
                store.history(tenant, id));
    }

    public Certificates setRequired(TenantId tenant, IntegrationConnectionId id, boolean required, ActorId actor,
                                    CorrelationId correlation) {
        IntegrationConnection c = receiving(tenant, id);
        if (required && store.list(tenant, id).stream().noneMatch(v -> !"RETIRED".equals(v.state()))) {
            throw new ValidationException(LvErrorCode.CFG_003, "Add the sender's certificate before requiring it");
        }
        boolean was = store.required(tenant, id);
        store.setRequired(tenant, id, required, by(actor), clock.instant());
        if (was != required) {
            audit.recordSuccess(tenant, actor, AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED, "IntegrationConnection",
                    c.id().toString(), correlation, "certificate=sender,change=" + (required ? "required" : "not-required"));
        }
        return list(tenant, id);
    }

    public SenderCertificateStore.View add(TenantId tenant, IntegrationConnectionId id, String pem, Instant switchAt,
                                           ActorId actor, CorrelationId correlation) {
        IntegrationConnection c = receiving(tenant, id);
        Read read = read(pem);
        SenderCertificateStore.View v = run(() -> store.add(tenant, id, read.sha256(), read.validFrom(), read.validTo(),
                switchAt, by(actor), clock.instant()));
        audited(c, actor, correlation, "added", v);
        return v;
    }

    public SenderCertificateStore.View switchNow(TenantId tenant, IntegrationConnectionId id, ActorId actor,
                                                 CorrelationId correlation) {
        IntegrationConnection c = receiving(tenant, id);
        SenderCertificateStore.View v = run(() -> store.switchNow(tenant, id, by(actor), clock.instant()));
        audited(c, actor, correlation, "switched", v);
        return v;
    }

    public SenderCertificateStore.View scheduleSwitch(TenantId tenant, IntegrationConnectionId id, Instant at,
                                                      ActorId actor, CorrelationId correlation) {
        IntegrationConnection c = receiving(tenant, id);
        SenderCertificateStore.View v = run(() -> store.scheduleSwitch(tenant, id, at, by(actor), clock.instant()));
        audited(c, actor, correlation, "switch-scheduled", v);
        return v;
    }

    public SenderCertificateStore.View discardNext(TenantId tenant, IntegrationConnectionId id, ActorId actor,
                                                   CorrelationId correlation) {
        IntegrationConnection c = receiving(tenant, id);
        SenderCertificateStore.View v = run(() -> store.discardNext(tenant, id, by(actor), clock.instant()));
        audited(c, actor, correlation, "next-discarded", v);
        return v;
    }

    /** The connections a sender signs in on: the push API and the scanner (the two paths the proxy checks). */
    public static boolean receivesFromSenders(IntegrationConnection c) {
        return c.direction() == IntegrationDirection.INBOUND
                && (c.providerType() == IntegrationProviderType.PUSH_API || c.providerType() == IntegrationProviderType.SCANNER);
    }

    // ---------------------------------------------------------------- reading the certificate

    /** What is kept of a pasted certificate. */
    record Read(String sha256, Instant validFrom, Instant validTo) {
    }

    /**
     * Exactly one PEM certificate and nothing else that looks like key material. Refused (LV-CFG-003) when it is empty,
     * too long, holds a key, more than one certificate, or does not read as an X.509 certificate.
     */
    static Read read(String pem) {
        if (pem == null || pem.isBlank()) throw refused("Paste the sender's certificate (PEM)");
        if (pem.length() > MAX_PEM_CHARS) throw refused("That is too long to be one certificate");
        if (pem.contains("PRIVATE KEY")) throw refused("That holds a private key. Paste only the sender's certificate");
        Matcher m = PEM.matcher(pem);
        if (!m.find()) throw refused("That is not a PEM certificate (-----BEGIN CERTIFICATE-----)");
        String body = m.group(1);
        if (m.find()) throw refused("Paste one certificate at a time");
        try {
            byte[] der = Base64.getMimeDecoder().decode(body.replaceAll("\\s", ""));
            X509Certificate x = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(der));
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(x.getEncoded()));
            return new Read(sha, x.getNotBefore().toInstant(), x.getNotAfter().toInstant());
        } catch (Exception e) {
            throw refused("That certificate could not be read");
        }
    }

    // ---------------------------------------------------------------- inside

    private static ValidationException refused(String message) {
        return new ValidationException(LvErrorCode.CFG_003, message);
    }

    private IntegrationConnection connection(TenantId tenant, IntegrationConnectionId id) {
        return connections.findByTenantIdAndId(Objects.requireNonNull(tenant), Objects.requireNonNull(id))
                .orElseThrow(() -> new NotFoundException("IntegrationConnection", id.toString()));
    }

    /** Only the connections senders sign in on accept sender certificates. */
    private IntegrationConnection receiving(TenantId tenant, IntegrationConnectionId id) {
        IntegrationConnection c = connection(tenant, id);
        if (!receivesFromSenders(c)) {
            throw refused("Only a connection senders sign in on (push API or scanner) accepts sender certificates");
        }
        return c;
    }

    private interface Change {
        SenderCertificateStore.View run();
    }

    private static SenderCertificateStore.View run(Change change) {
        try {
            return change.run();
        } catch (SenderCertificateStore.Refused r) {
            throw new ValidationException(LvErrorCode.CFG_003, r.getMessage() + " (" + r.reason() + ")");
        }
    }

    private void audited(IntegrationConnection c, ActorId actor, CorrelationId correlation, String what,
                         SenderCertificateStore.View v) {
        audit.recordSuccess(c.tenantId(), actor, AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED,
                "IntegrationConnection", c.id().toString(), correlation,
                "certificate=sender,change=" + what + ",state=" + v.state() + ",sha256=" + v.sha256() + ",validTo=" + v.validTo());
    }

    private static String by(ActorId actor) {
        return actor.value().toString();
    }
}
