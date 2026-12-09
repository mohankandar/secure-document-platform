package com.securedoc.platform.application.record;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0294 (R7): the redaction record of one delivered document version, as stored (insert only). {@code body} is the
 * record's JSON (layout {@code formatVersion}); {@code recordSha256} is the SHA-256 of that body. Never a value, a file
 * name or a name read from the document.
 */
public record RedactionRecord(UUID id, UUID tenantId, UUID packageId, UUID documentId, int exportCycle,
                              Integer pageCount, String fileChecksum, String fileChecksumAlgorithm, long fileSize,
                              String destination, Instant deliveredAt, int formatVersion, String body,
                              String recordSha256, Instant createdAt) {

    public static final int FORMAT_VERSION = 1;

    public RedactionRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(packageId, "packageId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(fileChecksum, "fileChecksum");
        Objects.requireNonNull(fileChecksumAlgorithm, "fileChecksumAlgorithm");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(deliveredAt, "deliveredAt");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(recordSha256, "recordSha256");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
