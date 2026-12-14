package com.securedoc.platform.application.integration;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0309b: a certificate as well as the token, on a connection that asks for it; otherwise as before. */
class SenderCertificateCheckTest {

    static final String CURRENT = "a".repeat(64);
    static final String NEXT = "b".repeat(64);
    static final String STRANGER = "c".repeat(64);

    final TenantId tenant = TenantId.generate();
    final IntegrationConnectionId connection = IntegrationConnectionId.generate();
    final Instant now = Instant.parse("2026-12-10T08:00:00Z");
    final Instant switchAt = now.plus(Duration.ofDays(2));

    /** Stands for any store: the current certificate until the switch, the next one from then on. */
    final SenderCertificates slots = (t, c, at) -> t.equals(tenant) && c.equals(connection)
            ? Optional.of(at.isBefore(switchAt) ? Set.of(CURRENT) : Set.of(NEXT))
            : Optional.empty();

    static Optional<PresentedCertificate> cert(String sha256, Instant from, Instant to) {
        return Optional.of(new PresentedCertificate(sha256, from, to));
    }

    Optional<PresentedCertificate> valid(String sha256) {
        return cert(sha256, now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(60)));
    }

    @Test
    void aConnectionThatDoesNotAskWorksAsTodayWithOrWithoutACertificate() {
        SenderCertificateCheck check = new SenderCertificateCheck(slots);
        IntegrationConnectionId other = IntegrationConnectionId.generate();
        assertTrue(check.check(tenant, other, Optional.empty(), now).isEmpty());
        assertTrue(check.check(tenant, other, valid(STRANGER), now).isEmpty());
        SenderCertificateCheck none = new SenderCertificateCheck(SenderCertificates.NONE);
        assertTrue(none.asksNobody());
        assertFalse(check.asksNobody());
        assertTrue(none.check(tenant, connection, Optional.empty(), now).isEmpty());
    }

    @Test
    void anAcceptedCertificateIsAdmitted() {
        assertTrue(new SenderCertificateCheck(slots).check(tenant, connection, valid(CURRENT), now).isEmpty());
    }

    @Test
    void noCertificateOnAConnectionThatAsksIsRefused() {
        assertEquals(Optional.of(SenderCertificateCheck.Refusal.MISSING),
                new SenderCertificateCheck(slots).check(tenant, connection, Optional.empty(), now));
    }

    @Test
    void aCertificateNotOnTheListIsRefused() {
        assertEquals(Optional.of(SenderCertificateCheck.Refusal.NOT_ACCEPTED),
                new SenderCertificateCheck(slots).check(tenant, connection, valid(STRANGER), now));
    }

    @Test
    void anExpiredOrNotYetValidCertificateIsRefusedEvenIfListed() {
        SenderCertificateCheck check = new SenderCertificateCheck(slots);
        assertEquals(Optional.of(SenderCertificateCheck.Refusal.EXPIRED), check.check(tenant, connection,
                cert(CURRENT, now.minus(Duration.ofDays(30)), now.minusSeconds(1)), now));
        assertEquals(Optional.of(SenderCertificateCheck.Refusal.NOT_YET_VALID), check.check(tenant, connection,
                cert(CURRENT, now.plusSeconds(60), now.plus(Duration.ofDays(30))), now));
    }

    @Test
    void theNextCertificateIsAcceptedOnlyAfterItsSwitch() {
        SenderCertificateCheck check = new SenderCertificateCheck(slots);
        Instant after = switchAt.plusSeconds(1);
        Optional<PresentedCertificate> next = cert(NEXT, now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(400)));
        assertEquals(Optional.of(SenderCertificateCheck.Refusal.NOT_ACCEPTED), check.check(tenant, connection, next, now));
        assertTrue(check.check(tenant, connection, next, after).isEmpty());
        assertEquals(Optional.of(SenderCertificateCheck.Refusal.NOT_ACCEPTED),
                check.check(tenant, connection, cert(CURRENT, now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(60))), after));
    }

    @Test
    void aFingerprintIsSha256HexAndKeptInLowerCase() {
        assertEquals(CURRENT, new PresentedCertificate(CURRENT.toUpperCase(), now, now).sha256());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new PresentedCertificate("sha256:" + CURRENT, now, now));
    }
}
