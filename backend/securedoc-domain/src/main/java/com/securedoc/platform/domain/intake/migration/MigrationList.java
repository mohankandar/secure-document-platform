package com.securedoc.platform.domain.intake.migration;

import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0308 (R11): a work list an entity's IT Administrator uploaded for a migration source. Its rows are
 * {@link MigrationListItem}s; it is DONE only when every row has a final state, so nothing is skipped.
 */
public record MigrationList(UUID id, TenantId tenantId, IntegrationConnectionId connectionId, String name, State state,
                            MigrationListSettings settings, boolean forceRefetch, int duplicateRows, ActorId createdBy,
                            Instant createdAt, Instant updatedAt) {

    public static final int MAX_NAME = 200;

    /** RUNNING (fetched inside the window), PAUSED, CANCELLED (for good) or DONE (every row final). */
    public enum State {
        RUNNING, PAUSED, CANCELLED, DONE;

        public boolean finished() { return this == CANCELLED || this == DONE; }
    }

    /** Where one row stands. */
    public enum ItemState {
        WAITING, FETCHING, FETCHED, NOT_FOUND, SKIPPED, REFUSED, FAILED;

        public boolean isFinal() { return this != WAITING && this != FETCHING; }
    }

    /** A list's rows by state; {@code duplicates} are rows of the file that repeated a contract number (kept once). */
    public record Counts(int total, int waiting, int fetching, int fetched, int notFound, int skipped, int refused,
                         int failed, int duplicates) {
        public static final Counts NONE = new Counts(0, 0, 0, 0, 0, 0, 0, 0, 0);

        /** Rows not yet final. */
        public int left() { return waiting + fetching; }

        /** The reconciliation holds: every row is counted once. */
        public boolean reconciles() {
            return total == waiting + fetching + fetched + notFound + skipped + refused + failed;
        }
    }

    public MigrationList {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(createdBy, "createdBy");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        name = name == null || name.isBlank() ? "Work list" : name.strip();
        if (name.length() > MAX_NAME) name = name.substring(0, MAX_NAME);
        if (duplicateRows < 0) throw new IllegalArgumentException("duplicateRows");
    }

    public MigrationList withState(State next, Instant at) {
        return new MigrationList(id, tenantId, connectionId, name, next, settings, forceRefetch, duplicateRows, createdBy,
                createdAt, at);
    }

    /**
     * Design 0308 step 6: a failed fetch is tried again after 5 minutes, 15 minutes and 1 hour; after the fourth failure
     * the row is FAILED. Empty means final.
     */
    public static Optional<Duration> retryAfter(int failedAttempts) {
        return switch (failedAttempts) {
            case 1 -> Optional.of(Duration.ofMinutes(5));
            case 2 -> Optional.of(Duration.ofMinutes(15));
            case 3 -> Optional.of(Duration.ofHours(1));
            default -> Optional.empty();
        };
    }
}
