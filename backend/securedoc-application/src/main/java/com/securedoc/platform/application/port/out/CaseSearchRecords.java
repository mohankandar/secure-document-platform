package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.find.SearchRecord;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.Optional;
import java.util.UUID;

/**
 * The record of what searched each document ({@code case_search_records}): insert only, one row each time a document's
 * search ends (written with its result), so a search done again adds a row and never changes one. Kept as long as the
 * audit rows.
 */
public interface CaseSearchRecords {

    /** Adds the row for a search that has just run; returns its id. */
    UUID record(TenantId tenant, PackageId caseId, DocumentId document, SearchRecord record);

    /** The id of the document's latest search record; empty when it was searched before records were kept. */
    Optional<UUID> latest(TenantId tenant, DocumentId document);
}
