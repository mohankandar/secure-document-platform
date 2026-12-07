package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;

/**
 * Task 0263 part 2 (owner 6 Dec 18:43): which reading read a document's pages, and how many page readings fell back to
 * the standard way because the reading service did not read them, per entity and day. Internal only: for our logs,
 * scorecards and support investigations; no customer report, summary line or screen shows it.
 */
public interface DocumentReadingStore {

    /** Adds one step's tally to the document ({@code documents.reading}) and its fallbacks to the day's count. */
    void record(TenantId tenant, DocumentId document, ReadingScope.Tally tally, Instant at);

    /** Records nothing (tests, and an app without a database). */
    DocumentReadingStore NONE = (tenant, document, tally, at) -> { };
}
