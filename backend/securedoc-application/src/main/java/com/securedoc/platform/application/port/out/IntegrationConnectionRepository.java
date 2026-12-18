package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.util.List;
import java.util.Optional;

public interface IntegrationConnectionRepository {
    List<IntegrationConnection> findByTenantId(TenantId tenantId);
    Optional<IntegrationConnection> findByTenantIdAndId(TenantId tenantId, IntegrationConnectionId id);
    Optional<IntegrationConnection> findEnabledPushSourceByTenantIdAndClientPrincipal(TenantId tenantId, String clientPrincipal);
    Optional<IntegrationConnection> findEnabledScannerSourceByTenantIdAndClientPrincipal(TenantId tenantId, String clientPrincipal);
    default Optional<IntegrationConnection> findEnabledDocumentStoreByTenantId(TenantId tenantId) { return Optional.empty(); }
    default List<IntegrationConnection> findEnabledPollingSources() { return List.of(); }
    /** Task 0274: every entity's enabled WATCHED_FOLDER source (with or without a folder set). */
    default List<IntegrationConnection> findEnabledWatchedFolders() { return List.of(); }
    /** R27-C2: every connection with a folder (file shares and watched folders), enabled or not, of every entity. */
    default List<IntegrationConnection> findFolderConnections() { return List.of(); }
    boolean existsByTenantIdAndNameIgnoreCase(TenantId tenantId, String name, IntegrationConnectionId excludeId);
    boolean existsByTenantIdAndClientPrincipal(TenantId tenantId, String clientPrincipal, IntegrationConnectionId excludeId);
    void save(IntegrationConnection connection);
}
