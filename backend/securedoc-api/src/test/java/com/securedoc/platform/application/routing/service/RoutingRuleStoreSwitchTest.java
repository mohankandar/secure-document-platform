package com.securedoc.platform.application.routing.service;

import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.RoutingRuleRepository;
import com.securedoc.platform.application.routing.model.RoutingRuleInput;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.integration.*;
import com.securedoc.platform.domain.routing.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Task 0312 (R13): "Also send to the document store" is off for a new rule unless set, an edit that does not send it
 * keeps it, and the audit says whether it is on.
 */
class RoutingRuleStoreSwitchTest {
    private final TenantId tenant = TenantId.generate();
    private final IntegrationConnection connection = IntegrationConnection.create(tenant, "Archive", null,
            IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
            IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
            "https://example.test/derived", null, null, 3, 0, 24, 10, 10_000_000L, 100,
            IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now());
    private RoutingRuleRepository rules;
    private AuditService audit;
    private RoutingRuleService service;

    @BeforeEach
    void setUp() {
        rules = mock(RoutingRuleRepository.class);
        audit = mock(AuditService.class);
        IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
        when(connections.findByTenantIdAndId(tenant, connection.id())).thenReturn(Optional.of(connection));
        service = new RoutingRuleService(rules, connections, audit);
    }

    private RoutingRuleInput input(Boolean alsoToStore) {
        return new RoutingRuleInput("ATL", RoutingMarkerType.BARCODE, "TC-1", RoutingScanRegion.BOTH, connection.id(),
                true, null, alsoToStore);
    }

    private String auditDetail(AuditAction action) {
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(audit).recordSuccess(eq(tenant), any(), eq(action), eq("RoutingRule"), anyString(), any(),
                detail.capture());
        return detail.getValue();
    }

    @Test
    void aNewRuleIsOffUnlessTheSwitchIsSent() {
        assertFalse(service.create(tenant, ActorId.generate(), CorrelationId.generate(), input(null)).alsoToDocumentStore());
        RoutingRule on = service.create(tenant, ActorId.generate(), CorrelationId.generate(), input(true));
        assertTrue(on.alsoToDocumentStore());
    }

    @Test
    void theOldInputShapeLeavesTheSwitchOff() {
        RoutingRule rule = service.create(tenant, ActorId.generate(), CorrelationId.generate(),
                new RoutingRuleInput("ATL", RoutingMarkerType.BARCODE, "TC-1", RoutingScanRegion.BOTH, connection.id(), true));
        assertFalse(rule.alsoToDocumentStore());
        assertTrue(auditDetail(AuditAction.ROUTING_RULE_CREATED).endsWith(",alsoToDocumentStore=false"));
    }

    @Test
    void anEditWithoutTheSwitchKeepsItAndAnEditWithItChangesIt() {
        RoutingRule stored = RoutingRule.create(tenant, "ATL", RoutingMarkerType.BARCODE, "TC-1", RoutingScanRegion.BOTH,
                connection.id(), true, RuleScope.LIVE_ONLY, Instant.now()).alsoToDocumentStore(true);
        when(rules.findByTenantIdAndId(tenant, stored.id())).thenReturn(Optional.of(stored));

        assertTrue(service.update(tenant, stored.id(), ActorId.generate(), CorrelationId.generate(), input(null))
                .alsoToDocumentStore());
        assertFalse(service.update(tenant, stored.id(), ActorId.generate(), CorrelationId.generate(), input(false))
                .alsoToDocumentStore());
    }

    @Test
    void theAuditSaysWhetherTheSwitchIsOn() {
        service.create(tenant, ActorId.generate(), CorrelationId.generate(), input(true));
        String detail = auditDetail(AuditAction.ROUTING_RULE_CREATED);
        assertTrue(detail.endsWith(",alsoToDocumentStore=true"), detail);
        assertFalse(detail.contains("TC-1"), "no marker value in the audit");
    }
}
