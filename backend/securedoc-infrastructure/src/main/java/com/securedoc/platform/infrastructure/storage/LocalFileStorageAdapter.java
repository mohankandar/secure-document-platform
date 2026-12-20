package com.securedoc.platform.infrastructure.storage;

import com.documentplatform.crypto.envelope.EnvelopeInfo;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.storage.ProcessingStorageAssignment;
import com.securedoc.platform.domain.storage.ProcessingStorageProvider;
import com.securedoc.platform.domain.storage.ProcessingStorageProviderStatus;
import com.securedoc.platform.domain.storage.ProcessingStorageProviderType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ToLongFunction;

/**
 * Managed filesystem implementation of {@link StoragePort}.
 *
 * <p>The historical class name is retained to avoid a broad wiring change, but new writes are no
 * longer bound to {@code securedoc.storage.local.root-path}. They resolve a PostgreSQL-backed
 * deployment/tenant provider and pin it per package processing cycle. The old local setting remains
 * read/delete compatible for pre-028 artifact references.</p>
 */
@Component
public class LocalFileStorageAdapter implements StoragePort {

    private static final Duration ACTIVE_NODE_WINDOW = Duration.ofSeconds(30);
    /** Task 0125: a running server reports every 5 s; one silent for longer has most likely stopped. */
    static final Duration LIVE_NODE_WINDOW = Duration.ofSeconds(10);

    private final LocalStorageProperties legacyProperties;
    private final ProcessingStorageConfigurationRepository configuration;
    /** Task 0060: every file goes through it, both ways. */
    private final FileEncryption encryption;
    private final StoredFileRecords records;
    /** The free bytes of the folder a path is in. */
    private final ToLongFunction<Path> usableSpace;

    /**
     * Below this many free bytes the storage is not usable: a write would fail part way, so the outage that a failed
     * write starts lasts until IT makes room, instead of ending at once and starting again on the next write.
     */
    static final long MINIMUM_FREE_BYTES = 256L * 1024 * 1024;

    @Autowired
    public LocalFileStorageAdapter(LocalStorageProperties legacyProperties,
                                   ProcessingStorageConfigurationRepository configuration,
                                   FileEncryption encryption, StoredFileRecords records) {
        this(legacyProperties, configuration, encryption, records, LocalFileStorageAdapter::usableBytes);
    }

    LocalFileStorageAdapter(LocalStorageProperties legacyProperties,
                            ProcessingStorageConfigurationRepository configuration, FileEncryption encryption,
                            StoredFileRecords records, ToLongFunction<Path> usableSpace) {
        this.encryption = Objects.requireNonNull(encryption);
        this.records = Objects.requireNonNull(records);
        this.legacyProperties = Objects.requireNonNull(legacyProperties);
        this.configuration = Objects.requireNonNull(configuration);
        this.usableSpace = Objects.requireNonNull(usableSpace);
    }

    @Override
    public ArtifactStorageReference store(TenantId tenantId, String path,
                                          InputStream content, long sizeBytes, String mimeType) {
        ProcessingStorageProvider provider = effectiveProvider(tenantId);
        return recorded(storeOn(tenantId, provider, path, content));
    }

    @Override
    public ArtifactStorageReference storeForPackage(TenantId tenantId, PackageId packageId,
                                                      String path, InputStream content,
                                                      long sizeBytes, String mimeType) {
        int processingCycle = configuration.nextProcessingCycle(tenantId, packageId);
        return storeForProcessingCycle(tenantId, packageId, processingCycle, path, content, sizeBytes, mimeType);
    }

    @Override
    public ArtifactStorageReference storeForProcessingCycle(TenantId tenantId, PackageId packageId, int processingCycle,
                                                             String path, InputStream content,
                                                             long sizeBytes, String mimeType) {
        if (processingCycle < 1) throw new IllegalArgumentException("Processing cycle must be >= 1");
        UUID providerId = configuration.findPinnedProvider(tenantId, packageId, processingCycle)
                .orElseGet(() -> {
                    UUID selected = processingCycle == 1
                            ? configuration.inferCycleOneProviderFromExistingArtifacts(tenantId, packageId)
                                .orElseGet(() -> effectiveProvider(tenantId).id())
                            : effectiveProvider(tenantId).id();
                    return configuration.pinProvider(tenantId, packageId, processingCycle, selected, Instant.now());
                });
        ProcessingStorageProvider provider = configuration.findProvider(providerId)
                .orElseThrow(() -> storageFailure(false, "Pinned processing storage provider is unavailable", null));
        return recorded(storeOn(tenantId, provider, path, content));
    }

    @Override
    public InputStream retrieve(ArtifactStorageReference reference) {
        ResolvedReference resolved = resolve(reference);
        Path targetFile = resolved.root().resolve(sanitizePath(reference.key())).normalize();
        guardWithinRoot(resolved.root(), targetFile);
        StoredFileRecords.StoredFile record = records.find(reference.storageProvider(), reference.key())
                .orElseThrow(() -> FileEncryption.refused("Stored file has no record of its protection"));
        // A file gone while its storage is there is lost, not out of reach: waiting would never bring it back. A share
        // that dropped leaves its mount point empty: no entity folder, so that stays an outage the work waits for.
        if (Files.notExists(targetFile) && topFolderIsThere(resolved.root(), targetFile)) {
            throw FileEncryption.refused("Stored file is missing");
        }
        try {
            return record.encrypted() ? encryption.read(record.envelope(), targetFile) : Files.newInputStream(targetFile);
        } catch (IOException e) {
            throw storageFailure(true, "Failed to read artifact", e);
        }
    }

    @Override
    public void delete(ArtifactStorageReference reference) {
        ResolvedReference resolved = resolve(reference);
        Path targetFile = resolved.root().resolve(sanitizePath(reference.key())).normalize();
        guardWithinRoot(resolved.root(), targetFile);
        try {
            Files.deleteIfExists(targetFile);
            records.remove(reference.storageProvider(), reference.key());
        } catch (IOException e) {
            throw storageFailure(true, "Failed to delete artifact", e);
        }
    }

    /** Task 0048: a staged step deletes the files it stored when its result is not saved (see StagedStepScope). */
    private static ArtifactStorageReference recorded(ArtifactStorageReference reference) {
        com.securedoc.platform.application.pipeline.StagedStepScope.recordStored(reference);
        return reference;
    }

    private ArtifactStorageReference storeOn(TenantId tenantId, ProcessingStorageProvider provider, String path, InputStream content) {
        ensureProviderSafeForCurrentTopology(provider);
        Path root = root(provider);
        ensureConfiguredRootExists(provider, root);
        String safePath = sanitizePath(path);
        Path targetFile = root.resolve(safePath).normalize();
        guardWithinRoot(root, targetFile);
        try {
            Files.createDirectories(targetFile.getParent());
            EnvelopeInfo envelope = encryption.write(content, targetFile);
            try {
                records.save(provider.id().toString(), safePath, tenantId, envelope);
            } catch (RuntimeException notRecorded) {
                Files.deleteIfExists(targetFile);
                throw notRecorded;
            }
        } catch (IOException e) {
            throw storageFailure(true, "Failed to store artifact", e);
        }
        return ArtifactStorageReference.of(provider.id().toString(), provider.providerType().name(), safePath);
    }

    private ProcessingStorageProvider effectiveProvider(TenantId tenantId) {
        ProcessingStorageAssignment assignment = configuration.findTenantOverride(tenantId)
                .or(configuration::findDeploymentDefault)
                .orElseThrow(() -> storageFailure(false,
                        "Processing storage is not configured; Platform Operations setup is required", null));
        return configuration.findProvider(assignment.providerId())
                .filter(p -> p.status() != ProcessingStorageProviderStatus.RETIRED)
                .orElseThrow(() -> storageFailure(false, "Active processing storage provider is unavailable", null));
    }

    private ResolvedReference resolve(ArtifactStorageReference reference) {
        Objects.requireNonNull(reference, "Storage reference must not be null");
        if ("local".equalsIgnoreCase(reference.storageProvider())) {
            // Pre-028 compatibility. New writes never create this form.
            return new ResolvedReference(Path.of(legacyProperties.getRootPath()).toAbsolutePath().normalize());
        }
        UUID providerId;
        try {
            providerId = UUID.fromString(reference.storageProvider());
        } catch (IllegalArgumentException invalidProvider) {
            throw storageFailure(false, "Artifact references an unknown processing storage provider", invalidProvider);
        }
        ProcessingStorageProvider provider = configuration.findProvider(providerId)
                .orElseThrow(() -> storageFailure(false, "Artifact processing storage provider no longer exists", null));
        return new ResolvedReference(root(provider));
    }

    /**
     * The same checks a write makes before it writes (topology, folder there and writable), and room to write a file;
     * nothing is written.
     */
    @Override
    public boolean ready(TenantId tenantId) {
        try {
            ProcessingStorageProvider provider = effectiveProvider(tenantId);
            ensureProviderSafeForCurrentTopology(provider);
            Path root = root(provider);
            ensureConfiguredRootExists(provider, root);
            return usableSpace.applyAsLong(root) >= MINIMUM_FREE_BYTES;
        } catch (RuntimeException notUsable) {
            return false;
        }
    }

    private void ensureProviderSafeForCurrentTopology(ProcessingStorageProvider provider) {
        if (provider.providerType() != ProcessingStorageProviderType.LOCAL_FILESYSTEM) return;
        Instant now = Instant.now();
        long activeNodes = configuration.countActiveNodes(now.minus(ACTIVE_NODE_WINDOW));
        if (activeNodes > 1 && configuration.countActiveNodes(now.minus(LIVE_NODE_WINDOW)) <= 1) {
            // Task 0125: the other one stopped a moment ago without saying so (not cleanly): it no longer counts soon.
            throw new TechnicalDependencyException(TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_NODES_SETTLING, true,
                    "LexaVault is starting; try again in a few seconds", null);
        }
        if (activeNodes > 1) {
            throw storageFailure(false,
                    "LOCAL_FILESYSTEM processing storage is not permitted while multiple application nodes are active; configure SHARED_FILESYSTEM",
                    null);
        }
    }

    private static long usableBytes(Path folder) {
        try {
            return Files.getFileStore(folder).getUsableSpace();
        } catch (IOException notKnown) {
            return 0;
        }
    }

    private Path root(ProcessingStorageProvider provider) {
        return Path.of(provider.rootPath()).toAbsolutePath().normalize();
    }

    private void ensureConfiguredRootExists(ProcessingStorageProvider provider, Path root) {
        // Shared roots are infrastructure-owned and must never be recreated locally if a mount disappears.
        if (!Files.exists(root)) {
            throw storageFailure(true, provider.providerType() == ProcessingStorageProviderType.SHARED_FILESYSTEM
                    ? "Shared processing storage root is unavailable"
                    : "Local processing storage root is unavailable", null);
        }
        if (!Files.isDirectory(root) || !Files.isWritable(root)) {
            throw storageFailure(true, "Processing storage root is not writable", null);
        }
    }

    private void guardWithinRoot(Path root, Path targetFile) {
        if (!targetFile.startsWith(root)) throw new IllegalArgumentException("Path traversal detected");
    }

    private TechnicalDependencyException storageFailure(boolean retryable, String safeMessage, Throwable cause) {
        return new TechnicalDependencyException(
                TechnicalDependency.STORAGE, TechnicalFailureCode.STORAGE_IO, retryable, safeMessage, cause);
    }

    private String sanitizePath(String path) {
        String cleaned = path.replace('\\', '/');
        while (cleaned.startsWith("/")) cleaned = cleaned.substring(1);
        if (cleaned.isBlank() || cleaned.contains("..")) {
            throw new IllegalArgumentException("Unsafe storage path");
        }
        return cleaned;
    }

    private record ResolvedReference(Path root) {}

    /**
     * True when the file's first folder under the storage folder (its entity's, or the split copies') is there. Only
     * a storage that is there has it; a folder that can't be read counts as not there.
     */
    private static boolean topFolderIsThere(Path root, Path file) {
        Path relative = root.relativize(file);
        return relative.getNameCount() > 1 && Files.isDirectory(root.resolve(relative.getName(0)));
    }
}
