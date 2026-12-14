package com.securedoc.platform.domain.routing;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.IntakeType;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0307 (R12): a rule's scope decides which cases it may route, by the case's intake type. */
class RuleScopeTest {
    private static final Instant NOW = Instant.parse("2026-12-09T15:00:00Z");

    @Test
    void scopeCoversOnlyItsOwnIntakeTypes() {
        assertTrue(RuleScope.LIVE_ONLY.covers(IntakeType.LIVE));
        assertFalse(RuleScope.LIVE_ONLY.covers(IntakeType.MIGRATION));
        assertFalse(RuleScope.MIGRATION_ONLY.covers(IntakeType.LIVE));
        assertTrue(RuleScope.MIGRATION_ONLY.covers(IntakeType.MIGRATION));
        assertTrue(RuleScope.BOTH.covers(IntakeType.LIVE));
        assertTrue(RuleScope.BOTH.covers(IntakeType.MIGRATION));
        assertThrows(NullPointerException.class, () -> RuleScope.BOTH.covers(null));
    }

    @Test
    void storedValuesDefaultToTodayAndUnknownOnesAreRefused() {
        assertEquals(RuleScope.LIVE_ONLY, RuleScope.fromStored(null));
        assertEquals(RuleScope.LIVE_ONLY, RuleScope.fromStored(" "));
        assertEquals(RuleScope.BOTH, RuleScope.fromStored("BOTH"));
        assertThrows(IllegalArgumentException.class, () -> RuleScope.fromStored("ANY"));
        assertEquals(IntakeType.LIVE, IntakeType.fromStored(null));
        assertEquals(IntakeType.MIGRATION, IntakeType.fromStored("MIGRATION"));
        assertThrows(IllegalArgumentException.class, () -> IntakeType.fromStored("OLD"));
    }

    @Test
    void aRuleIsLiveOnlyUnlessSetAndAnEditWithoutScopeKeepsIt() {
        TenantId tenant = TenantId.generate();
        IntegrationConnectionId destination = IntegrationConnectionId.generate();
        RoutingRule plain = RoutingRule.create(tenant, "Atlanta", RoutingMarkerType.BARCODE, "ATL-1",
                RoutingScanRegion.BOTH, destination, true, NOW);
        assertEquals(RuleScope.LIVE_ONLY, plain.scope());
        assertTrue(plain.appliesTo(IntakeType.LIVE));
        assertFalse(plain.appliesTo(IntakeType.MIGRATION));

        RoutingRule both = RoutingRule.create(tenant, "Atlanta", RoutingMarkerType.BARCODE, "ATL-1",
                RoutingScanRegion.BOTH, destination, true, RuleScope.BOTH, NOW);
        both.update("Atlanta 2", RoutingMarkerType.BARCODE, "ATL-2", RoutingScanRegion.BOTH, destination, true, NOW);
        assertEquals(RuleScope.BOTH, both.scope());
        both.update("Atlanta 2", RoutingMarkerType.BARCODE, "ATL-2", RoutingScanRegion.BOTH, destination, true,
                RuleScope.MIGRATION_ONLY, NOW);
        assertEquals(RuleScope.MIGRATION_ONLY, both.scope());

        assertThrows(NullPointerException.class, () -> RoutingRule.create(tenant, "Atlanta", RoutingMarkerType.BARCODE,
                "ATL-1", RoutingScanRegion.BOTH, destination, true, null, NOW));
        RoutingRule old = RoutingRule.reconstitute(plain.id(), tenant, "Atlanta", RoutingMarkerType.BARCODE, "ATL-1",
                RoutingScanRegion.BOTH, destination, true, NOW, NOW);
        assertEquals(RuleScope.LIVE_ONLY, old.scope());
    }
}
