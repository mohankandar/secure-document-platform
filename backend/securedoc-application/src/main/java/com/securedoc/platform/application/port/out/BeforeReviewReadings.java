package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Map;

/**
 * Task 0316 (LV-077, owner 9 Dec 2026 15:47): the pages the final check read clean before a case's first Review stop,
 * each with a fingerprint of its page image on the trial file. After the review, a page with no burned box whose
 * finished image has the same fingerprint is not read again. Page numbers and fingerprints only; never page text or a
 * value. A missing or unreadable record means the page is read again (fail closed).
 */
public interface BeforeReviewReadings {

    /** Replaces the document's pages read clean with these (page number to image fingerprint). */
    void replace(TenantId tenant, DocumentId document, Map<Integer, String> cleanPages, Instant at);

    /** The document's pages read clean before review (page number to image fingerprint); empty when none. */
    Map<Integer, String> cleanPages(TenantId tenant, DocumentId document);
}
