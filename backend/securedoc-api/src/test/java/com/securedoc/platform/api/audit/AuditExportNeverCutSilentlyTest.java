package com.securedoc.platform.api.audit;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.controller.AuditController;
import com.securedoc.platform.application.audit.query.AuditRecordFilter;
import com.securedoc.platform.application.audit.query.AuditRecordSummary;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.in.ListAuditRecordsQuery;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * P1-B audit sweep, must 5: the audit export used to stop at 5,000 rows (the newest) with no mark in the file, so an
 * auditor could receive part of a period believing it whole. Now a selection over the cap is refused with a message
 * that says how to get it all, and nothing is exported or recorded as exported.
 */
class AuditExportNeverCutSilentlyTest {

    @Test
    void aSelectionOverTheCapIsRefusedWithAClearMessage() {
        ListAuditRecordsQuery query = mock(ListAuditRecordsQuery.class);
        when(query.execute(any())).thenAnswer(call -> rows(((AuditRecordFilter) call.getArgument(0)).limit()));
        AuditService audit = mock(AuditService.class);

        ValidationException refused = assertThrows(ValidationException.class, () -> controller(query, audit)
                .exportAuditRecords("csv", null, null, null, null, null, null, null, null, null, false,
                        mock(HttpServletRequest.class)));

        assertTrue(refused.getMessage().contains("at most 5,000 records"), refused.getMessage());
        assertTrue(refused.getMessage().contains("shorter period"), refused.getMessage());
        verifyNoInteractions(audit);
    }

    @Test
    void exactlyTheCapIsExportedWhole() {
        ListAuditRecordsQuery query = mock(ListAuditRecordsQuery.class);
        when(query.execute(any())).thenReturn(rows(5000));

        String csv = (String) controller(query, mock(AuditService.class)).exportAuditRecords("csv", null, null, null,
                null, null, null, null, null, null, false, mock(HttpServletRequest.class)).getBody();

        assertEquals(5001, csv.split("\r\n").length, "header and 5,000 rows");
        ArgumentCaptor<AuditRecordFilter> asked = ArgumentCaptor.forClass(AuditRecordFilter.class);
        verify(query).execute(asked.capture());
        assertEquals(5001, asked.getValue().limit(), "one row past the cap is asked for, to see a cut");
    }

    private static List<AuditRecordSummary> rows(int n) {
        List<AuditRecordSummary> rows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            rows.add(new AuditRecordSummary(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                    "PACKAGE_APPROVED", "DocumentPackage", UUID.randomUUID().toString(), "SUCCESS",
                    UUID.randomUUID().toString(), "detail", Instant.parse("2026-11-01T10:00:00Z"), "Reviewer", null));
        }
        return rows;
    }

    private static AuditController controller(ListAuditRecordsQuery query, AuditService audit) {
        RequestContextResolver resolver = mock(RequestContextResolver.class);
        when(resolver.resolvePrincipal(any())).thenReturn(AuthenticatedPrincipal.of(ActorId.generate(),
                TenantId.generate(), "audit-admin", Set.of("TENANT_IT_ADMIN")));
        when(resolver.resolveCorrelationId(any())).thenReturn(CorrelationId.generate());
        return new AuditController(query, resolver, audit);
    }
}
