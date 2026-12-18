package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.export.MainDestination;
import com.securedoc.platform.application.port.out.DeliveryPort;
import com.securedoc.platform.application.port.out.DocumentStoreConnectionTestPort;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.MainDestinationFolderRule;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.nio.file.Path;
import java.util.Objects;

/**
 * R27-C2 (owner 17 Dec 21:47, design chat 18 Dec 08:29): the one main-destination delivery. For each entity, at each
 * call, it picks ({@link MainDestination#choose}) the entity's own folder, the entity's own document store, or the
 * install's export folder, and fails closed otherwise (LV-DLV-006: switched off, or nothing set up). It is also the
 * main-destination connection test: a folder writes and deletes a test file, a document store is asked as before.
 */
public final class MainDestinationDeliveryAdapter implements DeliveryPort, DocumentStoreConnectionTestPort {

    private final IntegrationConnectionRepository connections;
    private final LocalFolderDeliveryAdapter folders;
    private final ProfileDestinationDeliveryAdapter stores;
    private final MainDestinationFolderRule folderRule;
    private final boolean installFolder;

    /**
     * @param stores        the document-store delivery, or null when this install can't reach one
     * @param installFolder whether the install has an export folder ({@code securedoc.delivery.type=local})
     */
    public MainDestinationDeliveryAdapter(IntegrationConnectionRepository connections, LocalFolderDeliveryAdapter folders,
                                          ProfileDestinationDeliveryAdapter stores, MainDestinationFolderRule folderRule,
                                          boolean installFolder) {
        this.connections = Objects.requireNonNull(connections);
        this.folders = Objects.requireNonNull(folders);
        this.stores = stores;
        this.folderRule = Objects.requireNonNull(folderRule);
        this.installFolder = installFolder;
    }

    /** Where this entity's cases go now. */
    public MainDestination choose(TenantId tenantId) {
        return MainDestination.choose(connections.findByTenantId(tenantId), installFolder);
    }

    @Override
    public DeliveryDescriptor describe(TenantId tenantId) {
        return switch (choose(tenantId)) {
            case MainDestination.EntityFolder f -> new DeliveryDescriptor(LocalFolderDeliveryAdapter.ENTITY_FOLDER,
                    f.connection().id(), f.connection().configurationVersion());
            case MainDestination.EntityStore s -> store().describe(tenantId);
            case MainDestination.InstallFolder i -> folders.describe(tenantId);
            case MainDestination.SwitchedOff off -> throw notSetUp("The entity's main destination is switched off");
            case MainDestination.NotSetUp none -> throw notSetUp("No main destination is set up for this entity");
        };
    }

    @Override
    public BatchDeliveryReference deliverBatch(DeliveryBatch batch) {
        return switch (choose(batch.tenantId())) {
            case MainDestination.EntityFolder f -> folders.deliverBatchInto(checkedRoot(f.connection()),
                    LocalFolderDeliveryAdapter.ENTITY_FOLDER, true, batch);
            case MainDestination.EntityStore s -> store().deliverBatch(batch);
            case MainDestination.InstallFolder i -> folders.deliverBatch(batch);
            case MainDestination.SwitchedOff off -> throw notSetUp("The entity's main destination is switched off");
            case MainDestination.NotSetUp none -> throw notSetUp("No main destination is set up for this entity");
        };
    }

    @Override
    public void checkDestination(TenantId tenantId) {
        switch (choose(tenantId)) {
            case MainDestination.EntityFolder f -> folders.checkFolder(checkedRoot(f.connection()), true);
            case MainDestination.EntityStore s -> store().checkDestination(tenantId);
            case MainDestination.InstallFolder i -> folders.checkDestination(tenantId);
            case MainDestination.SwitchedOff off -> throw notSetUp("The entity's main destination is switched off");
            case MainDestination.NotSetUp none -> throw notSetUp("No main destination is set up for this entity");
        }
    }

    /** The test of one main destination (saved or a draft): a folder writes and deletes a test file. */
    @Override
    public void testConnection(IntegrationConnection connection) {
        if (connection.isMainDestinationFolder()) {
            folders.checkFolder(checkedRoot(connection), true);
            return;
        }
        store().testConnection(connection);
    }

    /** The entity's folder, checked again before every use: another folder or a link may have come since it was saved. */
    private Path checkedRoot(IntegrationConnection connection) {
        folderRule.refusal(connection.tenantId(), connection.id(), connection.fileShareRoot()).ifPresent(reason -> {
            throw new TechnicalDependencyException(TechnicalDependency.DELIVERY,
                    TechnicalFailureCode.DELIVERY_DESTINATION_INVALID, false, "The entity's folder is refused: " + reason)
                    .withLvCode(LvErrorCode.DLV_006);
        });
        return MainDestinationFolders.parse(connection.fileShareRoot()).orElseThrow();
    }

    private ProfileDestinationDeliveryAdapter store() {
        if (stores == null) throw notSetUp("Document store delivery is not available on this install");
        return stores;
    }

    private static TechnicalDependencyException notSetUp(String message) {
        return new TechnicalDependencyException(TechnicalDependency.DELIVERY, TechnicalFailureCode.DELIVERY_DESTINATION_INVALID,
                false, message).withLvCode(LvErrorCode.DLV_006);
    }
}
