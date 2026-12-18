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

/**
 * A document's files in memory, for tests: the artifact records and the stored bytes, as stored. Also Find and Redact
 * on such files, for pipeline tests whose own storage is a stand-in.
 */
public final class MemoryFiles {

    /** CheckOne and the Redactor around the given search and redaction, their files in memory, the default kinds. */
    public static com.securedoc.platform.application.processing.service.StagedProcessingService.FindAndRedact findAndRedact(
            com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase detect,
            com.securedoc.platform.application.port.in.RedactDocumentUseCase redact,
            com.securedoc.platform.application.port.out.FindingRepository findings) {
        FindResultFiles files = new MemoryFiles().findResultFiles();
        com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository defaults =
                new com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository() {
                    @Override
                    public Optional<com.securedoc.platform.domain.business.TenantRedactionPolicy> findByTenantId(
                            TenantId tenant) {
                        return Optional.empty();
                    }

                    @Override
                    public void save(com.securedoc.platform.domain.business.TenantRedactionPolicy policy) {
                    }
                };
        return new com.securedoc.platform.application.processing.service.StagedProcessingService.FindAndRedact(
                new CheckOne(detect, findings, defaults, files), files,
                new com.securedoc.platform.application.redact.Redactor(redact, findings));
    }

    /** A made-up search record: what the stand-in search says searched each document. */
    public static final com.securedoc.platform.application.find.SearchRecord SEARCH_RECORD =
            com.securedoc.platform.application.find.SearchRecord.of(Map.of("kindsList", "test"),
                    Map.of("policy.kindsOn", "SSN"));

    /** The search records in memory, insert only like the table. */
    public static com.securedoc.platform.application.port.out.CaseSearchRecords searchRecords() {
        Map<DocumentId, java.util.UUID> latest = new java.util.concurrent.ConcurrentHashMap<>();
        return new com.securedoc.platform.application.port.out.CaseSearchRecords() {
            @Override
            public java.util.UUID record(TenantId tenant, com.securedoc.platform.domain.identity.PackageId caseId,
                                         DocumentId document, com.securedoc.platform.application.find.SearchRecord r) {
                java.util.UUID id = java.util.UUID.randomUUID();
                latest.put(document, id);
                return id;
            }

            @Override
            public Optional<java.util.UUID> latest(TenantId tenant, DocumentId document) {
                return Optional.ofNullable(latest.get(document));
            }
        };
    }

    // The pipeline's stage workers share these files: both maps are safe to use from several threads at once.
    private final Map<ArtifactId, Artifact> artifacts = java.util.Collections.synchronizedMap(new LinkedHashMap<>());
    final Map<String, byte[]> stored = new java.util.concurrent.ConcurrentHashMap<>();

    private final ArtifactRepository artifactRepository = new ArtifactRepository() {
        @Override public void save(Artifact artifact) { artifacts.put(artifact.id(), artifact); }
        @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId tenant) {
            return Optional.ofNullable(artifacts.get(id));
        }
        @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId document, TenantId tenant) {
            synchronized (artifacts) {
                return artifacts.values().stream().filter(a -> a.documentId().equals(document)).toList();
            }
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

    public FindResultFiles findResultFiles() {
        return new FindResultFiles(new PageBatchFiles(artifactRepository, storage, checksums));
    }
}
