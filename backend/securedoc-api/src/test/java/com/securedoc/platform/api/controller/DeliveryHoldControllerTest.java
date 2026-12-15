package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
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
        public boolean lift(UUID id, Instant liftedAt, String liftedBy) {
            return active().stream().anyMatch(h -> h.id().equals(id)) && lifted.add(id);
        }
    };
    private final TenantId ownEntity = TenantId.generate();
    private final TenantId noSuchEntity = TenantId.generate();
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final DeliveryHoldController controller;

    DeliveryHoldControllerTest() {
        RequestContextResolver context = mock(RequestContextResolver.class);
        when(context.resolvePrincipal(request)).thenReturn(AuthenticatedPrincipal.of(ActorId.generate(), ownEntity,
                "ops-person", Set.of("PLATFORM_OPERATIONS_ADMIN")));
        when(context.resolveCorrelationId(request)).thenReturn(CorrelationId.generate());
        controller = new DeliveryHoldController(context, new DeliveryHoldService(store,
                (t, p, key) -> Optional.empty(), new AuditService(audits::add), Clock.systemUTC())
                .entityCheck(entity -> !entity.equals(noSuchEntity)));
    }

    @Test
    void anEntityHoldIsSetListedAndLiftedOnce() {
        TenantId held = TenantId.generate();
        var set = controller.set(new DeliveryHoldController.SetRequest("ENTITY", held.value().toString(), null, null,
                null), request).getBody();
        assertEquals("ENTITY", set.scope());
        assertEquals(held.value().toString(), set.entityId());
        assertEquals("ops-person", set.setBy());

        var listed = controller.active();
        assertTrue(listed.getHeaders().getCacheControl().contains("no-store"));
        assertEquals(List.of(set.id()), listed.getBody().stream().map(DeliveryHoldController.HoldView::id).toList());

        assertTrue(controller.lift(set.id(), request).getBody().lifted());
        assertFalse(controller.lift(set.id(), request).getBody().lifted(), "a lifted hold can't be lifted again");
        assertTrue(controller.active().getBody().isEmpty());
        assertEquals(List.of(AuditAction.DELIVERY_HOLD_SET, AuditAction.DELIVERY_HOLD_LIFTED),
                audits.stream().map(AuditRecord::action).toList());
    }

    @Test
    void anAllHoldNeedsNoEntity() {
        var set = controller.set(new DeliveryHoldController.SetRequest("ALL", null, null, null, null), request).getBody();
        assertEquals("ALL", set.scope());
        assertNull(set.entityId());
    }

    @Test
    void unclearRequestsAreRefusedAndSetNothing() {
        for (var wrong : Arrays.asList(null,
                new DeliveryHoldController.SetRequest(null, null, null, null, null),
                new DeliveryHoldController.SetRequest("EVERYTHING", null, null, null, null),
                new DeliveryHoldController.SetRequest("ENTITY", "not-an-id", null, null, null),
                new DeliveryHoldController.SetRequest("ENTITY", null, null, null, null),
                new DeliveryHoldController.SetRequest("ENTITY", noSuchEntity.value().toString(), null, null, null),
                new DeliveryHoldController.SetRequest("ENGINE", null, "clerk", null, null))) {
            assertThrows(ValidationException.class, () -> controller.set(wrong, request), String.valueOf(wrong));
        }
        assertThrows(ValidationException.class, () -> controller.lift("not-an-id", request));
        assertTrue(holds.isEmpty());
        assertTrue(audits.isEmpty());
    }

    @Test
    void everyEndpointNeedsPlatformOperations() {
        for (String method : List.of("active", "set", "lift")) {
            var found = Arrays.stream(DeliveryHoldController.class.getMethods())
                    .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
            assertEquals(List.of(UserCapability.PLATFORM_OPERATIONS),
                    List.of(found.getAnnotation(RequireCapability.class).value()), method);
        }
    }
}
