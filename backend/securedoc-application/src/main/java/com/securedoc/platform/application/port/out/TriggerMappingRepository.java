package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.intake.watched.trigger.StoredTriggerMapping;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Task 0293: each watched folder's trigger file mapping versions (table {@code watched_folder_trigger_mappings}, insert
 * only) and the one in use ({@code watched_folder_settings.trigger_mapping_version}).
 */
public interface TriggerMappingRepository {

    /** The version the folder uses, or empty (the installed default). */
    Optional<StoredTriggerMapping> active(TenantId tenantId, String folderKey);

    /** Every version, newest first. */
    List<StoredTriggerMapping> versions(TenantId tenantId, String folderKey);

    Optional<StoredTriggerMapping> version(TenantId tenantId, String folderKey, int version);

    /** Adds the next version and makes it the one in use; in one transaction. */
    StoredTriggerMapping add(TenantId tenantId, String folderKey, TriggerFileRule rule, Integer restoredFrom,
                             ActorId createdBy, Instant createdAt);
}
