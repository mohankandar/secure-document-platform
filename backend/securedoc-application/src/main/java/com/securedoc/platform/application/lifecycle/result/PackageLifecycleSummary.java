package com.securedoc.platform.application.lifecycle.result;

import com.securedoc.platform.domain.identity.PackageId;

import java.time.Instant;

public record PackageLifecycleSummary(
        PackageId packageId,
        int successfulExportCycles,
        int maximumExportCycles,
        boolean canReprocess,
        boolean finalApprovalRequired,
        boolean finalApprovalGranted,
        Instant lastExportedAt,
        Instant originalDeleteAt,
        Instant redactedDeleteAt,
        Instant technicalHoldUntil,
        Instant redactedPurgedAt,
        Instant originalPurgedAt,
        Instant purgedAt,
        String lastDestinationType,
        /** Task 0115: after the files are deleted: DELIVERED or NOT_DELIVERED (the current batch); null while they are kept. */
        String filesDeleted,
        /** Task 0115: why: KEEP_PERIOD_ENDED, NOT_DELIVERED_IN_TIME, REJECTED or CANCELLED; null while the files are kept. */
        String filesDeletedReason,
        /** Task 0154: the entity's keep setting for originals, in hours (a closed case's files follow it from the close). */
        int originalKeepHours
) {
}
