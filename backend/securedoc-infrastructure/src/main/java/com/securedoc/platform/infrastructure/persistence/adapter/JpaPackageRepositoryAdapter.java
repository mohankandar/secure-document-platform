package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.entity.DocumentPackageEntity;
import com.securedoc.platform.infrastructure.persistence.mapper.DocumentMapper;
import com.securedoc.platform.infrastructure.persistence.mapper.DocumentPackageMapper;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentPackageRepository;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataDocumentRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;

@Component
public class JpaPackageRepositoryAdapter implements PackageRepository {

    private final SpringDataDocumentPackageRepository packageRepo;
    private final SpringDataDocumentRepository documentRepo;

    public JpaPackageRepositoryAdapter(SpringDataDocumentPackageRepository packageRepo,
                                        SpringDataDocumentRepository documentRepo) {
        this.packageRepo = packageRepo;
        this.documentRepo = documentRepo;
    }

    @Override
    public void save(DocumentPackage documentPackage) {
        Optional<DocumentPackageEntity> existing = packageRepo.findByIdAndTenantId(
                documentPackage.id().value(), documentPackage.tenantId().value());
        if (existing.isPresent()) {
            DocumentPackageMapper.updateEntity(documentPackage, existing.get());
            packageRepo.save(existing.get());
        } else {
            packageRepo.save(DocumentPackageMapper.toNewEntity(documentPackage));
        }
    }

    @Override
    public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId tenantId) {
        return packageRepo.findByIdAndTenantId(id.value(), tenantId.value())
                .map(this::toDomainWithDocuments);
    }

    @Override
    public boolean changeStatus(DocumentPackage documentPackage, java.util.Set<PackageStatus> from) {
        return packageRepo.changeStatus(documentPackage.id().value(), documentPackage.tenantId().value(),
                documentPackage.status().name(), documentPackage.updatedAt(),
                from.stream().map(Enum::name).toList()) == 1;
    }

    /**
     * Task 0039: a row lock on the case ({@code SELECT … FOR UPDATE}), released when the transaction commits or rolls
     * back. Taken only inside a read-write transaction: manual upload and push/scanner intake run in one. The scheduled
     * watched folder and polling run without one; opening one for them would change what their failures roll back, so
     * they keep their current behaviour (their own case, files counted before the case is made).
     */
    @Override
    public void lockForUpdate(PackageId id, TenantId tenantId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return;
        }
        packageRepo.lockByIdAndTenantId(id.value(), tenantId.value());
    }

    @Override
    public List<DocumentPackage> findByTenantId(TenantId tenantId, int offset, int limit) {
        int page = offset / Math.max(limit, 1);
        return packageRepo.findByTenantId(tenantId.value(), PageRequest.of(page, limit))
                .stream()
                .map(this::toDomainWithDocuments)
                .toList();
    }

    /** Task 0135 (LV-001): the review statuses are chosen in SQL, so no case in Review is cut off by a page of other cases. */
    @Override
    public List<DocumentPackage> findInReview(TenantId tenantId) {
        return packageRepo.findByTenantIdAndStatusInOrderByCreatedAtAscIdAsc(tenantId.value(),
                        List.of(PackageStatus.PENDING_REVIEW.name(), PackageStatus.IN_REVIEW.name()))
                .stream()
                .map(this::toDomainWithDocuments)
                .toList();
    }

    @Override
    public List<DocumentPackage> findEmptyCasesCreatedBefore(java.time.Instant cutoff, int limit) {
        return packageRepo.findByStatusAndCreatedAtBeforeAndDashboardHiddenAtIsNullOrderByCreatedAtAsc(
                        com.securedoc.platform.domain.document.PackageStatus.CREATED.name(), cutoff, PageRequest.of(0, Math.max(1, limit)))
                .stream()
                .map(this::toDomainWithDocuments)
                .filter(pkg -> pkg.documentCount() == 0)
                .toList();
    }

    @Override
    public List<DocumentPackage> findDashboardCases(TenantId tenantId, int offset, int limit) {
        int page = offset / Math.max(limit, 1);
        return packageRepo.findByTenantIdAndDashboardHiddenAtIsNullOrderByCreatedAtAscIdAsc(tenantId.value(), PageRequest.of(page, limit))
                .stream()
                .map(this::toDomainWithDocuments)
                .toList();
    }


    @Override
    public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId tenantId, String fingerprint) {
        return packageRepo.findByTenantIdAndIntakeFingerprint(tenantId.value(), fingerprint)
                .map(this::toDomainWithDocuments);
    }

    @Override
    public List<DocumentPackage> findByStatusAfter(PackageStatus status, PackageId after, int limit) {
        return packageRepo.findByStatusAndIdGreaterThanOrderByIdAsc(status.name(),
                        after == null ? new java.util.UUID(0L, 0L) : after.value(),
                        PageRequest.of(0, limit))
                .stream()
                .map(this::toDomainWithDocuments)
                .toList();
    }

    @Override
    public List<DocumentPackage> findByStatus(PackageStatus status, int limit) {
        return packageRepo.findByStatus(status.name(), PageRequest.of(0, limit))
                .stream()
                .map(this::toDomainWithDocuments)
                .toList();
    }

    @Override
    public List<DocumentPackage> findEmptyCasesCreatedBeforeAfter(java.time.Instant cutoff, DocumentPackage after, int limit) {
        java.time.Instant key = after == null ? java.time.Instant.parse("1970-01-01T00:00:00Z") : after.createdAt();
        java.util.UUID id = after == null ? new java.util.UUID(0L, 0L) : after.id().value();
        return packageRepo.findEmptyCasesAfter(cutoff, key, id, Math.max(1, limit)).stream()
                .map(this::toDomainWithDocuments)
                .toList();
    }

    private DocumentPackage toDomainWithDocuments(DocumentPackageEntity entity) {
        List<Document> documents = documentRepo.findByPackageIdAndTenantId(entity.getId(), entity.getTenantId())
                .stream()
                .map(DocumentMapper::toDomain)
                .toList();
        return DocumentPackageMapper.toDomain(entity, documents);
    }
}
