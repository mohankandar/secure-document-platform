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
 * no deletion time (it waits for IT). Task 0154 (owner 30 Nov 2026): a case closed without delivery follows the keep
 * settings, each copy its own, counted from the close (it was a fixed 7 days in 0141).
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
        for (int days : new int[]{1, 7, 30, 365}) {
            assertFalse(waiting.isFinalPurgeDue(now.plus(Duration.ofDays(days))), "never deleted automatically: " + days);
            assertFalse(waiting.isRedactedPurgeDue(now.plus(Duration.ofDays(days))), "redacted copy kept: " + days);
        }
    }

    @Test
    void aCaseClosedWithoutDeliveryFollowsEachKeepSettingFromTheCloseNeverLater() {
        // original, redacted copy: 24 h / 5 days, 5 days / 24 h, 7 days / 7 days
        int[][] settings = {{24, 120}, {120, 24}, {168, 168}};
        for (int[] keep : settings) {
            TenantLifecyclePolicy policy = new TenantLifecyclePolicy(tenant, keep[0], keep[1], 168, false, now);
            PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
            assertTrue(life.deleteAfterClosing(now, policy));
            Instant original = now.plus(Duration.ofHours(keep[0]));
            Instant redacted = now.plus(Duration.ofHours(keep[1]));
            assertEquals(original, life.technicalHoldUntil().orElseThrow());
            assertEquals(redacted, life.redactedDeleteAt().orElseThrow());
            assertTrue(life.originalDeleteAt().isEmpty(), "never marked as delivered");
            assertFalse(life.currentBatchDelivered());
            assertFalse(life.deleteAfterClosing(now.plus(Duration.ofDays(2)), policy), "closing again never moves it later");
            assertEquals(original, life.technicalHoldUntil().orElseThrow());
            assertFalse(life.isFinalPurgeDue(original.minusSeconds(1)));
            assertTrue(life.isFinalPurgeDue(original));
            assertFalse(life.isRedactedPurgeDue(redacted.minusSeconds(1)));
            assertTrue(life.isRedactedPurgeDue(redacted));
        }
    }

    @Test
    void aShorterSettingAtALaterCloseMovesItEarlierNeverLater() {
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.deleteAfterClosing(now, new TenantLifecyclePolicy(tenant, 168, 168, 168, false, now));
        Instant later = now.plus(Duration.ofHours(1));
        assertTrue(life.deleteAfterClosing(later, new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now)));
        assertEquals(later.plus(Duration.ofHours(24)), life.technicalHoldUntil().orElseThrow());
        assertEquals(later.plus(Duration.ofHours(24)), life.redactedDeleteAt().orElseThrow());
    }

    @Test
    void aRedactedCopyAlreadyDeletedGetsNoNewTime() {
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.markRedactedPurged(now.minusSeconds(60));
        life.deleteAfterClosing(now, new TenantLifecyclePolicy(tenant, 24, 48, 168, false, now));
        assertTrue(life.redactedDeleteAt().isEmpty());
        assertEquals(now.plus(Duration.ofHours(24)), life.technicalHoldUntil().orElseThrow());
    }

    @Test
    void aDeliveredCaseKeepsItsOwnDatesWhenClosed() {
        TenantLifecyclePolicy policy = new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now);
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.recordSuccessfulExport(1, now.minus(Duration.ofDays(3)), policy);
        assertFalse(life.deleteAfterClosing(now, policy), "delivered: its keep period after delivery runs");
        assertTrue(life.technicalHoldUntil().isEmpty());
    }

    @Test
    void anEarlierBatchsDeletionTimeDoesNotCarryOverToTheNextBatch() {
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.deleteAfterClosing(now.minus(Duration.ofDays(8)), new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now));
        life.markFinalPurged(now.minus(Duration.ofDays(1)));
        life.startNextBatch(now);
        assertTrue(life.technicalHoldUntil().isEmpty());
        assertFalse(life.isFinalPurgeDue(now), "the new batch's files are not deleted at once");
    }
}
