package com.securedoc.platform.infrastructure.storage;

import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.storage.ProcessingStorageAssignment;
import com.securedoc.platform.domain.storage.ProcessingStorageNodeValidation;
import com.securedoc.platform.domain.storage.ProcessingStorageProvider;
import com.securedoc.platform.domain.storage.ProcessingStorageProviderType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A stored file that is gone while its storage folder is there is lost, not out of reach: reading it is refused at
 * once (not retried), so its case fails clearly instead of waiting for a storage outage that never ends. A storage
 * folder that is gone, or has no room to write, is an outage: the work waits for it.
 */
class StoredFileGoneOrStorageFullTest {

    @TempDir
    Path tempDir;

    private final TenantId tenantId = TenantId.generate();

    @Test
    void aStoredFileThatIsGoneIsRefusedNotWaitedFor() throws Exception {
        LocalFileStorageAdapter adapter = adapter(Long.MAX_VALUE);
        ArtifactStorageReference reference = adapter.store(tenantId, "tenant/package/document/ORIGINAL/artifact",
                new ByteArrayInputStream("pdf".getBytes()), 3, "application/pdf");
        Files.delete(tempDir.resolve("tenant/package/document/ORIGINAL/artifact"));

        TechnicalDependencyException error = assertThrows(TechnicalDependencyException.class,
                () -> adapter.retrieve(reference));

        assertFalse(error.retryable(), "nothing brings a lost file back");
        assertEquals(TechnicalFailureCode.STORED_FILE_REFUSED, error.failureCode());
        assertTrue(adapter.ready(tenantId), "the storage itself is usable");
    }

    @Test
    void aStorageFolderThatIsGoneIsAnOutageTheWorkWaitsFor() throws Exception {
        LocalFileStorageAdapter adapter = adapter(Long.MAX_VALUE);
        ArtifactStorageReference reference = adapter.store(tenantId, "tenant/package/document/ORIGINAL/artifact",
                new ByteArrayInputStream("pdf".getBytes()), 3, "application/pdf");
        Path moved = Files.move(tempDir.resolve("tenant"), tempDir.resolveSibling(tempDir.getFileName() + "-moved"));
        try {
            Files.delete(tempDir);

            TechnicalDependencyException error = assertThrows(TechnicalDependencyException.class,
                    () -> adapter.retrieve(reference));

            assertTrue(error.retryable(), "a storage folder that is back brings its files back");
            assertFalse(adapter.ready(tenantId));
        } finally {
            Files.createDirectories(tempDir);
            Files.move(moved, tempDir.resolve("tenant"));
        }
    }

    @Test
    void aShareThatDroppedLeavesAnEmptyMountPointAndTheWorkWaits() throws Exception {
        LocalFileStorageAdapter adapter = adapter(Long.MAX_VALUE);
        ArtifactStorageReference reference = adapter.store(tenantId, "tenant/package/document/ORIGINAL/artifact",
                new ByteArrayInputStream("pdf".getBytes()), 3, "application/pdf");
        Path moved = Files.move(tempDir.resolve("tenant"), tempDir.resolveSibling(tempDir.getFileName() + "-share"));
        try {
            TechnicalDependencyException error = assertThrows(TechnicalDependencyException.class,
                    () -> adapter.retrieve(reference));

            assertTrue(error.retryable(), "the share's files come back with the share");
        } finally {
            Files.move(moved, tempDir.resolve("tenant"));
        }
    }

    @Test
    void aFileWhoseFoldersAreGoneWhileItsEntityFolderIsThereIsLost() throws Exception {
        LocalFileStorageAdapter adapter = adapter(Long.MAX_VALUE);
        ArtifactStorageReference reference = adapter.store(tenantId, "tenant/package/document/ORIGINAL/artifact",
                new ByteArrayInputStream("pdf".getBytes()), 3, "application/pdf");
        try (var tree = Files.walk(tempDir.resolve("tenant/package"))) {
            for (Path path : tree.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
        }

        TechnicalDependencyException error = assertThrows(TechnicalDependencyException.class,
                () -> adapter.retrieve(reference));

        assertFalse(error.retryable());
        assertEquals(TechnicalFailureCode.STORED_FILE_REFUSED, error.failureCode());
    }

    @Test
    void storageWithNoRoomToWriteIsNotReadyUntilThereIsRoom() {
        assertFalse(adapter(LocalFileStorageAdapter.MINIMUM_FREE_BYTES - 1).ready(tenantId));
        assertTrue(adapter(LocalFileStorageAdapter.MINIMUM_FREE_BYTES).ready(tenantId));
    }

    private LocalFileStorageAdapter adapter(long freeBytes) {
        LocalStorageProperties legacy = new LocalStorageProperties();
        legacy.setRootPath(tempDir.toString());
        StoredFileRecords records = mock(StoredFileRecords.class);
        when(records.find(anyString(), anyString()))
                .thenReturn(Optional.of(new StoredFileRecords.StoredFile(tenantId, null)));
        Instant now = Instant.now();
        ProcessingStorageProvider provider = ProcessingStorageProvider.create("Test",
                ProcessingStorageProviderType.LOCAL_FILESYSTEM, tempDir.toString(), 1, UUID.randomUUID(), now)
                .markAvailable(now);
        return new LocalFileStorageAdapter(legacy, new StubRepository(provider, 1), FileEncryption.developmentPlain(),
                records, folder -> freeBytes);
    }

    private static final class StubRepository implements ProcessingStorageConfigurationRepository {
        private final ProcessingStorageProvider provider;
        private final ProcessingStorageAssignment assignment;
        private final long activeNodes;
        private final long liveNodes;

        private StubRepository(ProcessingStorageProvider provider, long activeNodes) {
            this(provider, activeNodes, activeNodes);
        }

        /** {@code activeNodes} report within the 30 s window, {@code liveNodes} of them within the last 10 s. */
        private StubRepository(ProcessingStorageProvider provider, long activeNodes, long liveNodes) {
            this.provider = provider;
            this.assignment = new ProcessingStorageAssignment(UUID.randomUUID(), null, provider.id(), UUID.randomUUID(), Instant.now());
            this.activeNodes = activeNodes;
            this.liveNodes = liveNodes;
        }

        @Override public List<ProcessingStorageProvider> findAllProviders() { return List.of(provider); }
        @Override public Optional<ProcessingStorageProvider> findProvider(UUID providerId) { return provider.id().equals(providerId) ? Optional.of(provider) : Optional.empty(); }
        @Override public void saveProvider(ProcessingStorageProvider provider) { throw new UnsupportedOperationException(); }
        @Override public int nextProviderConfigurationVersion() { return 1; }
        @Override public Optional<ProcessingStorageAssignment> findDeploymentDefault() { return Optional.of(assignment); }
        @Override public Optional<ProcessingStorageAssignment> findTenantOverride(TenantId tenantId) { return Optional.empty(); }
        @Override public List<ProcessingStorageAssignment> findTenantOverrides() { return List.of(); }
        @Override public void activateDeploymentDefault(UUID providerId, UUID actorId, Instant now) { throw new UnsupportedOperationException(); }
        @Override public void activateTenantOverride(TenantId tenantId, UUID providerId, UUID actorId, Instant now) { throw new UnsupportedOperationException(); }
        @Override public void clearTenantOverride(TenantId tenantId) { throw new UnsupportedOperationException(); }
        @Override public int nextProcessingCycle(TenantId tenantId, PackageId packageId) { return 1; }
        @Override public Optional<UUID> inferCycleOneProviderFromExistingArtifacts(TenantId tenantId, PackageId packageId) { return Optional.empty(); }
        @Override public Optional<UUID> findPinnedProvider(TenantId tenantId, PackageId packageId, int processingCycle) { return Optional.empty(); }
        @Override public UUID pinProvider(TenantId tenantId, PackageId packageId, int processingCycle, UUID providerId, Instant now) { return providerId; }
        @Override public void heartbeatNode(String nodeId, UUID processInstanceId, Instant now) { throw new UnsupportedOperationException(); }
        @Override public void saveNodeValidation(ProcessingStorageNodeValidation validation) { throw new UnsupportedOperationException(); }
        @Override public List<ProcessingStorageNodeValidation> findActiveNodeValidations(UUID providerId, Instant heartbeatCutoff) { return List.of(); }
        @Override public long countActiveNodes(Instant heartbeatCutoff) {
            return heartbeatCutoff.isBefore(Instant.now().minusSeconds(20)) ? activeNodes : liveNodes;
        }
        @Override public void removeNode(String nodeId, UUID processInstanceId) { throw new UnsupportedOperationException(); }
        @Override public boolean providerHasArtifactReferences(UUID providerId) { return false; }
        @Override public int claimLegacyLocalArtifacts(UUID providerId, String absoluteRootPath) { return 0; }
    }
}
