package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelinePriority;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0186 (with 0158, LV-025): the cases in Review, chosen, ordered, counted and paged in SQL. Review lists cases, not
 * findings: a page holds whole cases, so a case is never split. The order is the Review order: Urgent, Normal, Low (a
 * case with no priority is Normal), then the oldest case, then the case id.
 */
public interface ReviewCaseQueue {

    /** One case in Review: its priority, its age, its open findings (DETECTED, on a page) and whether its field check waits. */
    record ReviewCase(PackageId packageId, PipelinePriority priority, Instant createdAt, int openFindings,
                      boolean fieldCheckHeld) {
        public ReviewCase {
            Objects.requireNonNull(packageId);
            Objects.requireNonNull(priority);
            Objects.requireNonNull(createdAt);
            if (openFindings < 0) throw new IllegalArgumentException("openFindings must not be negative");
        }

        /** The place right after this case in the Review order. */
        public Cursor cursor() {
            return new Cursor(priority.rank(), createdAt, packageId.value());
        }
    }

    /** A place in the Review order (keyset): the cases after it come next. */
    record Cursor(int rank, Instant createdAt, UUID packageId) {
        public Cursor {
            Objects.requireNonNull(createdAt);
            Objects.requireNonNull(packageId);
        }
    }

    /** What waits in Review for the whole entity. */
    record Totals(int cases, int openFindings, int fieldChecks) {
    }

    /** At most {@code limit} cases in Review after {@code after} (from the start when empty), in the Review order. */
    List<ReviewCase> page(TenantId tenantId, Optional<Cursor> after, int limit);

    /** The totals of everything in Review for the entity. */
    Totals totals(TenantId tenantId);

    /** The open findings (DETECTED, on a page) of each named case that is in Review; a case with none is absent. */
    Map<PackageId, Integer> openFindings(TenantId tenantId, Collection<PackageId> packageIds);
}
