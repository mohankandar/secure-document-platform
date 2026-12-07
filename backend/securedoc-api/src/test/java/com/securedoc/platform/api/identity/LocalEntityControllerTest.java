package com.securedoc.platform.api.identity;

import com.documentplatform.identity.EntityUuid;
import com.documentplatform.identity.store.EntityRecord;
import com.documentplatform.identity.store.EntityStatus;
import com.documentplatform.licensing.LicenceBuild;
import com.securedoc.install.TestBuild;
import com.securedoc.platform.api.security.SecurityMode;
import com.securedoc.platform.api.security.SecurityProperties;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.identity.EntitySlotStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Task 0272: the local test mode's entity picker exists only in LOCAL mode of a development build. */
class LocalEntityControllerTest {

    // Entity ids are derived from slot ids (platform-core refuses any other pairing).
    private static final UUID DEMO = EntityUuid.fromSlotId("ENT-1");
    private static final UUID SECOND = EntityUuid.fromSlotId("ENT-2");

    private final EntitySlotStore slots = mock(EntitySlotStore.class);

    private LocalEntityController controller(SecurityMode mode, LicenceBuild build) {
        SecurityProperties security = new SecurityProperties();
        security.setMode(mode);
        var beans = new StaticListableBeanFactory(Map.of("build", build));
        return new LocalEntityController(security, beans.getBeanProvider(LicenceBuild.class), slots, DEMO.toString());
    }

    private static EntityRecord slot(String id, UUID entity, EntityStatus status, String name) {
        return new EntityRecord(id, entity, "TEN-1", status, name, "admin", Instant.parse("2026-12-01T00:00:00Z"));
    }

    @Test
    void inLocalModeOfADevelopmentBuildItListsTheDemoCustomersActiveEntities() {
        when(slots.customerOf(TenantId.of(DEMO))).thenReturn(Optional.of("TEN-1"));
        when(slots.slots("TEN-1")).thenReturn(List.of(
                slot("ENT-1", DEMO, EntityStatus.ACTIVE, "Local Demo Tenant"),
                slot("ENT-2", SECOND, EntityStatus.ACTIVE, "Second entity"),
                slot("ENT-3", EntityUuid.fromSlotId("ENT-3"), EntityStatus.SUSPENDED, "Suspended"),
                slot("ENT-4", EntityUuid.fromSlotId("ENT-4"), EntityStatus.NOT_ACTIVATED, null)));

        var answer = controller(SecurityMode.LOCAL, TestBuild.development()).entities();

        assertEquals(200, answer.getStatusCode().value());
        assertEquals(List.of(new LocalEntityController.LocalEntity(DEMO.toString(), "Local Demo Tenant", true),
                new LocalEntityController.LocalEntity(SECOND.toString(), "Second entity", false)), answer.getBody());
        assertEquals("no-store", answer.getHeaders().getCacheControl());
    }

    @Test
    void withNoCustomerForTheDemoEntityTheListIsEmptyAndTheScreenKeepsTheDemoEntity() {
        when(slots.customerOf(TenantId.of(DEMO))).thenReturn(Optional.empty());
        var answer = controller(SecurityMode.LOCAL, TestBuild.development()).entities();
        assertEquals(200, answer.getStatusCode().value());
        assertEquals(List.of(), answer.getBody());
    }

    @Test
    void anywhereElseTheAddressDoesNotExist() {
        for (var c : List.of(controller(SecurityMode.OIDC, TestBuild.development()),
                controller(SecurityMode.LOCAL, TestBuild.production()),
                controller(SecurityMode.OIDC, TestBuild.production()))) {
            var answer = c.entities();
            assertEquals(404, answer.getStatusCode().value());
            assertNull(answer.getBody());
        }
        verify(slots, never()).customerOf(org.mockito.ArgumentMatchers.any());
    }
}
