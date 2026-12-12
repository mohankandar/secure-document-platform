package com.securedoc.platform.application.integration;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Task 0309b: on a connection that asks for it, a sender needs a certificate it accepts as well as its sign-in (never
 * instead of it). A connection that does not ask works as before, certificate or not.
 */
public final class SenderCertificateCheck {

    public enum Refusal { MISSING, NOT_ACCEPTED, EXPIRED, NOT_YET_VALID }

    private final SenderCertificates certificates;

    public SenderCertificateCheck(SenderCertificates certificates) {
        this.certificates = Objects.requireNonNull(certificates, "certificates");
    }

    /** True while no store is set up ({@link SenderCertificates#NONE}): no connection can ask for a certificate. */
    public boolean asksNobody() {
        return certificates == SenderCertificates.NONE;
    }

    /** Empty when the request may go on. */
    public Optional<Refusal> check(TenantId tenant, IntegrationConnectionId connection,
                                   Optional<PresentedCertificate> presented, Instant now) {
        Optional<Set<String>> accepted = certificates.acceptedAt(tenant, connection, now);
        if (accepted.isEmpty()) return Optional.empty();
        if (presented == null || presented.isEmpty()) return Optional.of(Refusal.MISSING);
        PresentedCertificate certificate = presented.get();
        if (now.isAfter(certificate.notAfter())) return Optional.of(Refusal.EXPIRED);
        if (now.isBefore(certificate.notBefore())) return Optional.of(Refusal.NOT_YET_VALID);
        return accepted.get().contains(certificate.sha256()) ? Optional.empty() : Optional.of(Refusal.NOT_ACCEPTED);
    }
}
