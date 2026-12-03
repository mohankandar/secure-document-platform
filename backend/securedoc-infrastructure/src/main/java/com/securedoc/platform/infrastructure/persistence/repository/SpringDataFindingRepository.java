package com.securedoc.platform.infrastructure.persistence.repository;

import com.securedoc.platform.infrastructure.persistence.entity.FindingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataFindingRepository extends JpaRepository<FindingEntity, UUID> {

    Optional<FindingEntity> findByIdAndTenantId(UUID id, UUID tenantId);

    List<FindingEntity> findByDocumentIdAndTenantId(UUID documentId, UUID tenantId);

    /** Task 0186: the findings of these documents in one status (index idx_findings_tenant_document, migration 003). */
    List<FindingEntity> findByTenantIdAndStatusAndDocumentIdIn(UUID tenantId, String status, java.util.Collection<UUID> documentIds);

    @Transactional
    long deleteByDocumentIdAndTenantId(UUID documentId, UUID tenantId);
}
