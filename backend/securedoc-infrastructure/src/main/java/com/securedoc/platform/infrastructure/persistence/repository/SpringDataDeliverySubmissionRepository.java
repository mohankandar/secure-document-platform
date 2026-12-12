package com.securedoc.platform.infrastructure.persistence.repository;
import com.securedoc.platform.infrastructure.persistence.entity.DeliverySubmissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional; import java.util.UUID;
public interface SpringDataDeliverySubmissionRepository extends JpaRepository<DeliverySubmissionEntity,UUID>{
    /** The case's own submission of the cycle (task 0312: not its SPLITS part). */
    Optional<DeliverySubmissionEntity> findByTenantIdAndPackageIdAndExportCycleAndPartIsNull(UUID tenantId, UUID packageId, int exportCycle);
    Optional<DeliverySubmissionEntity> findByTenantIdAndPackageIdAndExportCycleAndPart(UUID tenantId, UUID packageId, int exportCycle, String part);
}
