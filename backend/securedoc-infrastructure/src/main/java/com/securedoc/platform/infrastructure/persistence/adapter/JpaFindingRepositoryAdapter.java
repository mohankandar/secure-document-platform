package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.domain.business.RedactionStyle;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.infrastructure.persistence.entity.FindingEntity;
import com.securedoc.platform.infrastructure.persistence.repository.SpringDataFindingRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class JpaFindingRepositoryAdapter implements FindingRepository {

    private final SpringDataFindingRepository jpaRepo;

    public JpaFindingRepositoryAdapter(SpringDataFindingRepository jpaRepo) {
        this.jpaRepo = jpaRepo;
    }

    @Override
    public void save(Finding finding) {
        Optional<FindingEntity> existing = jpaRepo.findByIdAndTenantId(
                finding.id().value(), finding.tenantId().value());
        if (existing.isPresent()) {
            updateEntity(finding, existing.get());
            jpaRepo.save(existing.get());
        } else {
            jpaRepo.save(toNewEntity(finding));
        }
    }

    /**
     * Task 0023 (D5, #160). The stored row is read and must still be DETECTED; the save then carries that row's
     * version, so a decision committed in between fails the version check. Both cases answer false.
     */
    @Override
    public boolean saveDecisionIfPending(Finding decided) {
        Optional<FindingEntity> stored = jpaRepo.findByIdAndTenantId(decided.id().value(), decided.tenantId().value());
        if (stored.isEmpty() || !FindingStatus.DETECTED.name().equals(stored.get().getStatus())) {
            return false;
        }
        updateEntity(decided, stored.get());
        try {
            jpaRepo.save(stored.get());
            return true;
        } catch (OptimisticLockingFailureException concurrentDecision) {
            return false;
        }
    }

    @Override
    public void saveAll(List<Finding> findings) {
        // Upsert each finding individually so an already-persisted finding is updated in place
        // (preserving its JPA @Version) instead of being merged as a fresh version=0 entity, which
        // would raise StaleObjectStateException when the row already exists at a higher version
        // (e.g. a finding confirmed during focused review and then marked REDACTED on resume).
        for (Finding finding : findings) {
            save(finding);
        }
    }

    @Override
    public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenantId) {
        return jpaRepo.findByIdAndTenantId(id.value(), tenantId.value())
                .map(this::toDomain);
    }

    @Override
    public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) {
        return jpaRepo.findByDocumentIdAndTenantId(documentId.value(), tenantId.value())
                .stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public List<Finding> findDetectedByDocumentIds(java.util.Collection<DocumentId> documentIds, TenantId tenantId) {
        if (documentIds.isEmpty()) return List.of();
        return jpaRepo.findByTenantIdAndStatusAndDocumentIdIn(tenantId.value(),
                        com.securedoc.platform.domain.finding.FindingStatus.DETECTED.name(),
                        documentIds.stream().map(DocumentId::value).distinct().toList())
                .stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenantId) {
        jpaRepo.deleteByDocumentIdAndTenantId(documentId.value(), tenantId.value());
    }

    private FindingEntity toNewEntity(Finding finding) {
        FindingEntity entity = new FindingEntity();
        entity.setId(finding.id().value());
        entity.setTenantId(finding.tenantId().value());
        entity.setDocumentId(finding.documentId().value());
        entity.setEntityType(finding.kind());
        entity.setPageNumber(finding.location().pageNumber());
        entity.setStartOffset(finding.location().startOffset());
        entity.setEndOffset(finding.location().endOffset());
        entity.setConfidence(finding.confidence().value());
        entity.setDetectorName(finding.detectorSource().detectorName());
        entity.setDetectorVersion(finding.detectorSource().version());
        entity.setFoundBy(finding.origin().encodePaths());
        entity.setAiModels(finding.origin().encodeModels());
        persistBoundingBox(finding.location(), entity);
        persistPlacement(finding, entity);
        persistDecision(finding, entity);
        // Task 0313: written once, with the new row; erased by the retention job, never by an update.
        entity.setValueFingerprint(finding.valueFingerprint());
        entity.setEvidence(finding.evidence() == null ? null : finding.evidence().encode());
        entity.setStatus(finding.status().name());
        entity.setRedactionStyle(finding.redactionStyle().name());
        entity.setDetectedAt(finding.detectedAt());
        entity.setUpdatedAt(finding.updatedAt());
        return entity;
    }

    private void updateEntity(Finding finding, FindingEntity entity) {
        entity.setStatus(finding.status().name());
        entity.setUpdatedAt(finding.updatedAt());
        persistBoundingBox(finding.location(), entity);
        persistPlacement(finding, entity);
        persistDecision(finding, entity);
    }

    /** Task 0294: the last decision; a finding read back without one keeps what is stored (never cleared). */
    private static void persistDecision(Finding finding, FindingEntity entity) {
        com.securedoc.platform.domain.finding.FindingDecision d = finding.decision();
        if (d == null) return;
        entity.setDecidedBy(d.decidedBy());
        entity.setDecidedAt(d.decidedAt());
        entity.setHeldReason(d.heldReason());
    }

    /** Task 0105: a finding saved before it has none; what is stored is never cleared. */
    private void persistPlacement(Finding finding, FindingEntity entity) {
        com.securedoc.platform.domain.finding.FindingPlacement p = finding.placement();
        if (p == null) return;
        entity.setReader(p.reader().name());
        entity.setMethod(p.method().name());
        entity.setPlacement(p.how().name());
        entity.setPersonReason(p.reason() == null || p.reason().length() <= 48 ? p.reason() : p.reason().substring(0, 48));
        entity.setPlacedBy(p.placedBy() == null ? null : p.placedBy().value());
        entity.setPlacedAt(p.placedAt());
        entity.setLabelWords(p.labelWords());
    }

    private void persistBoundingBox(FindingLocation location, FindingEntity entity) {
        if (location.hasBoundingBox()) {
            FindingLocation.BoundingBox box = location.boundingBox();
            entity.setBboxLeft(box.left());
            entity.setBboxTop(box.top());
            entity.setBboxWidth(box.width());
            entity.setBboxHeight(box.height());
        } else {
            entity.setBboxLeft(null);
            entity.setBboxTop(null);
            entity.setBboxWidth(null);
            entity.setBboxHeight(null);
        }
    }

    private Finding toDomain(FindingEntity entity) {
        Finding finding = reconstitute(entity);
        finding.applyPlacement(placement(entity));
        finding.applyValueFingerprint(entity.getValueFingerprint());
        finding.applyEvidence(evidence(entity.getEvidence()));
        // Task 0294: null for a finding undecided or decided before task 0294.
        if (entity.getDecidedBy() != null && entity.getDecidedAt() != null) {
            finding.applyDecision(new com.securedoc.platform.domain.finding.FindingDecision(
                    entity.getDecidedBy(), entity.getDecidedAt(), entity.getHeldReason()));
        }
        return finding;
    }

    /** Task 0105: null for a finding saved before it, or with a name this version does not know. */
    private static com.securedoc.platform.domain.finding.FindingPlacement placement(FindingEntity entity) {
        if (entity.getReader() == null || entity.getMethod() == null || entity.getPlacement() == null) return null;
        try {
            return new com.securedoc.platform.domain.finding.FindingPlacement(
                    com.securedoc.platform.domain.finding.FindingPlacement.Reader.valueOf(entity.getReader()),
                    com.securedoc.platform.domain.finding.FindingPlacement.Method.valueOf(entity.getMethod()),
                    com.securedoc.platform.domain.finding.FindingPlacement.How.valueOf(entity.getPlacement()),
                    entity.getPersonReason(),
                    entity.getPlacedBy() == null ? null : com.securedoc.platform.domain.identity.ActorId.of(entity.getPlacedBy()),
                    entity.getPlacedAt(),
                    entity.getLabelWords());
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private Finding reconstitute(FindingEntity entity) {
        Finding finding = rebuild(entity);
        // Task 0317: a kind this version has no constant for is a data-only kind of the kinds list: read as CUSTOM
        // carrying its key, so it is kept and covered as stored (fail closed), never dropped or refused.
        String stored = entity.getEntityType();
        if (finding.entityType() == EntityType.CUSTOM && !isBuiltIn(stored) && !RETIRED.contains(stored)) {
            finding.applyKindKey(stored);
        }
        return finding;
    }

    /**
     * Task 0318: a stored evidence record; one this release cannot read (a later version) is not recorded, never a
     * failure: the record only explains, it decides nothing, so the finding is read as before.
     */
    private static com.securedoc.platform.domain.finding.CandidateEvidence evidence(String stored) {
        try {
            return com.securedoc.platform.domain.finding.CandidateEvidence.decode(stored);
        } catch (IllegalArgumentException unreadable) {
            org.slf4j.LoggerFactory.getLogger(JpaFindingRepositoryAdapter.class).warn("FINDING_EVIDENCE_UNREADABLE");
            return null;
        }
    }

    private static final java.util.Set<String> RETIRED = java.util.Set.of("FINANCIAL_ACCOUNT", "GOVERNMENT_ID");

    private static boolean isBuiltIn(String stored) {
        for (EntityType t : EntityType.values()) if (t.name().equals(stored)) return true;
        return false;
    }

    private Finding rebuild(FindingEntity entity) {
        FindingLocation location = rehydrateLocation(entity);

        return Finding.reconstitute(
                FindingId.of(entity.getId()),
                TenantId.of(entity.getTenantId()),
                DocumentId.of(entity.getDocumentId()),
                entityType(entity.getEntityType()),
                location,
                Confidence.of(entity.getConfidence()),
                new DetectorSource(entity.getDetectorName(), entity.getDetectorVersion()),
                entity.getDetectedAt(),
                FindingStatus.valueOf(entity.getStatus()),
                List.of(), // evidence history not persisted in this table
                entity.getUpdatedAt(),
                com.securedoc.platform.domain.finding.FindingOrigin.decode(entity.getFoundBy(), entity.getAiModels()),
                // A style this version doesn't know removes the value in full.
                RedactionStyle.KEEP_LAST_FOUR.name().equals(entity.getRedactionStyle())
                        ? RedactionStyle.KEEP_LAST_FOUR : RedactionStyle.REMOVE_FULLY
        );
    }

    /** Task 0062: a stored finding of a removed kind (FINANCIAL_ACCOUNT, GOVERNMENT_ID) is still read, as CUSTOM. */
    private static EntityType entityType(String stored) {
        return switch (stored) {
            case "FINANCIAL_ACCOUNT", "GOVERNMENT_ID" -> EntityType.CUSTOM;
            default -> isBuiltIn(stored) ? EntityType.valueOf(stored) : EntityType.CUSTOM;
        };
    }

    private FindingLocation rehydrateLocation(FindingEntity entity) {
        if (entity.getBboxLeft() != null && entity.getBboxTop() != null
                && entity.getBboxWidth() != null && entity.getBboxHeight() != null) {
            FindingLocation.BoundingBox box = FindingLocation.BoundingBox.of(
                    entity.getBboxLeft(), entity.getBboxTop(),
                    entity.getBboxWidth(), entity.getBboxHeight());
            return FindingLocation.withBounds(
                    entity.getPageNumber(), entity.getStartOffset(), entity.getEndOffset(), box);
        }
        return FindingLocation.textOnly(entity.getPageNumber(), entity.getStartOffset(), entity.getEndOffset());
    }
}
