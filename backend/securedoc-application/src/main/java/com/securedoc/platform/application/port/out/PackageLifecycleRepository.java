package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.lifecycle.PackageLifecycle;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface PackageLifecycleRepository {
    /** Task 0137: the case statuses the retention purge may touch; the purge queries choose them in SQL. */
    Set<PackageStatus> PURGE_STATUSES = EnumSet.of(PackageStatus.COMPLETED, PackageStatus.FAILED,
            PackageStatus.REJECTED, PackageStatus.CANCELLED, PackageStatus.VAULTED, PackageStatus.APPROVED);

    Optional<PackageLifecycle> findByPackageIdAndTenantId(PackageId packageId, TenantId tenantId);
    void save(PackageLifecycle lifecycle);
    List<PackageLifecycle> findDueRedactedPurge(Instant now, int limit);
    List<PackageLifecycle> findDueFinalPurge(Instant now, int limit);

    /**
     * Task 0137 (LV-003): one page of the rows due for the redacted-copy purge, after {@code after} (null: from the
     * first), cases in {@link #PURGE_STATUSES} only, in a stable order, so the purge can move past rows it skips. This
     * default pages over {@link #findDueRedactedPurge} (the stores used by the unit tests).
     */
    default List<PackageLifecycle> findDueRedactedPurgeAfter(Instant now, PackageLifecycle after, int limit) {
        return pageAfter(findDueRedactedPurge(now, Integer.MAX_VALUE), after, limit);
    }

    /** Task 0137 (LV-003): as {@link #findDueRedactedPurgeAfter}, for the final purge. */
    default List<PackageLifecycle> findDueFinalPurgeAfter(Instant now, PackageLifecycle after, int limit) {
        return pageAfter(findDueFinalPurge(now, Integer.MAX_VALUE), after, limit);
    }

    /** Reconciles Dashboard visibility for any package whose final processing retention already completed. */
    default List<PackageLifecycle> findPurgedPackagesNeedingDashboardHide(int limit) {
        return findPurgedCompletedExportsNeedingDashboardHide(limit);
    }

    /** Compatibility hook retained for focused/unit fakes created by the frozen FIX1/FIX2 baseline. */
    @Deprecated
    default List<PackageLifecycle> findPurgedCompletedExportsNeedingDashboardHide(int limit) {
        return List.of();
    }

    /** The rows after {@code after} (by case), at most {@code limit}. */
    private static List<PackageLifecycle> pageAfter(List<PackageLifecycle> all, PackageLifecycle after, int limit) {
        int from = 0;
        if (after != null) {
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).packageId().equals(after.packageId())) {
                    from = i + 1;
                    break;
                }
            }
        }
        List<PackageLifecycle> page = new ArrayList<>();
        for (int i = from; i < all.size() && page.size() < limit; i++) page.add(all.get(i));
        return page;
    }
}
