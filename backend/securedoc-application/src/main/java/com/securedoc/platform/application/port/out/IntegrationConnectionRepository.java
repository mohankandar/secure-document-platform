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
    boolean existsByTenantIdAndNameIgnoreCase(TenantId tenantId, String name, IntegrationConnectionId excludeId);
    boolean existsByTenantIdAndClientPrincipal(TenantId tenantId, String clientPrincipal, IntegrationConnectionId excludeId);
    void save(IntegrationConnection connection);

    /**
     * Records how a send, a polling run or a connection test went: the health, last success, last failure and its
     * category, nothing else, and only while the stored connection is still at {@code connection.configurationVersion()}.
     * IT may disable or change a connection while a send runs; this never writes back the settings the send read.
     *
     * @return false when the connection changed meanwhile (or is not found): the outcome was about a configuration
     *         that is gone, so it is dropped
     */
    default boolean saveHealth(IntegrationConnection connection) {
        // Test fakes only: they keep whole objects and have no concurrent IT change. The JPA adapter overrides this.
        save(connection);
        return true;
    }
}
