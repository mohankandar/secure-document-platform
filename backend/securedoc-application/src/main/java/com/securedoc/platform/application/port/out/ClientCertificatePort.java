package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Task 0309: a connection's client certificates (mutual TLS), kept by platform-core's credential model. IT places the
 * keystore file in the secret folder and names it, and names the secret holding its password; LexaVault never writes a
 * secret and never keeps a certificate, a key or a password. Slots: CURRENT (presented now), NEXT (added, switched to
 * by hand or at a set time) and RETIRED.
 */
public interface ClientCertificatePort {

    /** What the screen shows of one certificate: public values and references only. */
    record View(UUID id, String state, String subject, String issuer, String serial, String sha256, Instant validFrom,
                Instant validTo, String keystoreReference, String keystoreAlias, Instant switchAt, String addedBy,
                Instant addedAt, Instant retiredAt) {
    }

    /** One change, with who and when. */
    record Change(int version, String kind, UUID certificate, String sha256, String by, Instant at) {
    }

    /** A certificate that ends soon or has ended (the daily warning). */
    record Expiring(UUID connectionId, UUID tenantId, String state, String sha256, Instant validTo, int threshold,
                    long daysLeft, boolean expired) {
    }

    /** Why a change or a use was refused: the platform's code, never a value. */
    final class Refused extends RuntimeException {
        private final String code;
        private final boolean notUsable;

        public Refused(String code, boolean notUsable, String message) {
            super(message, null, false, false);
            this.code = code;
            this.notUsable = notUsable;
        }

        /** The platform's code (for example INT_CREDENTIAL_PASSWORD_WRONG). */
        public String code() {
            return code;
        }

        /** True when the certificate itself can't be used (LV-CFG-016); false for a refused change (LV-CFG-003). */
        public boolean notUsable() {
            return notUsable;
        }
    }

    List<View> list(IntegrationConnection connection);

    List<Change> history(IntegrationConnection connection);

    /**
     * Adds the keystore IT placed: CURRENT when the connection has none, otherwise NEXT (switched to at
     * {@code switchAt}, or by hand when null). Reads it once to check it and to show it.
     *
     * @param keystoreReference {@code file:} name of the keystore in the secret folder, one of this entity's names
     * @param passwordReference the secret holding its password, one of this entity's names
     */
    View useKeystore(IntegrationConnection connection, String keystoreReference, String passwordReference, String alias,
                     Instant switchAt, String by);

    View switchNow(IntegrationConnection connection, String by);

    View scheduleSwitch(IntegrationConnection connection, Instant at, String by);

    View discardNext(IntegrationConnection connection, String by);

    /**
     * Test of the NEXT certificate before the switch: a real secure connection to the connection's address presenting
     * it. Null when the far end took it; otherwise why not ({@code INT_CREDENTIAL_REFUSED}: the far end refused it).
     */
    Refused testNext(IntegrationConnection connection);

    /** For the gated job: switches every NEXT whose time has come; the ones switched. */
    List<View> switchDue(Instant now);

    /** For the gated job: certificates within 30, 7 or 1 days of their end, or past it. */
    List<Expiring> expiring(Instant now);
}
