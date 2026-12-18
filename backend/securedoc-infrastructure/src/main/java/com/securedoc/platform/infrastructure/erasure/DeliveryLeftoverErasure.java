package com.securedoc.platform.infrastructure.erasure;

import com.documentplatform.eraselog.EraseEntry;
import com.documentplatform.eraselog.EraseHandler;
import com.documentplatform.eraselog.EraseHandlerException;
import com.documentplatform.eraselog.EraseRequest;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.infrastructure.delivery.LocalDeliveryProperties;
import com.securedoc.platform.infrastructure.delivery.MainDestinationFolders;
import com.securedoc.platform.infrastructure.delivery.StagingFolder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Task 0097: erases what a killed server left of a delivery to a folder. The handler is there also when deliveries no
 * longer go to a folder, so a replay can always run: the configured location is then looked at if it is there. While they
 * do go to a folder, a location that is not there says nothing about its files and is a failure, never "gone".
 */
@Component
public class DeliveryLeftoverErasure {
    private final StoredFileErasure files;
    private final Path root;
    private final boolean deliversToFolder;
    private final IntegrationConnectionRepository connections;

    public DeliveryLeftoverErasure(StoredFileErasure files, LocalDeliveryProperties properties,
                                   @Value("${securedoc.delivery.type:}") String deliveryType,
                                   IntegrationConnectionRepository connections) {
        this.files = Objects.requireNonNull(files);
        this.root = Path.of(properties.getOutputPath()).toAbsolutePath().normalize();
        this.deliversToFolder = "local".equalsIgnoreCase(deliveryType);
        this.connections = Objects.requireNonNull(connections);
    }

    /** Before anything is logged: an id of LexaVault's form, and a location that can be looked at. */
    void check(EraseRequest request) {
        folder(request);
        StoredFileErasure.guarded(() -> staging(request));
    }

    /** The staging folder a record names: in the install's folder, or (R27-C2) in an entity's own folder. */
    private static StagingFolder folder(EraseRequest request) {
        return EraseRecord.ENTITY_FOLDER_DELIVERY.equals(request.recordType())
                ? EraseRecord.EntityFolderDelivery.of(request).folder() : EraseRecord.folderDelivery(request);
    }

    EraseHandler.Applied erase(EraseEntry entry, EraseHandler.Context context) {
        EraseRequest request = entry.request();
        StagingFolder folder = folder(request);
        return files.inTransaction(context, c -> {
            Optional<Path> staging = staging(request);
            boolean erased = staging.isPresent() && folder.erase(staging.get());
            StoredFileErasure.audit(c, entry, "FolderDelivery", folder.deliveryId().toString(), folder.packageId());
            return erased ? EraseHandler.Applied.ERASED : EraseHandler.Applied.ALREADY_GONE;
        });
    }

    /** One that is there came back with a backup of the location only; its erasure is finished here (as for stored files). */
    EraseHandler.Verified verify(EraseEntry entry) {
        StagingFolder folder = folder(entry.request());
        return StoredFileErasure.guarded(() -> {
            Optional<Path> staging = staging(entry.request());
            if (staging.isEmpty()) return EraseHandler.Verified.GONE;
            folder.erase(staging.get());
            return folder.isIn(staging.get()) ? EraseHandler.Verified.READABLE : EraseHandler.Verified.GONE;
        });
    }

    private Optional<Path> staging(EraseRequest request) throws IOException {
        if (EraseRecord.ENTITY_FOLDER_DELIVERY.equals(request.recordType())) return entityStaging(request);
        if (!Files.isDirectory(root)) {
            if (!deliversToFolder) return Optional.empty();
            throw new EraseHandlerException(StoredFileErasure.STORAGE_UNAVAILABLE, "the export location is not available");
        }
        try {
            return StagingFolder.staging(root, request.entity());
        } catch (StagingFolder.NotAFolderException refused) {
            throw new EraseHandlerException("LV_ERASE_PATH_REFUSED", "a link is in the place of a folder");
        }
    }

    /**
     * R27-C2: the staging place in the entity's own folder its record names. A main destination no longer in the
     * database has nothing to look at; its folder not being there is a failure (as for the install's folder while it is
     * used), never "gone".
     */
    private Optional<Path> entityStaging(EraseRequest request) throws IOException {
        EraseRecord.EntityFolderDelivery record = EraseRecord.EntityFolderDelivery.of(request);
        Optional<IntegrationConnection> connection = connections.findByTenantIdAndId(TenantId.of(request.entity()),
                IntegrationConnectionId.of(record.connectionId()));
        if (connection.isEmpty() || !connection.get().isMainDestinationFolder()) return Optional.empty();
        Optional<Path> folder = MainDestinationFolders.parse(connection.get().fileShareRoot());
        if (folder.isEmpty() || !Files.isDirectory(folder.get())) {
            throw new EraseHandlerException(StoredFileErasure.STORAGE_UNAVAILABLE, "the entity's folder is not available");
        }
        try {
            return StagingFolder.stagingIn(folder.get());
        } catch (StagingFolder.NotAFolderException refused) {
            throw new EraseHandlerException("LV_ERASE_PATH_REFUSED", "a link is in the place of a folder");
        }
    }
}
