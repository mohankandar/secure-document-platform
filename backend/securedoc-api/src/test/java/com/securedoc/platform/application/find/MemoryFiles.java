package com.securedoc.platform.application.find;

import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.identity.ArtifactId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A document's files in memory, for tests: the artifact records and the stored bytes, as stored. */
final class MemoryFiles {

    private final Map<ArtifactId, Artifact> artifacts = new LinkedHashMap<>();
    final Map<String, byte[]> stored = new LinkedHashMap<>();

    private final ArtifactRepository artifactRepository = new ArtifactRepository() {
        @Override public void save(Artifact artifact) { artifacts.put(artifact.id(), artifact); }
        @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId tenant) {
            return Optional.ofNullable(artifacts.get(id));
        }
        @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId document, TenantId tenant) {
            return artifacts.values().stream().filter(a -> a.documentId().equals(document)).toList();
        }
    };

    private final StoragePort storage = new StoragePort() {
        @Override public ArtifactStorageReference store(TenantId tenant, String path, InputStream content, long size,
                                                        String mimeType) {
            try {
                stored.put(path, content.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return ArtifactStorageReference.local(path);
        }
        @Override public InputStream retrieve(ArtifactStorageReference reference) {
            return new ByteArrayInputStream(stored.get(reference.key()));
        }
        @Override public void delete(ArtifactStorageReference reference) { stored.remove(reference.key()); }
    };

    private final ChecksumPort checksums = content -> {
        try {
            return Checksum.sha256(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.readAllBytes())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    };

    FindResultFiles findResultFiles() {
        return new FindResultFiles(new PageBatchFiles(artifactRepository, storage, checksums));
    }
}
