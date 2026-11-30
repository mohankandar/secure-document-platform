package com.securedoc.platform.domain.lifecycle;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0115 (owner rule 2026-11-27): no file is kept longer than 7 days after delivery; a stored value above it counts as
 * 7 days. Task 0141 (owner Q2, Q17): both copies may be kept up to 7 days after delivery; a case that was not delivered has
 * no deletion time (it waits for IT); a case closed without delivery is deleted 7 days later.
 */
class KeepAtMostSevenDaysTest {

    private final TenantId tenant = TenantId.generate();
    private final Instant now = Instant.parse("2026-11-28T12:00:00Z");

    @Test
    void aSettingAboveSevenDaysIsRefusedForBothCopies() {
        assertDoesNotThrow(() -> new TenantLifecyclePolicy(tenant, 168, 168, 168, false, now), "both copies up to 7 days");
        assertThrows(IllegalArgumentException.class, () -> new TenantLifecyclePolicy(tenant, 169, 24, 168, false, now), "originals");
        assertThrows(IllegalArgumentException.class, () -> new TenantLifecyclePolicy(tenant, 24, 169, 168, false, now), "redacted copy");
        assertEquals(168, TenantLifecyclePolicy.MAX_KEEP_HOURS);
        assertEquals(168, TenantLifecyclePolicy.MAX_REDACTED_CACHE_HOURS);
    }

    @Test
    void aStoredValueAboveSevenDaysCountsAsSevenDays() {
        TenantLifecyclePolicy old = TenantLifecyclePolicy.fromStored(tenant, 24 * 30, 720, 720, true, now);
        assertEquals(168, old.originalRetentionHours());
        assertEquals(168, old.redactedCacheHours());
        assertEquals(true, old.finalApprovalRequired());
        TenantLifecyclePolicy within = TenantLifecyclePolicy.fromStored(tenant, 48, 100, 72, false, now);
        assertEquals(new TenantLifecyclePolicy(tenant, 48, 100, 72, false, now), within, "values within the rule are kept as they are");
    }

    @Test
    void aCaseNotDeliveredHasNoDeletionTime() {
        PackageLifecycle waiting = PackageLifecycle.create(PackageId.generate(), tenant);
        assertTrue(waiting.technicalHoldUntil().isEmpty());
        assertFalse(waiting.isFinalPurgeDue(now.plus(Duration.ofDays(365))), "never deleted automatically");
    }

    @Test
    void aCaseClosedWithoutDeliveryIsDeletedSevenDaysLaterNeverLater() {
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        assertTrue(life.deleteAfterClosing(now));
        assertEquals(now.plus(Duration.ofDays(7)), life.technicalHoldUntil().orElseThrow());
        assertFalse(life.deleteAfterClosing(now.plus(Duration.ofDays(2))), "closing again never moves it later");
        assertEquals(now.plus(Duration.ofDays(7)), life.technicalHoldUntil().orElseThrow());
        assertFalse(life.isFinalPurgeDue(now.plus(Duration.ofDays(6))));
        assertTrue(life.isFinalPurgeDue(now.plus(Duration.ofDays(7))));
    }

    @Test
    void aDeliveredCaseKeepsItsOwnDatesWhenClosed() {
        TenantLifecyclePolicy policy = new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now);
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.recordSuccessfulExport(1, now.minus(Duration.ofDays(3)), policy);
        assertFalse(life.deleteAfterClosing(now), "delivered: its keep period after delivery runs");
        assertTrue(life.technicalHoldUntil().isEmpty());
    }

    @Test
    void anEarlierBatchsDeletionTimeDoesNotCarryOverToTheNextBatch() {
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.deleteAfterClosing(now.minus(Duration.ofDays(8)));
        life.markFinalPurged(now.minus(Duration.ofDays(1)));
        life.startNextBatch(now);
        assertTrue(life.technicalHoldUntil().isEmpty());
        assertFalse(life.isFinalPurgeDue(now), "the new batch's files are not deleted at once");
    }
}
