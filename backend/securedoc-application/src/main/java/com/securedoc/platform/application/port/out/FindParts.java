package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.List;

/**
 * The values a staged search left visible, kept per part (one page batch) until the document's search completes and
 * its FindResult is made. Kinds, pages, boxes and codes only, never a value. Saving a part again replaces it, so a
 * batch run twice is counted once.
 */
public interface FindParts {

    void save(PageBatchCommand batch, List<FindResult.Seen> visible);

    /** Every part's entries, in part order. */
    List<FindResult.Seen> all(TenantId tenant, DocumentId document);

    void clear(TenantId tenant, DocumentId document);
}
