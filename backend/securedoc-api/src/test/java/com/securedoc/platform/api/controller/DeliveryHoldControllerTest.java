package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.ProductAuthorizationPolicy;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHold;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHoldService;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHoldStore;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The Platform Operations delivery-hold API (set, list, lift), its checks and its capability. */
class DeliveryHoldControllerTest {

    private final List<DeliveryHold> holds = new ArrayList<>();
    private final List<UUID> lifted = new ArrayList<>();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final DeliveryHoldStore store = new DeliveryHoldStore() {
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
            return active().stream().anyMatch(h -> h.id().equals(id)) && lifted.add(id);
        }
    };
    private final java.util.Map<HttpServletRequest, AuthenticatedPrincipal> principals = new java.util.HashMap<>();
    private final TenantId ownEntity = TenantId.generate();
    private final TenantId otherEntity = TenantId.generate();
    private final TenantId noSuchEntity = TenantId.generate();
    private final HttpServletRequest ops = request("ops-person", ownEntity, "PLATFORM_OPERATIONS_ADMIN");
    private final HttpServletRequest itAdmin = request("it-person", ownEntity, "TENANT_IT_ADMIN");
    private final HttpServletRequest otherItAdmin = request("it-other", otherEntity, "TENANT_IT_ADMIN");
    private final RequestContextResolver context = mock(RequestContextResolver.class);
    private final DeliveryHoldController controller;

    private static final DeliveryHoldController.LiftRequest DONE = new DeliveryHoldController.LiftRequest("OTHER");

    DeliveryHoldControllerTest() {
        for (var r : List.of(ops, itAdmin, otherItAdmin)) {
            when(context.resolvePrincipal(r)).thenReturn(principals.get(r));
            when(context.resolveCorrelationId(r)).thenReturn(CorrelationId.generate());
        }
        controller = new DeliveryHoldController(context, new DeliveryHoldService(store,
                (t, p, key) -> Optional.empty(), new AuditService(audits::add), Clock.systemUTC())
                .entityCheck(entity -> !entity.equals(noSuchEntity)), new ProductAuthorizationPolicy());
    }

    private HttpServletRequest request(String name, TenantId entity, String role) {
        HttpServletRequest r = mock(HttpServletRequest.class);
        principals.put(r, AuthenticatedPrincipal.of(ActorId.generate(), entity, name, Set.of(role)));
        return r;
    }

    private static DeliveryHoldController.SetRequest entity(TenantId entity, String reason) {
        return new DeliveryHoldController.SetRequest("ENTITY", entity.value().toString(), null, null, null, reason);
    }

    @Test
    void anEntityHoldIsSetListedAndLiftedOnce() {
        TenantId held = TenantId.generate();
        var set = controller.set(entity(held, "SUSPECTED_LEAK"), ops).getBody();
        assertEquals("ENTITY", set.scope());
        assertEquals(held.value().toString(), set.entityId());
        assertEquals("ops-person", set.setBy());
        assertEquals("PLATFORM_OPERATIONS", set.setRole());
        assertEquals("SUSPECTED_LEAK", set.reason());

        var listed = controller.active(ops);
        assertTrue(listed.getHeaders().getCacheControl().contains("no-store"));
        assertEquals(List.of(set.id()), listed.getBody().stream().map(DeliveryHoldController.HoldView::id).toList());

        assertTrue(controller.lift(set.id(), DONE, ops).getBody().lifted());
        assertFalse(controller.lift(set.id(), DONE, ops).getBody().lifted(), "a lifted hold can't be lifted again");
        assertTrue(controller.active(ops).getBody().isEmpty());
        assertEquals(List.of(AuditAction.DELIVERY_HOLD_SET, AuditAction.DELIVERY_HOLD_LIFTED),
                audits.stream().map(AuditRecord::action).toList());
    }

    @Test
    void anAllHoldNeedsNoEntity() {
        var set = controller.set(new DeliveryHoldController.SetRequest("ALL", null, null, null, null, "ENGINE_PROBLEM"),
                ops).getBody();
        assertEquals("ALL", set.scope());
        assertNull(set.entityId());
    }

    @Test
    void anItAdminHoldsListsAndLiftsItsOwnEntityOnly() {
        var own = controller.set(entity(ownEntity, "CUSTOMER_REQUEST"), itAdmin).getBody();
        assertEquals("IT_ADMIN", own.setRole());
        controller.set(entity(otherEntity, "SUSPECTED_LEAK"), ops);

        assertThrows(AccessDeniedException.class, () -> controller.set(entity(otherEntity, "OTHER"), itAdmin));
        assertThrows(AccessDeniedException.class, () -> controller.set(
                new DeliveryHoldController.SetRequest("ALL", null, null, null, null, "OTHER"), itAdmin));
        assertEquals(List.of(own.id()), controller.active(itAdmin).getBody().stream()
                .map(DeliveryHoldController.HoldView::id).toList(), "only its own entity's holds");
        assertEquals(2, controller.active(ops).getBody().size());

        assertThrows(AccessDeniedException.class, () -> controller.lift(own.id(), DONE, ops), "ops can't lift IT's");
        assertThrows(AccessDeniedException.class, () -> controller.lift(own.id(), DONE, otherItAdmin), "another entity");
        assertTrue(controller.lift(own.id(), DONE, itAdmin).getBody().lifted());
    }

    @Test
    void anItAdminCanNotLiftAPlatformOperationsHold() {
        var byOps = controller.set(entity(ownEntity, "SUSPECTED_LEAK"), ops).getBody();
        assertThrows(AccessDeniedException.class, () -> controller.lift(byOps.id(), DONE, itAdmin));
        assertEquals(1, controller.active(ops).getBody().size());
    }

    @Test
    void anItAdminSeesAPlatformOperationsHoldAsTheVendorsWithoutOurPersonOrInvestigation() {
        UUID investigation = UUID.randomUUID();
        var byOps = controller.set(new DeliveryHoldController.SetRequest("ENTITY", ownEntity.value().toString(), null,
                null, investigation.toString(), "SUSPECTED_LEAK"), ops).getBody();
        var own = controller.set(entity(ownEntity, "CUSTOMER_REQUEST"), itAdmin).getBody();

        var seenByIt = controller.active(itAdmin).getBody().stream()
                .collect(java.util.stream.Collectors.toMap(DeliveryHoldController.HoldView::id, v -> v));
        var vendors = seenByIt.get(byOps.id());
        assertEquals("Platform operations (vendor)", vendors.setBy());
        assertNull(vendors.investigationId(), "our investigation stays ours");
        assertEquals("PLATFORM_OPERATIONS", vendors.setRole());
        assertEquals("SUSPECTED_LEAK", vendors.reason());
        assertEquals(byOps.setAt(), vendors.setAt());
        assertEquals("it-person", seenByIt.get(own.id()).setBy(), "its own hold shows in full");

        var seenByOps = controller.active(ops).getBody().stream()
                .filter(v -> v.id().equals(byOps.id())).findFirst().orElseThrow();
        assertEquals("ops-person", seenByOps.setBy());
        assertEquals(investigation.toString(), seenByOps.investigationId());
    }

    @Test
    void unclearRequestsAreRefusedAndSetNothing() {
        for (var wrong : Arrays.asList(null,
                new DeliveryHoldController.SetRequest(null, null, null, null, null, "OTHER"),
                new DeliveryHoldController.SetRequest("EVERYTHING", null, null, null, null, "OTHER"),
                new DeliveryHoldController.SetRequest("ENTITY", "not-an-id", null, null, null, "OTHER"),
                new DeliveryHoldController.SetRequest("ENTITY", null, null, null, null, "OTHER"),
                entity(noSuchEntity, "OTHER"),
                new DeliveryHoldController.SetRequest("ENGINE", null, "clerk", null, null, "OTHER"),
                entity(ownEntity, null),
                entity(ownEntity, "because I said so"))) {
            assertThrows(ValidationException.class, () -> controller.set(wrong, ops), String.valueOf(wrong));
        }
        assertThrows(ValidationException.class, () -> controller.lift("not-an-id", DONE, ops));
        var set = controller.set(entity(ownEntity, "OTHER"), ops).getBody();
        assertThrows(ValidationException.class, () -> controller.lift(set.id(), null, ops), "a lift needs a reason");
        assertThrows(ValidationException.class,
                () -> controller.lift(set.id(), new DeliveryHoldController.LiftRequest("free text"), ops));
        assertEquals(1, holds.size());
        assertEquals(1, audits.size());
    }

    @Test
    void everyEndpointIsForPlatformOperationsOrTheItAdmin() {
        for (String method : List.of("active", "set", "lift")) {
            var found = Arrays.stream(DeliveryHoldController.class.getMethods())
                    .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
            assertEquals(List.of(UserCapability.PLATFORM_OPERATIONS, UserCapability.TECHNICAL_HOLD_MANAGE),
                    List.of(found.getAnnotation(RequireCapability.class).value()), method);
        }
    }
}
