package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditOutcome;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which cases a Platform Operations delivery hold covers, set and lift. */
class DeliveryHoldServiceTest {

    /** As a real store keeps them: lifted holds stay, with their lifted time. */
    static final class MemoryStore implements DeliveryHoldStore {
        final List<DeliveryHold> holds = new ArrayList<>();
        final List<UUID> lifted = new ArrayList<>();

        @Override
        public List<DeliveryHold> active() {
            return holds.stream().filter(h -> !lifted.contains(h.id())).toList();
        }

        @Override
        public void add(DeliveryHold hold) {
            holds.add(hold);
        }

        @Override
        public boolean lift(UUID id, Instant liftedAt, String liftedBy, DeliveryHold.Reason reason) {
            if (active().stream().noneMatch(h -> h.id().equals(id))) return false;
            return lifted.add(id);
        }
    }

    private final MemoryStore store = new MemoryStore();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final TenantId entityA = TenantId.generate();
    private final TenantId entityB = TenantId.generate();
    private final PackageId clerkCase = PackageId.generate();
    private final PackageId plainCase = PackageId.generate();
    private final PackageId unknownCase = PackageId.generate();
    private final Map<PackageId, String> clerkOf = Map.of(clerkCase, "on", plainCase, "off");
    private final DeliveryHoldService service = new DeliveryHoldService(store,
            (t, p, key) -> "clerk".equals(key) ? Optional.ofNullable(clerkOf.get(p)) : Optional.empty(),
            new AuditService(audits::add), Clock.systemUTC());
    private final ActorId operator = ActorId.generate();

    private DeliveryHold set(DeliveryHold.Scope scope, TenantId entity, String key, String value) {
        return service.set(scope, entity, key, value, null, OPS, LEAK, entityA, operator, "ops", CorrelationId.generate());
    }

    private static final DeliveryHold.Setter OPS = DeliveryHold.Setter.PLATFORM_OPERATIONS;
    private static final DeliveryHold.Setter IT = DeliveryHold.Setter.IT_ADMIN;
    private static final DeliveryHold.Reason LEAK = DeliveryHold.Reason.SUSPECTED_LEAK;
    private static final DeliveryHold.Reason DONE = DeliveryHold.Reason.OTHER;

    private DeliveryHold setByItAdmin(DeliveryHold.Scope scope, TenantId entity, TenantId signedInTo) {
        return service.set(scope, entity, null, null, null, IT, DeliveryHold.Reason.CUSTOMER_REQUEST, signedInTo,
                operator, "it", CorrelationId.generate());
    }

    private boolean lift(DeliveryHold hold, Set<DeliveryHold.Setter> roles, TenantId signedInTo) {
        return service.lift(hold.id(), roles, DONE, signedInTo, operator, "someone", CorrelationId.generate());
    }

    @Test
    void noHoldCoversNothing() {
        assertFalse(service.covers(entityA, clerkCase));
    }

    @Test
    void allCoversEveryCaseOfEveryEntity() {
        set(DeliveryHold.Scope.ALL, null, null, null);
        assertTrue(service.covers(entityA, plainCase));
        assertTrue(service.covers(entityB, clerkCase));
    }

    @Test
    void anEntityHoldCoversOnlyThatEntity() {
        set(DeliveryHold.Scope.ENTITY, entityA, null, null);
        assertTrue(service.covers(entityA, plainCase));
        assertFalse(service.covers(entityB, plainCase));
    }

    @Test
    void anEntityHoldOnAnIdNoEntityHasIsRefusedAndNotAudited() {
        service.entityCheck(entityA::equals);
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> set(DeliveryHold.Scope.ENTITY, entityB, null, null));
        assertTrue(refused.getMessage().contains("No entity has this id"), refused.getMessage());
        assertTrue(store.active().isEmpty());
        assertTrue(audits.isEmpty());
        set(DeliveryHold.Scope.ENTITY, entityA, null, null);
        assertEquals(1, store.active().size(), "a known entity is held");
    }

    @Test
    void anEngineHoldCoversTheCasesThatStartedWithThatValueAndOnesThatCanNotBeTold() {
        set(DeliveryHold.Scope.ENGINE, null, "clerk", "on");
        assertTrue(service.covers(entityA, clerkCase));
        assertFalse(service.covers(entityB, plainCase), "started with the clerk off");
        assertTrue(service.covers(entityA, unknownCase), "no profile to tell: held (fail closed)");
    }

    @Test
    void anEngineHoldWithNoCaseProfilesCoversEveryCase() {
        DeliveryHoldService noProfiles = new DeliveryHoldService(store, null, new AuditService(audits::add),
                Clock.systemUTC());
        set(DeliveryHold.Scope.ENGINE, null, "clerk", "on");
        assertTrue(noProfiles.covers(entityB, plainCase));
    }

    @Test
    void holdsThatCanNotBeReadHoldEveryCase() {
        DeliveryHoldService broken = new DeliveryHoldService(new DeliveryHoldStore() {
            @Override
            public List<DeliveryHold> active() {
                throw new IllegalStateException("database down");
            }

            @Override
            public void add(DeliveryHold hold) { }

            @Override
            public boolean lift(UUID id, Instant liftedAt, String liftedBy, DeliveryHold.Reason reason) {
                return false;
            }
        }, null, new AuditService(audits::add), Clock.systemUTC());
        assertTrue(broken.covers(entityA, plainCase));
    }

    @Test
    void settingAndLiftingAreAuditedAndLiftingReleases() {
        AtomicInteger releases = new AtomicInteger();
        service.onLift(c -> releases.incrementAndGet());
        DeliveryHold hold = set(DeliveryHold.Scope.ENTITY, entityB, null, null);
        assertEquals(AuditAction.DELIVERY_HOLD_SET, audits.get(0).action());
        assertTrue(audits.get(0).detail().contains("scope=ENTITY, entity=" + entityB.value()), audits.get(0).detail());

        assertTrue(audits.get(0).detail().contains("setter=PLATFORM_OPERATIONS, reason=SUSPECTED_LEAK"),
                audits.get(0).detail());

        assertTrue(lift(hold, Set.of(OPS), entityA));
        assertEquals(AuditAction.DELIVERY_HOLD_LIFTED, audits.get(1).action());
        assertTrue(audits.get(1).detail().endsWith("liftReason=OTHER"), audits.get(1).detail());
        assertEquals(1, releases.get());
        assertFalse(service.covers(entityB, plainCase));

        assertFalse(lift(hold, Set.of(OPS), entityA), "lifted already");
        assertFalse(service.lift(UUID.randomUUID(), Set.of(OPS), DONE, entityA, operator, "ops", CorrelationId.generate()));
        assertEquals(1, releases.get(), "nothing released again");
        assertEquals(2, audits.size());
    }

    @Test
    void aHoldNamesExactlyOneScopeAndOnlyCodes() {
        assertThrows(IllegalArgumentException.class, () -> set(DeliveryHold.Scope.ENTITY, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> set(DeliveryHold.Scope.ALL, entityA, null, null));
        assertThrows(IllegalArgumentException.class, () -> set(DeliveryHold.Scope.ENGINE, null, "clerk", null));
        assertThrows(IllegalArgumentException.class, () -> set(DeliveryHold.Scope.ENGINE, null, "clerk", "On Now!"));
        assertTrue(store.holds.isEmpty());
    }

    @Test
    void withNoStoreSetUpNoHoldCanBeSet() {
        DeliveryHoldService none = new DeliveryHoldService(DeliveryHoldStore.NONE, null, new AuditService(audits::add),
                Clock.systemUTC());
        assertThrows(IllegalStateException.class, () -> none.set(DeliveryHold.Scope.ALL, null, null, null, null,
                OPS, LEAK, entityA, operator, "ops", CorrelationId.generate()));
        assertFalse(none.covers(entityA, plainCase));
        assertTrue(audits.isEmpty());
    }

    @Test
    void anItAdminHoldsTheEntityItIsSignedInToAndNothingElse() {
        DeliveryHold own = setByItAdmin(DeliveryHold.Scope.ENTITY, entityA, entityA);
        assertEquals(IT, own.setter());
        assertTrue(service.covers(entityA, plainCase));

        assertThrows(DeliveryHoldService.NotAllowed.class, () -> setByItAdmin(DeliveryHold.Scope.ENTITY, entityB, entityA),
                "another entity");
        assertThrows(DeliveryHoldService.NotAllowed.class, () -> setByItAdmin(DeliveryHold.Scope.ALL, null, entityA),
                "all entities");
        assertFalse(service.covers(entityB, plainCase));
        assertEquals(1, store.holds.size());
        assertEquals(2, audits.stream().filter(a -> a.outcome() == AuditOutcome.DENIED).count(), "refusals audited");
    }

    @Test
    void onlyTheRoleThatSetAHoldLiftsIt() {
        DeliveryHold byOps = set(DeliveryHold.Scope.ENTITY, entityA, null, null);
        DeliveryHold byIt = setByItAdmin(DeliveryHold.Scope.ENTITY, entityA, entityA);

        assertThrows(DeliveryHoldService.NotAllowed.class, () -> lift(byOps, Set.of(IT), entityA), "IT can't lift ops'");
        assertThrows(DeliveryHoldService.NotAllowed.class, () -> lift(byIt, Set.of(OPS), entityA), "ops can't lift IT's");
        assertEquals(2, store.active().size());

        assertTrue(lift(byIt, Set.of(IT), entityA), "another IT admin of the same entity");
        assertTrue(lift(byOps, Set.of(OPS, IT), entityB), "someone in both roles");
        assertTrue(store.active().isEmpty());
    }

    @Test
    void anItAdminLiftsOnlyOnItsOwnEntity() {
        DeliveryHold byIt = setByItAdmin(DeliveryHold.Scope.ENTITY, entityA, entityA);
        assertThrows(DeliveryHoldService.NotAllowed.class, () -> lift(byIt, Set.of(IT), entityB));
        assertEquals(1, store.active().size());
    }

    @Test
    void anItAdminSeesOnlyTheHoldsOnItsOwnEntity() {
        set(DeliveryHold.Scope.ALL, null, null, null);
        set(DeliveryHold.Scope.ENTITY, entityB, null, null);
        DeliveryHold own = setByItAdmin(DeliveryHold.Scope.ENTITY, entityA, entityA);
        DeliveryHold opsOnA = set(DeliveryHold.Scope.ENTITY, entityA, null, null);
        assertEquals(List.of(own, opsOnA), service.activeOn(entityA));
        assertEquals(4, service.active().size());
    }
}
