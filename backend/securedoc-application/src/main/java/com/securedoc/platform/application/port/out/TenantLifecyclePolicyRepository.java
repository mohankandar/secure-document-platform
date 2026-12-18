package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;

import java.time.Instant;
import java.util.Optional;

public interface TenantLifecyclePolicyRepository {
    Optional<TenantLifecyclePolicy> findByTenantId(TenantId tenantId);

    /** The files' keep times; an entity's record years are written only when its row is first made. */
    void save(TenantLifecyclePolicy policy);

    /**
     * The record years alone, so the files' keep times saved at the same moment are never undone by them, nor they by
     * the keep times.
     */
    default void saveRecordRetentionYears(TenantId tenantId, int years, Instant at) {
        save(findByTenantId(tenantId).orElseGet(() -> TenantLifecyclePolicy.defaults(tenantId)).withRecordRetentionYears(years, at));
    }
}
