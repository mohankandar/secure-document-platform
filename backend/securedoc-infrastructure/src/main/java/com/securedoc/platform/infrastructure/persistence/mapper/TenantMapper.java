package com.securedoc.platform.infrastructure.persistence.mapper;

import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.tenant.Capability;
import com.securedoc.platform.domain.tenant.CapabilityStatus;
import com.securedoc.platform.domain.tenant.Tenant;
import com.securedoc.platform.domain.tenant.TenantCapabilityProfile;
import com.securedoc.platform.domain.tenant.TenantStatus;
import com.securedoc.platform.infrastructure.persistence.entity.TenantCapabilityEntity;
import com.securedoc.platform.infrastructure.persistence.entity.TenantEntity;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class TenantMapper {

    private TenantMapper() {
    }

    /**
     * Converts a TenantEntity and its separately-loaded capabilities to a domain Tenant.
     */
    public static Tenant toDomain(TenantEntity entity, List<TenantCapabilityEntity> capabilities) {
        Map<Capability, CapabilityStatus> capMap = new EnumMap<>(Capability.class);
        for (TenantCapabilityEntity cap : capabilities) {
            capMap.put(Capability.valueOf(cap.getCapability()), CapabilityStatus.valueOf(cap.getStatus()));
        }
        TenantCapabilityProfile profile = TenantCapabilityProfile.of(capMap);

        return Tenant.reconstitute(
                TenantId.of(entity.getId()),
                entity.getName(),
                entity.getSlug(),
                entity.getCreatedAt(),
                TenantStatus.valueOf(entity.getStatus()),
                profile,
                entity.getUpdatedAt()
        );
    }
}
