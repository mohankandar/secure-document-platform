package com.securedoc.platform.application.lifecycle.service;

import com.securedoc.platform.application.port.out.DeliveryLeftoverPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Every folder delivery's clean-up runs (the case's own, the splits'); an entity gets one audit record with the sum. */
class DeliveryLeftoverServiceTest {

    @Test
    void everyCleanUpRunsAndAnEntityGetsOneRecordWithTheSum() {
        TenantId a = TenantId.generate();
        TenantId b = TenantId.generate();
        DeliveryLeftoverPort caseFolder = (quiet, limit) -> Map.of(a, 2, b, 0);
        DeliveryLeftoverPort splitFolders = (quiet, limit) -> Map.of(a, 1);
        AuditService audit = mock(AuditService.class);

        int removed = new DeliveryLeftoverService(List.of(caseFolder, splitFolders), audit, Duration.ofMinutes(2))
                .run(ActorId.of(new UUID(0, 0)), CorrelationId.generate());

        assertEquals(3, removed);
        verify(audit, times(1)).recordSuccess(eq(a), any(), eq(AuditAction.DELIVERY_LEFTOVERS_CLEANED), eq("Tenant"),
                eq(a.toString()), any(), eq("Folder delivery leftovers removed: deliveries=3"));
        verify(audit, times(0)).recordSuccess(eq(b), any(), any(AuditAction.class), anyString(), anyString(),
                any(CorrelationId.class), anyString());
    }

    @Test
    void noCleanUpDoesNothing() {
        AuditService audit = mock(AuditService.class);
        assertEquals(0, new DeliveryLeftoverService(List.of(), audit, Duration.ofMinutes(2))
                .run(ActorId.of(new UUID(0, 0)), CorrelationId.generate()));
    }
}
