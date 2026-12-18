package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.TenantLifecyclePolicyRepository;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import com.securedoc.platform.infrastructure.persistence.entity.TenantLifecyclePolicyEntity;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataTenantLifecyclePolicyRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

@Component
public class JpaTenantLifecyclePolicyRepositoryAdapter implements TenantLifecyclePolicyRepository {
    private final SpringDataTenantLifecyclePolicyRepository repository;

    public JpaTenantLifecyclePolicyRepositoryAdapter(SpringDataTenantLifecyclePolicyRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<TenantLifecyclePolicy> findByTenantId(TenantId tenantId) {
        return repository.findById(tenantId.value()).map(this::toDomain);
    }

    @Override
    public void save(TenantLifecyclePolicy policy) {
        TenantLifecyclePolicyEntity entity = repository.findById(policy.tenantId().value())
                .orElseGet(TenantLifecyclePolicyEntity::new);
        entity.setTenantId(policy.tenantId().value());
        entity.setOriginalRetentionHours(policy.originalRetentionHours());
        entity.setRedactedCacheHours(policy.redactedCacheHours());
        entity.setNeverExportedHoldHours(policy.neverExportedHoldHours());
        entity.setFinalApprovalRequired(policy.finalApprovalRequired());
        entity.setUpdatedAt(policy.updatedAt());
        // Written only when the row is made: the column is not updatable, the years have their own update below.
        entity.setRecordRetentionYears(policy.recordRetentionYears());
        repository.save(entity);
    }

    @Override
    public void saveRecordRetentionYears(TenantId tenantId, int years, Instant at) {
        if (repository.updateRecordRetentionYears(tenantId.value(), years, at) == 0) {
            save(TenantLifecyclePolicy.defaults(tenantId).withRecordRetentionYears(years, at));
        }
    }

    private TenantLifecyclePolicy toDomain(TenantLifecyclePolicyEntity entity) {
        return TenantLifecyclePolicy.fromStored(
                TenantId.of(entity.getTenantId()), entity.getOriginalRetentionHours(), entity.getRedactedCacheHours(),
                entity.getNeverExportedHoldHours(), entity.isFinalApprovalRequired(), entity.getUpdatedAt(),
                entity.getRecordRetentionYears());
    }
}
