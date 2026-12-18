package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.domain.integration.IntegrationPurpose;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** R27-C2 tests: the connections of every entity, in memory. */
public final class MainDestinationTestRepository implements IntegrationConnectionRepository {
    final List<IntegrationConnection> all = new ArrayList<>();

    public IntegrationConnection mainFolder(TenantId entity, String root, boolean enabled) {
        return add(IntegrationConnection.create(entity, "Own folder", null, IntegrationPurpose.DOCUMENT_STORE_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.FILE_SHARE, IntegrationAuthenticationType.NONE, null, null,
                root, null, 60, 2, 24, 50, 262144000L, 500, IntegrationAcknowledgementMode.DURABLE_FILE_WRITE, enabled, Instant.now()));
    }

    public IntegrationConnection store(TenantId entity, boolean enabled) {
        return add(IntegrationConnection.create(entity, "Store", null, IntegrationPurpose.DOCUMENT_STORE_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                "https://store.example.test", null, null, 60, 2, 24, 50, 262144000L, 500,
                IntegrationAcknowledgementMode.SUBMISSION_ACK, enabled, Instant.now()));
    }

    public IntegrationConnection splitShare(TenantId entity, String root) {
        return add(IntegrationConnection.create(entity, "Split share", null, IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.FILE_SHARE, IntegrationAuthenticationType.NONE, null, null,
                root, null, 60, 2, 24, 50, 262144000L, 500, IntegrationAcknowledgementMode.DURABLE_FILE_WRITE, true, Instant.now()));
    }

    private IntegrationConnection add(IntegrationConnection c) {
        all.add(c);
        return c;
    }

    @Override public List<IntegrationConnection> findByTenantId(TenantId tenantId) {
        return all.stream().filter(c -> c.tenantId().equals(tenantId)).toList();
    }
    @Override public Optional<IntegrationConnection> findByTenantIdAndId(TenantId tenantId, IntegrationConnectionId id) {
        return all.stream().filter(c -> c.tenantId().equals(tenantId) && c.id().equals(id)).findFirst();
    }
    @Override public List<IntegrationConnection> findFolderConnections() {
        return all.stream().filter(c -> c.fileShareRoot() != null && !c.fileShareRoot().isBlank()).toList();
    }
    @Override public Optional<IntegrationConnection> findEnabledPushSourceByTenantIdAndClientPrincipal(TenantId t, String c) { return Optional.empty(); }
    @Override public Optional<IntegrationConnection> findEnabledScannerSourceByTenantIdAndClientPrincipal(TenantId t, String c) { return Optional.empty(); }
    @Override public boolean existsByTenantIdAndNameIgnoreCase(TenantId t, String n, IntegrationConnectionId e) { return false; }
    @Override public boolean existsByTenantIdAndClientPrincipal(TenantId t, String c, IntegrationConnectionId e) { return false; }
    @Override public void save(IntegrationConnection connection) {
        all.removeIf(c -> c.id().equals(connection.id()));
        all.add(connection);
    }
}
