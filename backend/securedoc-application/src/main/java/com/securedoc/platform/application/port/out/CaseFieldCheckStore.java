package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Task 0107: table case_field_checks (migration 095). One check per case and batch: the outcome per field key and who
 * decided. Field keys and outcomes only, never a value or a text found.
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

    /** The entity's cases whose newest check waits for a person. */
    Set<PackageId> held(TenantId tenantId);
}
