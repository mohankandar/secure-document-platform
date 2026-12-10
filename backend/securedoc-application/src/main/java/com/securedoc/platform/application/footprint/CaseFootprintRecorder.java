package com.securedoc.platform.application.footprint;

import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.port.out.CaseFootprint;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0311 (design 3.1): turns a moment in a case's life into one footprint row. The case is named by the keyed
 * fingerprint of its primary field ({@link CaseFieldService#footprintIdentifier}), never by its values; the facts are
 * counts and codes only, checked by {@link FootprintEvent}. The caller writes the row in the same transaction as the
 * change it records, so neither stands without the other.
 */
public final class CaseFootprintRecorder {
    private static final Logger log = LoggerFactory.getLogger(CaseFootprintRecorder.class);

    /** Records nothing: for tests and for code built without a footprint. */
    public static final CaseFootprintRecorder NONE = new CaseFootprintRecorder(CaseFootprint.NONE, null, Clock.systemUTC());

    private final CaseFootprint footprint;
    private final CaseFieldService caseFields;
    private final Clock clock;

    public CaseFootprintRecorder(CaseFootprint footprint, CaseFieldService caseFields, Clock clock) {
        this.footprint = Objects.requireNonNull(footprint);
        this.caseFields = caseFields;
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * INTAKE, at submit: the documents of the batch are known then (a case at creation has none yet). Pages are counted
     * only when the documents are read, so they are PROCESSED's fact, not INTAKE's.
     */
    public void intake(DocumentPackage pkg, int documents) {
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("intakeType", pkg.intakeType().name());
        about.put("documents", documents);
        record(pkg, FootprintEvent.Kind.INTAKE, about);
    }

    /** One row of the given kind for the case; the facts must be allowed for the kind (else it is refused). */
    public void record(DocumentPackage pkg, FootprintEvent.Kind kind, Map<String, Object> about) {
        Optional<CaseFieldService.FootprintIdentifier> id = identifier(pkg.tenantId(), pkg.businessRecordId());
        footprint.record(new FootprintEvent(UUID.randomUUID(), pkg.tenantId().value(), clock.instant(), pkg.id().value(),
                kind, id.map(CaseFieldService.FootprintIdentifier::key).orElse(null),
                id.map(CaseFieldService.FootprintIdentifier::shown).orElse(null), about));
    }

    private Optional<CaseFieldService.FootprintIdentifier> identifier(TenantId tenantId, Optional<BusinessRecordId> record) {
        if (caseFields == null || record.isEmpty()) return Optional.empty();
        try {
            return caseFields.footprintIdentifier(tenantId, caseFields.supplied(record.get(), tenantId));
        } catch (RuntimeException unreadable) {
            // The row is still written, without its identifier: the case's history is never lost because the key
            // service is closed. The value is never logged.
            log.warn("CASE_FOOTPRINT_IDENTIFIER_UNREADABLE tenant={} cause={}", tenantId.value(),
                    unreadable.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
