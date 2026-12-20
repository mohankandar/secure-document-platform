package com.securedoc.platform.infrastructure.persistence.repository;

import com.securedoc.platform.infrastructure.persistence.entity.IntegrationConnectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataIntegrationConnectionRepository extends JpaRepository<IntegrationConnectionEntity, UUID> {
    List<IntegrationConnectionEntity> findByTenantIdOrderByNameAsc(UUID tenantId);
    Optional<IntegrationConnectionEntity> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<IntegrationConnectionEntity> findByTenantIdAndClientPrincipalAndProviderTypeAndEnabledTrue(
            UUID tenantId, String clientPrincipal, String providerType);
    List<IntegrationConnectionEntity> findByPurposeAndDirectionAndProviderTypeAndEnabledTrueOrderByNameAsc(
            String purpose, String direction, String providerType);
    List<IntegrationConnectionEntity> findByTenantIdAndPurposeAndDirectionAndProviderTypeAndEnabledTrueOrderByNameAsc(
            UUID tenantId, String purpose, String direction, String providerType);
    boolean existsByTenantIdAndNameIgnoreCase(UUID tenantId, String name);
    boolean existsByTenantIdAndNameIgnoreCaseAndIdNot(UUID tenantId, String name, UUID id);
    boolean existsByTenantIdAndClientPrincipal(UUID tenantId, String clientPrincipal);
    boolean existsByTenantIdAndClientPrincipalAndIdNot(UUID tenantId, String clientPrincipal, UUID id);

    /**
     * P1-C delivery must 1: a send, a polling run or a connection test writes its outcome only, and only while the
     * connection is still at the configuration version it used. No setting column and not {@code updated_at} (which
     * says when the settings last changed).
     */
    @Modifying(flushAutomatically = true)
    @Transactional
    @Query("update IntegrationConnectionEntity c set c.healthStatus = :health, c.lastSuccessAt = :lastSuccess,"
            + " c.lastFailureAt = :lastFailure, c.lastFailureCategory = :category"
            + " where c.id = :id and c.tenantId = :tenantId and c.configurationVersion = :version")
    int updateHealth(@Param("id") UUID id, @Param("tenantId") UUID tenantId, @Param("version") int version,
                     @Param("health") String health, @Param("lastSuccess") Instant lastSuccess,
                     @Param("lastFailure") Instant lastFailure, @Param("category") String category);
}
