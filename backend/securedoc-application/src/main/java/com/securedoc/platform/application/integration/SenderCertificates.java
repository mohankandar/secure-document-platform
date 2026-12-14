package com.securedoc.platform.application.integration;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Task 0309b: which sender certificates a connection accepts. Where the fingerprints are kept (and how slots and switches
 * work) is the store's business, not this port's: the schema waits for the owner's word.
 */
@FunctionalInterface
public interface SenderCertificates {

    /**
     * Empty: the connection does not ask for a sender certificate (today's behaviour). Otherwise the SHA-256 fingerprints
     * (lower-case hex, no separators) it accepts at {@code now}; an empty set accepts none.
     */
    Optional<Set<String>> acceptedAt(TenantId tenant, IntegrationConnectionId connection, Instant now);

    /** Until a store is agreed: no connection asks for a sender certificate. */
    SenderCertificates NONE = (tenant, connection, now) -> Optional.empty();
}
