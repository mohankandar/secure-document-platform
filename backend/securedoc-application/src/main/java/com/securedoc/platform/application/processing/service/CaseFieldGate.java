package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.identity.CorrelationId;

/**
 * Task 0107: the last gate before export. A case whose entered field values disagree with its documents (a look-alike,
 * or found in none) waits in Review for a person; it is never exported meanwhile.
 */
public interface CaseFieldGate {

    /** Nothing to check (tests and installations without case fields). */
    CaseFieldGate NONE = (pkg, correlationId) -> true;

    /** True when the case may go on to approval or export; false when it waits for a person. */
    boolean mayGoOn(DocumentPackage pkg, CorrelationId correlationId);

    /**
     * Task 0156: why the case's newest check holds it, as outcome codes (DIFFERENT, CLOSE_UNCONFIRMED ...); empty when it
     * does not hold it, or for a check that gives no codes.
     */
    default java.util.List<String> heldReasons(com.securedoc.platform.domain.identity.TenantId tenantId,
                                               com.securedoc.platform.domain.identity.PackageId packageId) {
        return java.util.List.of();
    }
}
