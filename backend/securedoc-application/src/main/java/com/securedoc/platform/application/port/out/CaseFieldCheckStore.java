package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Task 0107: table case_field_checks (migration 095). One check per case and batch: the outcome per field key and who
 * decided. Field keys and outcomes only, never a value or a text found.
 * <p>Task 0156: table case_field_check_documents (migration 102), each document's result of a check.
 */
public interface CaseFieldCheckStore {

    enum State { CLEAR, HELD, KEPT, CORRECTED }

    record Stored(int batchNumber, State state, Map<String, Outcome> outcomes, Instant checkedAt) {
        public Stored {
            outcomes = Map.copyOf(outcomes);
        }
    }

    Optional<Stored> find(TenantId tenantId, PackageId packageId, int batchNumber);

    /** The case's newest check (highest batch). */
    Optional<Stored> latest(TenantId tenantId, PackageId packageId);

    /** Records a check; a check already recorded for the batch stays (a second gate run adds nothing). */
    void record(TenantId tenantId, PackageId packageId, int batchNumber, State state, Map<String, Outcome> outcomes,
                Instant checkedAt);

    /** A held check decided by a person; false when it was not held (decided meanwhile). */
    boolean decide(TenantId tenantId, PackageId packageId, int batchNumber, State decided, ActorId actorId, Instant at);

    /**
     * Task 0268: a check that was clear or decided is held again (a field required at export has no value), with the new
     * outcomes. Who decided before stays in the row and the audit trail. False when it was already held.
     */
    boolean holdAgain(TenantId tenantId, PackageId packageId, int batchNumber, Map<String, Outcome> outcomes, Instant at);

    /** The entity's cases whose newest check waits for a person. */
    Set<PackageId> held(TenantId tenantId);

    /**
     * Task 0156: each document's result of the case's check for this batch (key, result, source, page; the found text is
     * never stored). Kept with the first record of the batch: a second gate run adds nothing.
     */
    void recordDocuments(TenantId tenantId, PackageId packageId, int batchNumber, List<DocumentResult> results);

    /** Task 0156: the documents' results of the check for this batch; empty for a check recorded before 0156. */
    List<DocumentResult> documents(TenantId tenantId, PackageId packageId, int batchNumber);
}
