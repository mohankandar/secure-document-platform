package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;

/**
 * Task 0168 part 3a (owner 2 Dec 08:10): how often a label spelling the rules do not know recurs in an entity. One count
 * per different document in which a reviewer chose Redact on such an item; spellings only, never values. It has no
 * effect on detection: round 8 offers "add this label" once a spelling has been counted in 3 documents.
 */
public interface LabelSpellingStore {

    /** Round 8 offers the link from this many different documents. */
    int OFFER_FROM_DOCUMENTS = 3;

    /**
     * Counts {@code document} for this spelling once: a second Redact in the same document changes nothing.
     *
     * @param spelling the normalised spelling (lower case; dots, colons and extra spaces removed)
     * @return true when the document was counted now
     */
    boolean countRedact(TenantId tenant, EntityType kind, String spelling, DocumentId document, Instant at);

    /** One spelling's count. */
    record Count(EntityType kind, String spelling, int documents, Instant lastSeen) { }

    /** The entity's counts, most documents first. */
    List<Count> counts(TenantId tenant);
}
