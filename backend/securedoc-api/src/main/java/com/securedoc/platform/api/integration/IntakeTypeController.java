package com.securedoc.platform.api.integration;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.intake.type.SourceIntakeTypeService;
import com.securedoc.platform.application.intake.type.SourceIntakeTypeService.SourceType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Task 0307 (R12): Admin, Integrations: each intake source is Live or Migration. Admin only; changes audited. */
@RestController
@RequestMapping("/api/v1/integrations/intake-types")
public class IntakeTypeController {
    private final SourceIntakeTypeService service;
    private final RequestContextResolver context;

    public IntakeTypeController(SourceIntakeTypeService service, RequestContextResolver context) {
        this.service = service;
        this.context = context;
    }

    @GetMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public List<SourceTypeResponse> list(HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return service.list(p.tenantId()).stream().map(SourceTypeResponse::of).toList();
    }

    @PutMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public SourceTypeResponse set(@RequestBody SetRequest body, HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return SourceTypeResponse.of(service.set(p.tenantId(), p.actorId(), context.resolveCorrelationId(request),
                body == null ? null : body.sourceKey(), body == null ? null : body.intakeType()));
    }

    public record SetRequest(String sourceKey, String intakeType) { }

    public record SourceTypeResponse(String sourceKey, String name, String kind, String intakeType) {
        static SourceTypeResponse of(SourceType s) {
            return new SourceTypeResponse(s.sourceKey(), s.name(), s.kind(), s.intakeType().name());
        }
    }
}
