package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * Outbound port for persisting and querying document packages.
 */
public interface PackageRepository {

    void save(DocumentPackage documentPackage);

    Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId tenantId);

    /**
     * Task 0039: locks the case until the current transaction ends, so a check on its files and the file added after it
     * can't interleave with another upload to the same case. Call it before the case is read. Without a transaction
     * there is nothing to hold the lock, and it does nothing. The default does nothing (in-memory copies used in tests
     * have no concurrent writers).
     */
    default void lockForUpdate(PackageId id, TenantId tenantId) {
    }

    /**
     * Task 0071: saves the case's new status only while the stored one is still among {@code from}; false when another
     * person's decision (a rejection, an approval) came first. Decided in the database, so a decision that read the case
     * earlier can't overwrite a newer one. The default, for in-memory copies in tests, saves.
     */
    default boolean changeStatus(DocumentPackage documentPackage, java.util.Set<PackageStatus> from) {
        save(documentPackage);
        return true;
    }

    List<DocumentPackage> findByTenantId(TenantId tenantId, int offset, int limit);

    /**
     * Task 0135 (LV-001): every case of the entity waiting in Review (PENDING_REVIEW or IN_REVIEW), each with its
     * documents, oldest first (then by id). No cut-off: a case in Review must never be left out of the queue or its count.
     * The database adapter selects them in SQL; this default, for in-memory copies in tests, reads every case once.
     */
    default List<DocumentPackage> findInReview(TenantId tenantId) {
        return findByTenantId(tenantId, 0, Integer.MAX_VALUE).stream()
                .filter(pkg -> pkg.status() == PackageStatus.PENDING_REVIEW || pkg.status() == PackageStatus.IN_REVIEW)
                .sorted(java.util.Comparator.comparing(DocumentPackage::createdAt)
                        .thenComparing(pkg -> pkg.id().value()))
                .toList();
    }

    /** Task 0111: the cases the dashboard lists (none it hides), oldest first, in an order stable across pages. */
    default List<DocumentPackage> findDashboardCases(TenantId tenantId, int offset, int limit) {
        return findByTenantId(tenantId, offset, limit);
    }

    /** Task 0111: candidates for closing as expired: CREATED, not hidden, opened before the cut-off, oldest first. */
    default List<DocumentPackage> findEmptyCasesCreatedBefore(java.time.Instant cutoff, int limit) {
        return List.of();
    }

    /**
     * Task 0137 (LV-023): one page of the candidates for closing as expired, after {@code after} (null: from the
     * first): CREATED, not hidden, opened before the cut-off, <b>without documents and not an API submission</b> (both
     * chosen in SQL, so cases with files no longer fill the page), oldest first in a stable order. This default pages
     * over {@link #findEmptyCasesCreatedBefore} (the stores used by the unit tests).
     */
    default List<DocumentPackage> findEmptyCasesCreatedBeforeAfter(java.time.Instant cutoff, DocumentPackage after,
                                                                   int limit) {
        List<DocumentPackage> all = findEmptyCasesCreatedBefore(cutoff, Integer.MAX_VALUE);
        int from = 0;
        if (after != null) {
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id().equals(after.id())) {
                    from = i + 1;
                    break;
                }
            }
        }
        return all.subList(Math.min(from, all.size()), Math.min(all.size(), from + Math.max(1, limit)));
    }

    Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId tenantId, String fingerprint);

    /**
     * Internal/system work-discovery operation used by ProcessingWorker.
     * Returns packages with the given status for background processing.
     * After discovery, processing must continue using each package's own tenantId.
     */
    List<DocumentPackage> findByStatus(PackageStatus status, int limit);

    /**
     * Task 0361: the cases in {@code status} whose id comes after {@code after} (null: from the start), in id order, at
     * most {@code limit}: a keyset walk, so every case is reached. Every entity's cases (system work).
     */
    default List<DocumentPackage> findByStatusAfter(PackageStatus status, PackageId after, int limit) {
        throw new UnsupportedOperationException("findByStatusAfter");
    }
}
