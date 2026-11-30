package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.List;
import java.util.Locale;

/**
 * Task 0130 (owner decision 6): the values of a case's own fields that are not marked Sensitive (contract number,
 * member number, other case fields from the manifest or entered). A value equal to one of them is never a finding of an
 * ID-like kind: it is the business's own number, kept on the delivered document. A Sensitive field's value is never
 * given here (it is not opened), so such a value is still found. Values: never in a log, an audit record or a report.
 */
@FunctionalInterface
public interface CaseOwnValues {

    /** The case's non-sensitive field values as entered; empty when the case has no business record. */
    List<String> of(TenantId tenantId, PackageId packageId);

    /** Letters and digits only, upper case: "0042-6612" and "00426612" are the same value. */
    static String normalized(String value) {
        return value == null ? "" : value.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }
}
