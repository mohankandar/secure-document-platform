package com.securedoc.platform.infrastructure.persistence.repository;

import com.securedoc.platform.infrastructure.persistence.entity.TenantLifecyclePolicyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public interface SpringDataTenantLifecyclePolicyRepository extends JpaRepository<TenantLifecyclePolicyEntity, UUID> {
    /** The record years alone; the number of rows changed (0 when the entity has no row yet). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update TenantLifecyclePolicyEntity e set e.recordRetentionYears = :years, e.updatedAt = :at where e.tenantId = :tenant")
    int updateRecordRetentionYears(@Param("tenant") UUID tenant, @Param("years") int years, @Param("at") Instant at);
}
