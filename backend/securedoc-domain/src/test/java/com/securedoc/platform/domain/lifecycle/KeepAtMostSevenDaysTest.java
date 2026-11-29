package com.securedoc.platform.domain.lifecycle;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Task 0115 (owner rule 2026-11-27): no file is kept longer than 7 days; a stored value above it counts as 7 days. */
class KeepAtMostSevenDaysTest {

    private final TenantId tenant = TenantId.generate();
    private final Instant now = Instant.parse("2026-11-28T12:00:00Z");

    @Test
    void aSettingAboveSevenDaysIsRefused() {
        assertDoesNotThrow(() -> new TenantLifecyclePolicy(tenant, 168, 72, 168, false, now));
        assertThrows(IllegalArgumentException.class, () -> new TenantLifecyclePolicy(tenant, 169, 24, 168, false, now), "originals");
        assertThrows(IllegalArgumentException.class, () -> new TenantLifecyclePolicy(tenant, 24, 73, 168, false, now), "redacted copy");
        assertThrows(IllegalArgumentException.class, () -> new TenantLifecyclePolicy(tenant, 24, 24, 169, false, now), "stopped case");
        assertThrows(IllegalArgumentException.class, () -> new TenantLifecyclePolicy(tenant, 24, 24, 71, false, now), "below 3 days");
        assertEquals(168, TenantLifecyclePolicy.MAX_KEEP_HOURS);
        assertEquals(168, TenantLifecyclePolicy.defaults(tenant).neverExportedHoldHours());
    }

    @Test
    void aStoredValueAboveSevenDaysCountsAsSevenDays() {
        TenantLifecyclePolicy old = TenantLifecyclePolicy.fromStored(tenant, 24 * 30, 168, 720, true, now);
        assertEquals(168, old.originalRetentionHours());
        assertEquals(72, old.redactedCacheHours());
        assertEquals(168, old.neverExportedHoldHours());
        assertEquals(true, old.finalApprovalRequired());
        TenantLifecyclePolicy within = TenantLifecyclePolicy.fromStored(tenant, 48, 24, 72, false, now);
        assertEquals(new TenantLifecyclePolicy(tenant, 48, 24, 72, false, now), within, "values within the rule are kept as they are");
    }

    @Test
    void aStoppedCaseIsNeverKeptLongerThanItsHold() {
        TenantLifecyclePolicy policy = new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now);
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.ensureNeverExportedTechnicalHold(now, policy);
        Instant hold = now.plus(Duration.ofDays(7));
        assertEquals(hold, life.technicalHoldUntil().orElseThrow());

        assertThrows(IllegalStateException.class, () -> life.extendTechnicalHold(now.plus(Duration.ofDays(6)), hold.plus(Duration.ofDays(7))),
                "no investigation hold");
        life.restartTechnicalHold(now.plus(Duration.ofDays(5)), policy);
        assertEquals(hold, life.technicalHoldUntil().orElseThrow(), "a restart never ends later than the hold already running");

        TenantLifecyclePolicy shorter = new TenantLifecyclePolicy(tenant, 24, 24, 72, false, now);
        life.restartTechnicalHold(now.plus(Duration.ofDays(1)), shorter);
        assertEquals(now.plus(Duration.ofDays(4)), life.technicalHoldUntil().orElseThrow(), "a shorter window from now does count");
    }

    @Test
    void aCaseWaitingToDeliverIsHeldFromItsFirstFailureNeverLater() {
        TenantLifecyclePolicy policy = new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now);
        TenantLifecyclePolicy shorter = new TenantLifecyclePolicy(tenant, 24, 24, 72, false, now);
        PackageLifecycle waiting = PackageLifecycle.create(PackageId.generate(), tenant);
        assertEquals(true, waiting.holdFromFailure(now.minus(Duration.ofDays(2)), policy, now));
        assertEquals(now.plus(Duration.ofDays(5)), waiting.technicalHoldUntil().orElseThrow(), "7 days from the failure");
        assertEquals(false, waiting.holdFromFailure(now.minus(Duration.ofDays(1)), policy, now), "never moved later");
        assertEquals(true, waiting.holdFromFailure(now.minus(Duration.ofDays(2)), shorter, now), "a shorter period counts");
        assertEquals(now.plus(Duration.ofDays(1)), waiting.technicalHoldUntil().orElseThrow());
        assertEquals(false, waiting.isFinalPurgeDue(now));
        assertEquals(true, waiting.isFinalPurgeDue(now.plus(Duration.ofDays(1))));
    }

    @Test
    void aDeliveredCaseWhoseNextBatchFailsIsDeletedSevenDaysAfterThatFailure() {
        TenantLifecyclePolicy policy = new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now);
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.recordSuccessfulExport(1, now.minus(Duration.ofDays(3)), policy);
        assertEquals(false, life.ensureNeverExportedTechnicalHold(now, policy), "delivered: its keep period after delivery runs");
        life.startNextBatch(now);
        assertEquals(true, life.ensureNeverExportedTechnicalHold(now, policy), "the next batch failed: its own failure hold");
        assertEquals(now.plus(Duration.ofDays(7)), life.technicalHoldUntil().orElseThrow());
        assertEquals(false, life.isFinalPurgeDue(now.plus(Duration.ofDays(6))));
        assertEquals(true, life.isFinalPurgeDue(now.plus(Duration.ofDays(7))), "not kept beyond 7 days although delivered once");
    }

    @Test
    void anEarlierBatchsHoldDoesNotCarryOverToTheNextBatch() {
        TenantLifecyclePolicy policy = new TenantLifecyclePolicy(tenant, 24, 24, 168, false, now);
        PackageLifecycle life = PackageLifecycle.create(PackageId.generate(), tenant);
        life.ensureNeverExportedTechnicalHold(now.minus(Duration.ofDays(8)), policy);
        life.markFinalPurged(now.minus(Duration.ofDays(1)));
        life.startNextBatch(now);
        assertEquals(true, life.technicalHoldUntil().isEmpty());
        assertEquals(false, life.isFinalPurgeDue(now), "the new batch's files are not deleted at once");
    }
}
