package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Set;

/**
 * Task 0317: an entity's switches for the kinds that exist as data only in the kinds list (no code constant, such as
 * card expiry), stored by their key beside the catalog kinds' switches. A kind with no row is off.
 */
public interface ListKindSettings {

    /** The data-only kinds this entity has on, by key. */
    Set<String> enabled(TenantId tenantId);

    /** Stores one switch per data-only kind of the list: on for the keys given, off for the others. */
    void save(TenantId tenantId, Set<String> enabled, Instant at);
}
