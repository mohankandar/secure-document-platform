package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.ProductAuthorizationPolicy;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.AccessDeniedException;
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
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Delivery holds: LexaVault's Platform operations hold all cases, an entity's or an engine's; a customer's IT admin
 * holds the entity it is signed in to. While a hold covers a case nothing of it is delivered and its approver can't
 * release it ({@link DeliveryHoldService}). Only the role that set a hold lifts it. Every set and lift carries a fixed
 * reason code and is audited by the service. Codes and ids only.
 */
@RestController
@RequestMapping("/api/v1/platform/delivery-holds")
public class DeliveryHoldController {

    private final RequestContextResolver context;
    private final DeliveryHoldService holds;
    private final ProductAuthorizationPolicy policy;

    public DeliveryHoldController(RequestContextResolver context, DeliveryHoldService holds,
                                  ProductAuthorizationPolicy policy) {
        this.context = context;
        this.holds = holds;
        this.policy = policy;
    }

    /**
     * @param scope  ALL, ENTITY or ENGINE; {@code entityId} for ENTITY; {@code engineKey} and {@code engineValue} for
     *               ENGINE. An IT admin sets ENTITY on its own entity only.
     * @param reason a {@link DeliveryHold.Reason} code
     */
    public record SetRequest(String scope, String entityId, String engineKey, String engineValue, String investigationId,
                             String reason) {
    }

    /** @param reason a {@link DeliveryHold.Reason} code */
    public record LiftRequest(String reason) {
    }

    public record HoldView(String id, String scope, String entityId, String engineKey, String engineValue,
                           String investigationId, Instant setAt, String setBy, String setRole, String reason) {
        static HoldView of(DeliveryHold h) {
            return new HoldView(h.id().toString(), h.scope().name(),
                    h.tenantId() == null ? null : h.tenantId().value().toString(), h.engineKey(), h.engineValue(),
                    h.investigation() == null ? null : h.investigation().toString(), h.setAt(), h.setBy(),
                    h.setter().name(), h.reason().name());
        }

        /**
         * What a customer's IT admin sees: a hold Platform operations set names the vendor, not our person, and its
         * investigation stays ours; the reason code and the time say why and since when.
         */
        static HoldView forCustomer(DeliveryHold h) {
            HoldView full = of(h);
            if (h.setter() != DeliveryHold.Setter.PLATFORM_OPERATIONS) return full;
            return new HoldView(full.id(), full.scope(), full.entityId(), full.engineKey(), full.engineValue(), null,
                    full.setAt(), VENDOR, full.setRole(), full.reason());
        }
    }

    /** The setter's name a customer sees on a hold Platform operations set. */
    static final String VENDOR = "Platform operations (vendor)";

    public record Lifted(boolean lifted) {
    }

    /**
     * Platform operations see every hold in force; an IT admin only those on the entity it is signed in to, with a
     * Platform operations hold shown as the vendor's (no person's name, no investigation id).
     */
    @GetMapping
    @RequireCapability({UserCapability.PLATFORM_OPERATIONS, UserCapability.TECHNICAL_HOLD_MANAGE})
    public ResponseEntity<List<HoldView>> active(HttpServletRequest request) {
        var principal = context.resolvePrincipal(request);
        List<HoldView> seen = roles(principal).contains(DeliveryHold.Setter.PLATFORM_OPERATIONS)
                ? holds.active().stream().map(HoldView::of).toList()
                : holds.activeOn(principal.tenantId()).stream().map(HoldView::forCustomer).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(seen);
    }

    @PostMapping
    @RequireCapability({UserCapability.PLATFORM_OPERATIONS, UserCapability.TECHNICAL_HOLD_MANAGE})
    public ResponseEntity<HoldView> set(@RequestBody(required = false) SetRequest body, HttpServletRequest request) {
        if (body == null || body.scope() == null) throw invalid("A delivery hold needs its scope: ALL, ENTITY or ENGINE");
        DeliveryHold.Scope scope;
        try {
            scope = DeliveryHold.Scope.valueOf(body.scope());
        } catch (IllegalArgumentException unknown) {
            throw invalid("A delivery hold's scope is ALL, ENTITY or ENGINE");
        }
        DeliveryHold.Reason reason = reason(body.reason());
        var principal = context.resolvePrincipal(request);
        // Someone in both roles sets as Platform operations, the wider one.
        DeliveryHold.Setter setter = roles(principal).contains(DeliveryHold.Setter.PLATFORM_OPERATIONS)
                ? DeliveryHold.Setter.PLATFORM_OPERATIONS : DeliveryHold.Setter.IT_ADMIN;
        try {
            DeliveryHold hold = holds.set(scope, body.entityId() == null ? null : TenantId.of(uuid(body.entityId())),
                    body.engineKey(), body.engineValue(),
                    body.investigationId() == null ? null : uuid(body.investigationId()), setter, reason,
                    principal.tenantId(), principal.actorId(), principal.username(), context.resolveCorrelationId(request));
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(HoldView.of(hold));
        } catch (DeliveryHoldService.NotAllowed refused) {
            throw new AccessDeniedException(refused.getMessage());
        } catch (IllegalArgumentException wrong) {
            throw invalid(wrong.getMessage());
        }
    }

    @PostMapping("/{holdId}/lift")
    @RequireCapability({UserCapability.PLATFORM_OPERATIONS, UserCapability.TECHNICAL_HOLD_MANAGE})
    public ResponseEntity<Lifted> lift(@PathVariable String holdId, @RequestBody(required = false) LiftRequest body,
                                       HttpServletRequest request) {
        DeliveryHold.Reason reason = reason(body == null ? null : body.reason());
        var principal = context.resolvePrincipal(request);
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Lifted(holds.lift(uuid(holdId),
                    roles(principal), reason, principal.tenantId(), principal.actorId(), principal.username(),
                    context.resolveCorrelationId(request))));
        } catch (DeliveryHoldService.NotAllowed refused) {
            throw new AccessDeniedException(refused.getMessage());
        }
    }

    /** The hold roles the signed-in person has in the entity it is signed in to. */
    private Set<DeliveryHold.Setter> roles(AuthenticatedPrincipal principal) {
        Set<DeliveryHold.Setter> roles = EnumSet.noneOf(DeliveryHold.Setter.class);
        if (policy.has(principal, UserCapability.PLATFORM_OPERATIONS)) roles.add(DeliveryHold.Setter.PLATFORM_OPERATIONS);
        if (policy.has(principal, UserCapability.TECHNICAL_HOLD_MANAGE)) roles.add(DeliveryHold.Setter.IT_ADMIN);
        return roles;
    }

    private static DeliveryHold.Reason reason(String code) {
        if (code == null) throw invalid("A delivery hold is set and lifted with a reason: " + reasonCodes());
        try {
            return DeliveryHold.Reason.valueOf(code);
        } catch (IllegalArgumentException unknown) {
            throw invalid("A delivery hold's reason is one of " + reasonCodes());
        }
    }

    private static String reasonCodes() {
        return java.util.Arrays.toString(DeliveryHold.Reason.values());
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
