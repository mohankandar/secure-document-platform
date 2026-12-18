package com.securedoc.platform.application.lifecycle.service;

import com.securedoc.platform.application.port.out.AuditPort;
import com.securedoc.platform.application.port.out.DeliveryLeftoverPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditOutcome;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Every folder delivery's clean-up runs (the case's own, the splits'); an entity gets one audit record with the sum. */
class DeliveryLeftoverServiceTest {

    @Test
    void everyCleanUpRunsAndAnEntityGetsOneRecordWithTheSum() {
        TenantId a = TenantId.generate();
        TenantId b = TenantId.generate();
        DeliveryLeftoverPort caseFolder = (quiet, limit) -> Map.of(a, 2, b, 0);
        DeliveryLeftoverPort splitFolders = (quiet, limit) -> Map.of(a, 1);
        List<AuditRecord> records = new ArrayList<>();

        int removed = new DeliveryLeftoverService(List.of(caseFolder, splitFolders), new AuditService(records::add),
                Duration.ofMinutes(2)).run(ActorId.of(new UUID(0, 0)), CorrelationId.generate());

        assertEquals(3, removed);
        assertEquals(1, records.size(), "one record, for the entity with something removed");
        AuditRecord record = records.get(0);
        assertEquals(a, record.tenantId());
        assertEquals(AuditAction.DELIVERY_LEFTOVERS_CLEANED, record.action());
        assertEquals(AuditOutcome.SUCCESS, record.outcome());
        assertEquals("Tenant", record.resourceType());
        assertEquals(a.toString(), record.resourceId());
        assertEquals("Folder delivery leftovers removed: deliveries=3", record.detail());
    }

    @Test
    void noCleanUpDoesNothing() {
        List<AuditRecord> records = new ArrayList<>();
        AuditPort port = records::add;
        assertEquals(0, new DeliveryLeftoverService(List.of(), new AuditService(port), Duration.ofMinutes(2))
                .run(ActorId.of(new UUID(0, 0)), CorrelationId.generate()));
        assertEquals(List.of(), records);
    }
}
