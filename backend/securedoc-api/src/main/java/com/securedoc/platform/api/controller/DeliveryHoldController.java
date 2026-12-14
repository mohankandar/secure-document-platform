package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHold;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHoldService;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Task 0361 part 2 (leak playbook GAP 1a/1b): LexaVault's Platform Operations set, list and lift delivery holds. While a
 * hold covers a case nothing of it is delivered and its approver can't release it ({@link DeliveryHoldService}). Every
 * change is audited by the service. Codes and ids only.
 */
@RestController
@RequestMapping("/api/v1/platform/delivery-holds")
public class DeliveryHoldController {

    private final RequestContextResolver context;
    private final DeliveryHoldService holds;

    public DeliveryHoldController(RequestContextResolver context, DeliveryHoldService holds) {
        this.context = context;
        this.holds = holds;
    }

    /** @param scope ALL, ENTITY or ENGINE; {@code entityId} for ENTITY; {@code engineKey} and {@code engineValue} for ENGINE */
    public record SetRequest(String scope, String entityId, String engineKey, String engineValue, String investigationId) {
    }

    public record HoldView(String id, String scope, String entityId, String engineKey, String engineValue,
                           String investigationId, Instant setAt, String setBy) {
        static HoldView of(DeliveryHold h) {
            return new HoldView(h.id().toString(), h.scope().name(),
                    h.tenantId() == null ? null : h.tenantId().value().toString(), h.engineKey(), h.engineValue(),
                    h.investigation() == null ? null : h.investigation().toString(), h.setAt(), h.setBy());
        }
    }

    public record Lifted(boolean lifted) {
    }

    @GetMapping
    @RequireCapability(UserCapability.PLATFORM_OPERATIONS)
    public ResponseEntity<List<HoldView>> active() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(holds.active().stream().map(HoldView::of).toList());
    }

    @PostMapping
    @RequireCapability(UserCapability.PLATFORM_OPERATIONS)
    public ResponseEntity<HoldView> set(@RequestBody(required = false) SetRequest body, HttpServletRequest request) {
        if (body == null || body.scope() == null) throw invalid("A delivery hold needs its scope: ALL, ENTITY or ENGINE");
        DeliveryHold.Scope scope;
        try {
            scope = DeliveryHold.Scope.valueOf(body.scope());
        } catch (IllegalArgumentException unknown) {
            throw invalid("A delivery hold's scope is ALL, ENTITY or ENGINE");
        }
        var principal = context.resolvePrincipal(request);
        try {
            DeliveryHold hold = holds.set(scope, body.entityId() == null ? null : TenantId.of(uuid(body.entityId())),
                    body.engineKey(), body.engineValue(),
                    body.investigationId() == null ? null : uuid(body.investigationId()),
                    principal.tenantId(), principal.actorId(), principal.username(), context.resolveCorrelationId(request));
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(HoldView.of(hold));
        } catch (IllegalArgumentException wrong) {
            throw invalid(wrong.getMessage());
        }
    }

    @PostMapping("/{holdId}/lift")
    @RequireCapability(UserCapability.PLATFORM_OPERATIONS)
    public ResponseEntity<Lifted> lift(@PathVariable String holdId, HttpServletRequest request) {
        var principal = context.resolvePrincipal(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Lifted(holds.lift(uuid(holdId),
                principal.tenantId(), principal.actorId(), principal.username(), context.resolveCorrelationId(request))));
    }

    private static UUID uuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException notAnId) {
            throw invalid("Not an id: an entity, investigation or hold id is a UUID");
        }
    }

    private static ValidationException invalid(String message) {
        return new ValidationException(LvErrorCode.CFG_001, message);
    }
}
