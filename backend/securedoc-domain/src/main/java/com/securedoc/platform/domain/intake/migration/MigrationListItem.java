package com.securedoc.platform.domain.intake.migration;

import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0308: one row of a work list. The contract number is a business identifier: shown to the entity's IT only, never
 * logged (a log names the row by its id).
 */
public record MigrationListItem(UUID id, UUID listId, TenantId tenantId, int rowNumber, String contractNumber,
                                MigrationList.ItemState state, String lvCode, UUID packageId, int attempts,
                                Instant nextAttemptAt, Instant leaseUntil, Instant updatedAt) {

    public static final int MAX_CONTRACT_NUMBER = 200;

    public MigrationListItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(listId, "listId");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(state, "state");
        if (rowNumber < 1) throw new IllegalArgumentException("rowNumber");
    }
}
