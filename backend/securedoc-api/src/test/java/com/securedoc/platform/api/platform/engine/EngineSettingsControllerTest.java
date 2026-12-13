package com.securedoc.platform.api.platform.engine;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.settings.engine.EngineChoice;
import com.securedoc.platform.application.settings.engine.EngineProfile;
import com.securedoc.platform.application.settings.engine.EngineSettingsService;
import com.securedoc.platform.application.settings.engine.InstallEngineChoices;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Task 0351: who may see and change the engine settings, and the audit line for each choice a change moves. */
class EngineSettingsControllerTest {

    private static final class Memory implements EngineProfiles {
        final List<EngineProfile> rows = new ArrayList<>();

        public Optional<EngineProfile> current() {
            return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(rows.size() - 1));
        }

        public Optional<EngineProfile> byId(UUID id) {
            return rows.stream().filter(p -> p.id().equals(id)).findFirst();
        }

        public EngineProfile add(Map<EngineChoice, String> choices, String createdBy, UUID expectedCurrent) {
            if (!current().orElseThrow().id().equals(expectedCurrent)) throw new StaleProfile();
            rows.add(new EngineProfile(UUID.randomUUID(), choices, Instant.now(), createdBy));
            return current().orElseThrow();
        }

        public EngineProfile firstIfNone(Map<EngineChoice, String> choices) {
            if (rows.isEmpty()) rows.add(new EngineProfile(UUID.randomUUID(), choices, Instant.now(),
                    EngineProfile.FROM_INSTALL));
            return current().orElseThrow();
        }

        public void stampCase(TenantId tenantId, PackageId packageId) {
        }

        public Optional<EngineProfile> ofCase(TenantId tenantId, PackageId packageId) {
            return Optional.empty();
        }
    }

    private final Memory profiles = new Memory();
    private final RequestContextResolver resolver = mock(RequestContextResolver.class);
    private final AuditService audit = mock(AuditService.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final AuthenticatedPrincipal operator = AuthenticatedPrincipal.of(ActorId.generate(), TenantId.generate(),
            "operator", Set.of("PLATFORM_OPERATIONS_ADMIN"));
    private final EngineSettingsController controller = new EngineSettingsController(
            new EngineSettingsService(profiles, c -> c.isModel() ? Optional.of(List.of("m-1", "m-2")) : Optional.empty(),
                    () -> false), resolver, audit, EngineProofs.of("""
            {"format": 1, "proven": [{"choice": "text-ai-model", "value": "m-1", "date": "2026-12-12", "round": "r17"}]}
            """));

    {
        when(resolver.resolvePrincipal(request)).thenReturn(operator);
        when(resolver.resolveCorrelationId(request)).thenReturn(new CorrelationId(UUID.randomUUID()));
        profiles.firstIfNone(InstallEngineChoices.of(name -> name.equals("securedoc.ai.model") ? "m-1" : null));
    }

    @Test
    void seenWithTechnicalAdminViewChangedByPlatformOperationsOnly() throws Exception {
        assertEquals(List.of(UserCapability.TECHNICAL_ADMIN_VIEW), List.of(EngineSettingsController.class
                .getMethod("get").getAnnotation(RequireCapability.class).value()));
        assertEquals(List.of(UserCapability.PLATFORM_OPERATIONS), List.of(EngineSettingsController.class
                .getMethod("change", EngineSettingsController.Change.class, HttpServletRequest.class)
                .getAnnotation(RequireCapability.class).value()));
    }

    @Test
    void thePageNamesEveryChoiceInOrder() {
        var page = controller.get();
        assertEquals(profiles.rows.get(0).id().toString(), page.profileId());
        assertEquals(List.of("scan-reader", "sideways-reader", "picture-ai-model", "text-ai-model", "docling", "clerk",
                "manager-reread"), page.choices().stream().map(EngineSettingsController.Choice::name).toList());
        assertEquals("m-1", page.choices().get(3).value());
        assertEquals(EngineProfile.FROM_INSTALL, page.savedBy());
        assertEquals(new EngineSettingsController.LastProven("2026-12-12", "r17"), page.choices().get(3).lastProven());
        assertEquals(null, page.choices().get(5).lastProven(), "no proof line: not proven");
    }

    @Test
    void eachMovedChoiceIsAuditedWithItsOldAndNewValue() {
        String first = profiles.rows.get(0).id().toString();
        var page = controller.change(new EngineSettingsController.Change(first,
                Map.of("clerk", "on", "picture-ai-model", "m-2", "docling", "off")), request);
        String second = profiles.rows.get(1).id().toString();
        assertEquals(second, page.profileId());
        assertEquals(operator.actorId().toString(), page.savedBy());

        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(audit, times(2)).recordSuccess(eq(operator.tenantId()), eq(operator.actorId()),
                eq(AuditAction.ENGINE_SETTING_CHANGED), eq("PlatformAdmin"), eq("engine-settings"),
                any(CorrelationId.class), detail.capture());
        assertEquals(Set.of("choice=picture-ai-model from=none to=m-2 profile=" + second,
                "choice=clerk from=off to=on profile=" + second), Set.copyOf(detail.getAllValues()));
    }

    @Test
    void aRefusedChangeIsNotAudited() {
        String first = profiles.rows.get(0).id().toString();
        assertThrows(ValidationException.class, () -> controller.change(
                new EngineSettingsController.Change(first, Map.of("text-ai-model", "not-listed")), request));
        assertThrows(ValidationException.class, () -> controller.change(
                new EngineSettingsController.Change("not-an-id", Map.of("clerk", "on")), request));
        assertThrows(ValidationException.class, () -> controller.change(null, request));
        verify(audit, never()).recordSuccess(any(), any(), any(), anyString(), anyString(), any(CorrelationId.class),
                anyString());
        assertEquals(1, profiles.rows.size());
    }
}
