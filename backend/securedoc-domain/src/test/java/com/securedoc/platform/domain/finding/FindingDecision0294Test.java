package com.securedoc.platform.domain.finding;

import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0294 (R7): every decision on a finding records who or what made it, when, and why it was held. */
class FindingDecision0294Test {

    private static Finding finding() {
        return Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.SSN,
                FindingLocation.withBounds(1, 0, 0, FindingLocation.BoundingBox.of(0.1, 0.2, 0.3, 0.04)),
                Confidence.of(0.97), DetectorSource.of("pattern", "1"));
    }

    @Test
    void anUndecidedFindingHasNoDecision() {
        assertNull(finding().decision());
    }

    @Test
    void anAutomaticConfirmationNamesItsRuleAndWasNeverHeld() {
        Finding f = finding();
        f.noteHeldReason("LOW_CONFIDENCE"); // a reason noted by mistake is never kept with an automatic decision
        f.confirmAutomatically("CONFIDENCE_POLICY", "Auto-confirmed by tenant confidence policy");
        assertEquals(FindingStatus.CONFIRMED, f.status());
        assertEquals("AUTO:CONFIDENCE_POLICY", f.decision().decidedBy());
        assertTrue(f.decision().automatic());
        assertEquals("CONFIDENCE_POLICY", f.decision().rule());
        assertNull(f.decision().heldReason());
        assertNotNull(f.decision().decidedAt());
        assertEquals(Finding.SYSTEM, f.evidenceHistory().get(0).actorId());
    }

    @Test
    void aPersonsConfirmationNamesThePersonAndKeepsWhyItWasHeld() {
        Finding f = finding();
        ActorId person = ActorId.generate();
        f.noteHeldReason("POLICY_REVIEW");
        f.confirm(person, "ok");
        assertEquals(person.value().toString(), f.decision().decidedBy());
        assertFalse(f.decision().automatic());
        assertNull(f.decision().rule());
        assertEquals("POLICY_REVIEW", f.decision().heldReason());
    }

    @Test
    void aPersonsDismissalIsRecordedToo() {
        Finding f = finding();
        ActorId person = ActorId.generate();
        f.noteHeldReason("LOCATION_UNCERTAIN");
        f.dismiss(person, "not an SSN");
        assertEquals(FindingStatus.DISMISSED, f.status());
        assertEquals(person.value().toString(), f.decision().decidedBy());
        assertEquals("LOCATION_UNCERTAIN", f.decision().heldReason());
    }

    @Test
    void theSystemActorWithoutANamedRuleIsRecordedAsAutomaticNeverAsAPerson() {
        Finding f = finding();
        f.confirm(Finding.SYSTEM, "system");
        assertEquals("AUTO:SYSTEM", f.decision().decidedBy());
        assertTrue(f.decision().automatic());
    }

    @Test
    void markingRedactedKeepsTheDecision() {
        Finding f = finding();
        ActorId person = ActorId.generate();
        f.confirm(person, "ok");
        FindingDecision before = f.decision();
        f.markRedacted(Finding.SYSTEM);
        assertEquals(before, f.decision());
    }

    @Test
    void anAutomaticConfirmationOfADecidedFindingIsRefused() {
        Finding f = finding();
        f.confirm(ActorId.generate(), "ok");
        assertThrows(RuntimeException.class, () -> f.confirmAutomatically("CONFIDENCE_POLICY", "x"));
    }
}
