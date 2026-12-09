package com.securedoc.platform.application.intake.watched;

import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import java.time.Instant;
import java.util.UUID;

/**
 * One watched-folder drop's record. Task 0227: {@code folderDisposition} is where the drop's folder went after this
 * record; null when it is not known (a record from before 0227, or one written just before a crash).
 */
public record IntakeObservation(UUID id, TenantId tenantId, String sourceReference, IntakeObservationStatus status,
                                IntakeRejectionCode reasonCode, String fingerprint, PackageId packageId,
                                Instant firstSeenAt, Instant visibleAfter, Instant updatedAt,
                                FolderDisposition folderDisposition, Integer triggerMappingVersion) {

    /** Task 0293: as before, with no trigger mapping version (the installed default). */
    public IntakeObservation(UUID id, TenantId tenantId, String sourceReference, IntakeObservationStatus status,
                             IntakeRejectionCode reasonCode, String fingerprint, PackageId packageId,
                             Instant firstSeenAt, Instant visibleAfter, Instant updatedAt,
                             FolderDisposition folderDisposition) {
        this(id, tenantId, sourceReference, status, reasonCode, fingerprint, packageId, firstSeenAt, visibleAfter,
                updatedAt, folderDisposition, null);
    }

    /** A record without a known folder disposition (before task 0227). */
    public IntakeObservation(UUID id, TenantId tenantId, String sourceReference, IntakeObservationStatus status,
                             IntakeRejectionCode reasonCode, String fingerprint, PackageId packageId,
                             Instant firstSeenAt, Instant visibleAfter, Instant updatedAt) {
        this(id, tenantId, sourceReference, status, reasonCode, fingerprint, packageId, firstSeenAt, visibleAfter,
                updatedAt, null, null);
    }

    /** Task 0293: the trigger mapping version the drop was read with. */
    public IntakeObservation withTriggerMappingVersion(Integer version) {
        return new IntakeObservation(id, tenantId, sourceReference, status, reasonCode, fingerprint, packageId,
                firstSeenAt, visibleAfter, updatedAt, folderDisposition, version);
    }

    public IntakeObservation withFolderDisposition(FolderDisposition disposition) {
        return new IntakeObservation(id, tenantId, sourceReference, status, reasonCode, fingerprint, packageId,
                firstSeenAt, visibleAfter, updatedAt, disposition, triggerMappingVersion);
    }
}
