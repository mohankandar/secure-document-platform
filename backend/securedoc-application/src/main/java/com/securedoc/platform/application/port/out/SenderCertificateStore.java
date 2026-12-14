package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Task 0309b part 2 (owner 10 Dec 2026, option (a)): the sender certificates a receiving connection accepts, and its
 * "Require the sender's certificate" switch. Only a certificate's SHA-256 fingerprint and validity dates are kept.
 * Slots: CURRENT (accepted now), NEXT (accepted from its switch time, or after a switch by hand) and RETIRED.
 */
public interface SenderCertificateStore {

    /** What the screen shows of one accepted certificate: public values only. */
    record View(UUID id, UUID connectionId, UUID tenantId, String state, String sha256, Instant validFrom, Instant validTo,
                Instant switchAt, String addedBy, Instant addedAt, Instant retiredAt) {
    }

    /** One change, with who and when. */
    record Change(int version, String kind, UUID certificate, String sha256, String by, Instant at) {
    }

    /** A certificate that ends soon or has ended (the daily warning). */
    record Expiring(UUID connectionId, UUID tenantId, String state, String sha256, Instant validTo, int threshold,
                    long daysLeft, boolean expired) {
    }

    /** A change that is not allowed: a fixed reason, never a value. */
    final class Refused extends RuntimeException {
        private final String reason;

        public Refused(String reason, String message) {
            super(message, null, false, false);
            this.reason = reason;
        }

        /** NEXT_EXISTS, NO_NEXT, ALREADY_ACCEPTED, ENDED, SWITCH_IN_PAST or NOT_FOUND. */
        public String reason() {
            return reason;
        }
    }

    boolean required(TenantId tenant, IntegrationConnectionId connection);

    /** Sets the switch; a change of it is written to the history. False when the connection is not the entity's. */
    boolean setRequired(TenantId tenant, IntegrationConnectionId connection, boolean required, String by, Instant now);

    /**
     * For the sign-in check, in one read: null when the connection does not require a certificate; otherwise the
     * fingerprints accepted at {@code now} (the current one, and the next one once its switch time has come), only
     * those within their dates.
     */
    Set<String> acceptedIfRequired(TenantId tenant, IntegrationConnectionId connection, Instant now);

    List<View> list(TenantId tenant, IntegrationConnectionId connection);

    List<Change> history(TenantId tenant, IntegrationConnectionId connection);

    /** CURRENT when the connection has none, otherwise NEXT (switched to at {@code switchAt}, or by hand when null). */
    View add(TenantId tenant, IntegrationConnectionId connection, String sha256, Instant validFrom, Instant validTo,
             Instant switchAt, String by, Instant now);

    View switchNow(TenantId tenant, IntegrationConnectionId connection, String by, Instant now);

    View scheduleSwitch(TenantId tenant, IntegrationConnectionId connection, Instant at, String by, Instant now);

    View discardNext(TenantId tenant, IntegrationConnectionId connection, String by, Instant now);

    /** For the gated job: makes every NEXT whose time has come the current one; the ones switched. */
    List<View> switchDue(Instant now);

    /** For the gated job: certificates in use or next within 30, 7 or 1 days of their end, or past it. */
    List<Expiring> expiring(Instant now);
}
