package com.securedoc.platform.domain.finding;

import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0336: a finding dismissed by a named automatic rule (the clerk's keep proofs) records that rule. */
class FindingDismissAutomatically0336Test {

    private static Finding finding() {
        return Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.SSN,
                FindingLocation.withBounds(1, 0, 0, FindingLocation.BoundingBox.of(0.1, 0.2, 0.3, 0.04)),
                Confidence.of(0.7), DetectorSource.of("pattern", "1"));
    }

    @Test
    void anAutomaticDismissalNamesItsRule() {
        Finding f = finding();
        f.dismissAutomatically("CLERK_OTHER_LABEL", "Kept by the clerk: another label claims it");
        assertEquals(FindingStatus.DISMISSED, f.status());
        assertEquals("AUTO:CLERK_OTHER_LABEL", f.decision().decidedBy());
        assertTrue(f.decision().automatic());
        assertEquals("CLERK_OTHER_LABEL", f.decision().rule());
        assertNull(f.decision().heldReason());
        assertEquals(Finding.SYSTEM, f.evidenceHistory().get(0).actorId());
    }

    @Test
    void onlyAnUndecidedFindingIsDismissed() {
        Finding f = finding();
        f.confirmAutomatically("CLERK_OWN_LABEL", "x");
        assertThrows(RuntimeException.class, () -> f.dismissAutomatically("CLERK_MASKED", "x"));
    }
}
