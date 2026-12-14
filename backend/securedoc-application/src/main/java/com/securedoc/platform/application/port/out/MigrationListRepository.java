package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.migration.MigrationList;
import com.securedoc.platform.domain.intake.migration.MigrationListItem;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0308: migration work lists and their rows ({@code migration_lists}, {@code migration_list_items}). Every read and
 * change is scoped by entity. Rows are claimed with {@code FOR UPDATE SKIP LOCKED} and a lease, so two workers never
 * fetch the same row and a row left FETCHING after a stop goes back to waiting.
 */
public interface MigrationListRepository {

    /** A row as the upload found it: WAITING, or REFUSED with its LV code. */
    record NewItem(int rowNumber, String contractNumber, MigrationList.ItemState state, String lvCode) {
        @Override public String toString() { return "NewItem[" + rowNumber + ", " + state + "]"; }
    }

    /** Saves a new list and all its rows in one transaction. */
    void create(MigrationList list, List<NewItem> items);

    Optional<MigrationList> find(TenantId tenantId, UUID listId);

    /** The entity's lists for one source, newest first. */
    List<MigrationList> lists(TenantId tenantId, IntegrationConnectionId connectionId);

    /** Every RUNNING list of every entity (the worker's round). */
    List<MigrationList> running();

    /** Saves the list's state (and updated_at). */
    void saveState(MigrationList list);

    MigrationList.Counts counts(TenantId tenantId, UUID listId);

    /** The rows in file order, for the reconciliation. */
    List<MigrationListItem> items(TenantId tenantId, UUID listId);

    /** Rows FETCHING whose lease ran out go back to WAITING; returns how many. */
    int releaseExpired(Instant now);

    /** Rows of the list FETCHING now under a lease that has not run out. */
    int fetching(UUID listId, Instant now);

    /**
     * Claims at most {@code limit} WAITING rows that are due (no next try, or its time has come), in file order: each
     * becomes FETCHING until {@code leaseUntil}. Rows another worker holds are skipped, never waited for.
     */
    List<MigrationListItem> claim(UUID listId, int limit, Instant now, Instant leaseUntil);

    /** A FETCHING row ends in a final state; false when the row is no longer FETCHING (its lease ran out). */
    boolean finish(UUID itemId, MigrationList.ItemState state, String lvCode, PackageId packageId, Instant now);

    /** A FETCHING row is FAILED for good after its last try, with its failures counted; false when not FETCHING. */
    boolean fail(UUID itemId, int attempts, String lvCode, Instant now);

    /** A FETCHING row goes back to WAITING until {@code nextAttemptAt}, with its failures counted so far. */
    boolean retryLater(UUID itemId, int attempts, String lvCode, Instant nextAttemptAt, Instant now);

    /**
     * Design 0308 Q5: the newest case for this contract number made from an earlier work list of the entity, when it is a
     * migration case that is neither rejected nor cancelled.
     */
    Optional<PackageId> migratedCase(TenantId tenantId, String contractNumber);

    /** A RUNNING list whose rows are all final becomes DONE; true when it did. */
    boolean markDoneIfFinished(UUID listId, Instant now);

    /** Rows that reached each final state in the period, for the entity (the daily report and the night kit). */
    MigrationList.Counts finishedBetween(TenantId tenantId, Instant from, Instant to);
}
