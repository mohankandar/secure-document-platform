package com.securedoc.platform.infrastructure.persistence.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="intake_observations")
public class IntakeObservationEntity {
    @Id private UUID id;
    @Column(name="tenant_id", nullable=false) private UUID tenantId;
    @Column(name="source_reference", nullable=false) private String sourceReference;
    @Column(nullable=false) private String status;
    @Column(name="reason_code") private String reasonCode;
    private String fingerprint;
    @Column(name="package_id") private UUID packageId;
    @Column(name="first_seen_at", nullable=false) private Instant firstSeenAt;
    @Column(name="visible_after", nullable=false) private Instant visibleAfter;
    @Column(name="updated_at", nullable=false) private Instant updatedAt;
    /** Migration 106 (task 0227): where the drop's folder went after this record (null: not known). */
    @Column(name="folder_disposition") private String folderDisposition;
    /** Migration 108 (task 0293): the trigger mapping version the drop was read with (null: the installed default). */
    @Column(name="trigger_mapping_version") private Integer triggerMappingVersion;
    public Integer getTriggerMappingVersion(){return triggerMappingVersion;} public void setTriggerMappingVersion(Integer v){triggerMappingVersion=v;}
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public UUID getTenantId(){return tenantId;} public void setTenantId(UUID v){tenantId=v;}
    public String getSourceReference(){return sourceReference;} public void setSourceReference(String v){sourceReference=v;}
    public String getStatus(){return status;} public void setStatus(String v){status=v;}
    public String getReasonCode(){return reasonCode;} public void setReasonCode(String v){reasonCode=v;}
    public String getFingerprint(){return fingerprint;} public void setFingerprint(String v){fingerprint=v;}
    public UUID getPackageId(){return packageId;} public void setPackageId(UUID v){packageId=v;}
    public Instant getFirstSeenAt(){return firstSeenAt;} public void setFirstSeenAt(Instant v){firstSeenAt=v;}
    public Instant getVisibleAfter(){return visibleAfter;} public void setVisibleAfter(Instant v){visibleAfter=v;}
    public Instant getUpdatedAt(){return updatedAt;} public void setUpdatedAt(Instant v){updatedAt=v;}
    public String getFolderDisposition(){return folderDisposition;} public void setFolderDisposition(String v){folderDisposition=v;}
}
