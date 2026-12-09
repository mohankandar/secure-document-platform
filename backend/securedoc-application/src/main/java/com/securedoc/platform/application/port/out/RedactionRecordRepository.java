package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.record.RedactionRecord;

import java.util.List;
import java.util.UUID;

/** Task 0294 (R7): the redaction records, insert only. Every read is scoped to the entity (tenant). */
public interface RedactionRecordRepository {

    /** Adds the record; a second record for the same document and delivery cycle is refused by the database. */
    void add(RedactionRecord record);

    boolean exists(UUID tenantId, UUID documentId, int exportCycle);

    /** The document's records, newest delivery first. */
    List<RedactionRecord> ofDocument(UUID tenantId, UUID documentId);

    /** The case's records, newest delivery first. */
    List<RedactionRecord> ofCase(UUID tenantId, UUID packageId);
}
