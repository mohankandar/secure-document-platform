package com.securedoc.platform.infrastructure.persistence.repository;

import com.securedoc.platform.infrastructure.persistence.entity.PackageLifecycleEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataPackageLifecycleRepository extends JpaRepository<PackageLifecycleEntity, UUID> {
    Optional<PackageLifecycleEntity> findByPackageIdAndTenantId(UUID packageId, UUID tenantId);

    @Query("select p from PackageLifecycleEntity p where p.purgedAt is null and p.redactedPurgedAt is null and p.redactedDeleteAt is not null and p.redactedDeleteAt <= :now order by p.redactedDeleteAt asc")
    List<PackageLifecycleEntity> findDueRedacted(@Param("now") Instant now, Pageable pageable);

    @Query("select p from PackageLifecycleEntity p where p.purgedAt is null and p.originalPurgedAt is null and ((p.successfulExportCycles > 0 and p.originalDeleteAt is not null and p.originalDeleteAt <= :now) or ((p.successfulExportCycles = 0 or p.originalDeleteAt is null) and p.technicalHoldUntil is not null and p.technicalHoldUntil <= :now)) order by p.updatedAt asc")
    List<PackageLifecycleEntity> findDueFinal(@Param("now") Instant now, Pageable pageable);

    /**
     * Task 0137 (LV-003): due for the redacted-copy purge, only cases in a status the purge may touch (the check was in
     * memory, so 100 cases still being worked on stopped the purge everywhere), after the cursor
     * {@code (afterKey, afterId)}, in the order {@code (redacted_delete_at, package_id)}.
     */
    @Query(value = """
            SELECT l.* FROM package_lifecycles l
              JOIN document_packages p ON p.id = l.package_id AND p.tenant_id = l.tenant_id
             WHERE l.purged_at IS NULL AND l.redacted_purged_at IS NULL
               AND l.redacted_delete_at IS NOT NULL AND l.redacted_delete_at <= :now
               AND p.status IN (:statuses)
               AND (l.redacted_delete_at, l.package_id) > (:afterKey, :afterId)
             ORDER BY l.redacted_delete_at, l.package_id
             LIMIT :limit
            """, nativeQuery = true)
    List<PackageLifecycleEntity> findDueRedactedAfter(@Param("now") Instant now,
                                                      @Param("statuses") java.util.Collection<String> statuses,
                                                      @Param("afterKey") Instant afterKey,
                                                      @Param("afterId") UUID afterId,
                                                      @Param("limit") int limit);

    /** Task 0137 (LV-003): as {@link #findDueFinal}, terminal cases only, after the cursor, in {@code (updated_at, package_id)} order. */
    @Query(value = """
            SELECT l.* FROM package_lifecycles l
              JOIN document_packages p ON p.id = l.package_id AND p.tenant_id = l.tenant_id
             WHERE l.purged_at IS NULL AND l.original_purged_at IS NULL
               AND ((l.successful_export_cycles > 0 AND l.original_delete_at IS NOT NULL AND l.original_delete_at <= :now)
                    OR ((l.successful_export_cycles = 0 OR l.original_delete_at IS NULL)
                        AND l.technical_hold_until IS NOT NULL AND l.technical_hold_until <= :now))
               AND p.status IN (:statuses)
               AND (l.updated_at, l.package_id) > (:afterKey, :afterId)
             ORDER BY l.updated_at, l.package_id
             LIMIT :limit
            """, nativeQuery = true)
    List<PackageLifecycleEntity> findDueFinalAfter(@Param("now") Instant now,
                                                   @Param("statuses") java.util.Collection<String> statuses,
                                                   @Param("afterKey") Instant afterKey,
                                                   @Param("afterId") UUID afterId,
                                                   @Param("limit") int limit);

    @Query("select l from PackageLifecycleEntity l, DocumentPackageEntity p "
            + "where p.id = l.packageId and p.tenantId = l.tenantId "
            + "and p.dashboardHiddenAt is null and l.purgedAt is not null "
            + "and ((p.status = 'COMPLETED' and l.successfulExportCycles > 0) "
            + "or (p.status = 'FAILED' and l.successfulExportCycles = 0) or p.status = 'REJECTED') "
            + "order by l.purgedAt asc")
    List<PackageLifecycleEntity> findPurgedPackagesNeedingDashboardHide(Pageable pageable);
}
