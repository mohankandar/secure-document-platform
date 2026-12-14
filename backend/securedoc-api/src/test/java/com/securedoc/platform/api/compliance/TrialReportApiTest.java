package com.securedoc.platform.api.compliance;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.controller.ComplianceReportController;
import com.securedoc.platform.api.controller.TrialReportController;
import com.securedoc.platform.api.controller.TrialReportController.CreateTrialReportRequest;
import com.securedoc.platform.api.security.ProductAuthorizationPolicy;
import com.securedoc.platform.api.security.ProductRole;
import com.securedoc.platform.application.audit.RequestActorDisplayName;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.port.out.EntityTimeZonePort;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.application.port.out.TrialReportReadPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.trial.TrialReportService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditOutcome;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.tenant.Tenant;
import com.securedoc.platform.infrastructure.compliance.PdfBoxTrialReportAdapter;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Task 0303 at the API boundary: who may make the trial report, the response, and the entity it reads. */
class TrialReportApiTest {

    private static final Instant START = Instant.parse("2026-12-09T10:00:00Z");
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-09T11:00:00Z"), ZoneOffset.UTC);

    private final Tenant entity = Tenant.create("Trial entity", "trial-entity");
    private final List<AuditRecord> audits = new CopyOnWriteArrayList<>();
    private final List<UUID> askedFor = new ArrayList<>();

    private TrialReportReadPort reads() {
        return new TrialReportReadPort() {
            public List<CaseRow> cases(UUID t, Instant from, Instant to) {
                askedFor.add(t);
                return List.of(new CaseRow(UUID.randomUUID(), "COMPLETED", 2, 6, 1, false, null, 0, START,
                        START.plusSeconds(600)));
            }
            public List<RefusedDrop> refusedDrops(UUID t, Instant from, Instant to) { return List.of(); }
            public int dropsWithSeveralCases(UUID t, Instant from, Instant to) { return 0; }
            public List<DocumentRow> documents(UUID t, Collection<UUID> ids) { return List.of(); }
            public List<FindingRow> findings(UUID t, Collection<UUID> ids) { return List.of(); }
            public List<CheckRow> checks(UUID t, Collection<UUID> ids) { return List.of(); }
            public int stageJobsDoneTwice(UUID t, Collection<UUID> ids) { return 0; }
        };
    }

    private TrialReportController controller(AuthenticatedPrincipal principal) {
        RequestContextResolver resolver = mock(RequestContextResolver.class);
        when(resolver.resolvePrincipal(any())).thenReturn(principal);
        when(resolver.resolveCorrelationId(any())).thenReturn(CorrelationId.generate());
        TenantRepository tenants = new TenantRepository() {
            public Optional<Tenant> findById(TenantId id) { return id.equals(entity.id()) ? Optional.of(entity) : Optional.empty(); }
            public Optional<Tenant> findBySlug(String slug) { return Optional.empty(); }
            public List<Tenant> findAll() { return List.of(entity); }
            public void save(Tenant t) { }
        };
        AuditService audit = new AuditService(audits::add, new RequestActorDisplayName());
        return new TrialReportController(new TrialReportService(reads(), new PdfBoxTrialReportAdapter(), tenants, audit,
                EntityTimeZonePort.NONE, NOW), resolver, new ProductAuthorizationPolicy(), audit);
    }

    private AuthenticatedPrincipal as(ProductRole role) {
        return AuthenticatedPrincipal.of(ActorId.generate(), entity.id(), role.name().toLowerCase() + "@example.test",
                Set.of(role.name()));
    }

    private static CreateTrialReportRequest body() {
        return new CreateTrialReportRequest(START, null, "UTC", 20_000, "8 cores, 32 GB");
    }

    @Test
    void theBusinessAndItAdministratorsMayMakeItEveryOtherRoleIsRefusedAndRecorded() {
        for (ProductRole role : ProductRole.values()) {
            boolean allowed = role == ProductRole.TENANT_IT_ADMIN || role == ProductRole.BUSINESS_ADMIN;
            AuthenticatedPrincipal who = as(role);
            int before = audits.size();
            if (allowed) {
                ResponseEntity<byte[]> response = controller(who).create(body(), mock(HttpServletRequest.class));
                assertEquals(200, response.getStatusCode().value(), role.name());
                assertEquals(MediaType.APPLICATION_PDF, response.getHeaders().getContentType());
                assertEquals("attachment; filename=\"trial-report-trial-entity-2026-12-09.pdf\"",
                        response.getHeaders().getFirst("Content-Disposition"));
                assertEquals(64, response.getHeaders().getFirst(ComplianceReportController.FILE_SHA256_HEADER).length());
                assertTrue(new String(response.getBody(), 0, 5).startsWith("%PDF"));
                AuditRecord made = audits.get(audits.size() - 1);
                assertEquals(AuditAction.TRIAL_REPORT_CREATED, made.action());
                assertEquals(AuditOutcome.SUCCESS, made.outcome());
            } else {
                assertThrows(AccessDeniedException.class,
                        () -> controller(who).create(body(), mock(HttpServletRequest.class)), role.name());
                assertEquals(before + 1, audits.size(), "the refusal is recorded");
                AuditRecord refused = audits.get(audits.size() - 1);
                assertEquals(AuditAction.TRIAL_REPORT_CREATED, refused.action());
                assertEquals(AuditOutcome.DENIED, refused.outcome());
                assertEquals("code=LV-AUT-006, detail=ACCESS_DENIED, refused=ROLE", refused.detail());
            }
        }
        assertTrue(askedFor.stream().allMatch(entity.id().value()::equals), "only the signed-in entity is read");
    }
}
