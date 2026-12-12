package com.securedoc.platform.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "findings")
public class FindingEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Column(name = "entity_type", nullable = false)
    private String entityType;

    @Column(name = "page_number", nullable = false)
    private int pageNumber;

    @Column(name = "start_offset", nullable = false)
    private int startOffset;

    @Column(name = "end_offset", nullable = false)
    private int endOffset;

    @Column(name = "confidence", nullable = false)
    private double confidence;

    @Column(name = "detector_name", nullable = false)
    private String detectorName;

    @Column(name = "detector_version", length = com.securedoc.platform.domain.finding.DetectorSource.MAX_VERSION_LENGTH) // task 0150
    private String detectorVersion;

    /** Task 0064 (migration 080): the path(s) that found it, and the AI model(s) that took part. */
    @Column(name = "found_by", length = 64, updatable = false)
    private String foundBy;
    /** Task 0105: how it was read, found and placed (FindingPlacement). Kinds only, never a value. */
    @Column(name = "reader", length = 16)
    private String reader;
    @Column(name = "method", length = 16)
    private String method;
    @Column(name = "placement", length = 24)
    private String placement;
    @Column(name = "person_reason", length = 48)
    private String personReason;
    /** Task 0163: the label phrase the own-label rule saw; never a value. */
    @Column(name = "label_words", length = 120)
    private String labelWords;
    /** Task 0313: a keyed fingerprint of an SSN or ITIN finding's digits, for the case gate only; never a value. */
    @Column(name = "value_fingerprint", length = 200)
    private String valueFingerprint;

    /** Task 0318: the evidence record's stored form (names and numbers only); null when not recorded. */
    @Column(name = "evidence", length = 400)
    private String evidence;

    /** Task 0294: who or what made the last decision (AUTO:<rule> or an actor id), when, and why it was held then. */
    @Column(name = "decided_by", length = 64)
    private String decidedBy;

    @Column(name = "decided_at")
    private java.time.Instant decidedAt;

    @Column(name = "held_reason", length = 32)
    private String heldReason;
    @Column(name = "placed_by")
    private java.util.UUID placedBy;
    @Column(name = "placed_at")
    private java.time.Instant placedAt;

    @Column(name = "ai_models", length = 2000, updatable = false)
    private String aiModels;

    @Column(name = "bbox_left")
    private Double bboxLeft;

    @Column(name = "bbox_top")
    private Double bboxTop;

    @Column(name = "bbox_width")
    private Double bboxWidth;

    @Column(name = "bbox_height")
    private Double bboxHeight;

    @Column(name = "status", nullable = false)
    private String status;

    /** Migration 070 (task 0062): null means removed in full. */
    @Column(name = "redaction_style", updatable = false)
    private String redactionStyle;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public FindingEntity() {
    }

    // --- Getters/Setters ---

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID tenantId) { this.tenantId = tenantId; }

    public UUID getDocumentId() { return documentId; }
    public void setDocumentId(UUID documentId) { this.documentId = documentId; }

    public String getEntityType() { return entityType; }
    public void setEntityType(String entityType) { this.entityType = entityType; }

    public int getPageNumber() { return pageNumber; }
    public void setPageNumber(int pageNumber) { this.pageNumber = pageNumber; }

    public int getStartOffset() { return startOffset; }
    public void setStartOffset(int startOffset) { this.startOffset = startOffset; }

    public int getEndOffset() { return endOffset; }
    public void setEndOffset(int endOffset) { this.endOffset = endOffset; }

    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }

    public String getDetectorName() { return detectorName; }
    public void setDetectorName(String detectorName) { this.detectorName = detectorName; }

    public String getDetectorVersion() { return detectorVersion; }
    public void setDetectorVersion(String detectorVersion) { this.detectorVersion = detectorVersion; }

    public String getFoundBy() { return foundBy; }
    public void setFoundBy(String foundBy) { this.foundBy = foundBy; }
    public String getReader() { return reader; }
    public void setReader(String reader) { this.reader = reader; }
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public String getPlacement() { return placement; }
    public void setPlacement(String placement) { this.placement = placement; }
    public String getPersonReason() { return personReason; }
    public String getLabelWords() { return labelWords; }
    public void setLabelWords(String labelWords) { this.labelWords = labelWords; }
    public String getValueFingerprint() { return valueFingerprint; }
    public String getEvidence() { return evidence; }
    public void setEvidence(String evidence) { this.evidence = evidence; }
    public void setValueFingerprint(String valueFingerprint) { this.valueFingerprint = valueFingerprint; }
    public String getDecidedBy() { return decidedBy; }
    public void setDecidedBy(String decidedBy) { this.decidedBy = decidedBy; }
    public java.time.Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(java.time.Instant decidedAt) { this.decidedAt = decidedAt; }
    public String getHeldReason() { return heldReason; }
    public void setHeldReason(String heldReason) { this.heldReason = heldReason; }
    public void setPersonReason(String personReason) { this.personReason = personReason; }
    public java.util.UUID getPlacedBy() { return placedBy; }
    public void setPlacedBy(java.util.UUID placedBy) { this.placedBy = placedBy; }
    public java.time.Instant getPlacedAt() { return placedAt; }
    public void setPlacedAt(java.time.Instant placedAt) { this.placedAt = placedAt; }

    public String getAiModels() { return aiModels; }
    public void setAiModels(String aiModels) { this.aiModels = aiModels; }

    public Double getBboxLeft() { return bboxLeft; }
    public void setBboxLeft(Double bboxLeft) { this.bboxLeft = bboxLeft; }

    public Double getBboxTop() { return bboxTop; }
    public void setBboxTop(Double bboxTop) { this.bboxTop = bboxTop; }

    public Double getBboxWidth() { return bboxWidth; }
    public void setBboxWidth(Double bboxWidth) { this.bboxWidth = bboxWidth; }

    public Double getBboxHeight() { return bboxHeight; }
    public void setBboxHeight(Double bboxHeight) { this.bboxHeight = bboxHeight; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRedactionStyle() { return redactionStyle; }
    public void setRedactionStyle(String redactionStyle) { this.redactionStyle = redactionStyle; }

    public Instant getDetectedAt() { return detectedAt; }
    public void setDetectedAt(Instant detectedAt) { this.detectedAt = detectedAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
}
