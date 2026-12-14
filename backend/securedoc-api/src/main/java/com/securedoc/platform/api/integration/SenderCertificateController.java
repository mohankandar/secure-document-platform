package com.securedoc.platform.api.integration;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.integration.SenderCertificateService;
import com.securedoc.platform.application.port.out.SenderCertificateStore;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Task 0309b part 2: the sender certificates a receiving connection accepts, and its "Require the sender's certificate"
 * switch. IT pastes the sender's public certificate; the answers hold only fingerprints and dates.
 */
@RestController
@RequestMapping("/api/v1/integrations/{connectionId}/sender-certificates")
public class SenderCertificateController {

    /** The sender's certificate as PEM text; {@code switchAt} only for a next one. */
    public record AddRequest(String pem, Instant switchAt) {
    }

    public record ScheduleRequest(Instant at) {
    }

    public record RequireRequest(Boolean required) {
    }

    private final SenderCertificateService service;
    private final RequestContextResolver context;

    public SenderCertificateController(SenderCertificateService service, RequestContextResolver context) {
        this.service = service;
        this.context = context;
    }

    @GetMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<SenderCertificateService.Certificates> list(@PathVariable String connectionId,
                                                                      HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.list(p.tenantId(), id(connectionId)));
    }

    @PutMapping("/required")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<SenderCertificateService.Certificates> required(@PathVariable String connectionId,
                                                                          @RequestBody RequireRequest body,
                                                                          HttpServletRequest request) {
        if (body == null || body.required() == null) throw new ValidationException(LvErrorCode.CFG_003, "Say whether it is required");
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.setRequired(p.tenantId(), id(connectionId), body.required(), p.actorId(),
                context.resolveCorrelationId(request)));
    }

    @PostMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<SenderCertificateStore.View> add(@PathVariable String connectionId,
                                                           @RequestBody AddRequest body, HttpServletRequest request) {
        if (body == null) throw new ValidationException(LvErrorCode.CFG_003, "Paste the sender's certificate (PEM)");
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.add(p.tenantId(), id(connectionId), body.pem(), body.switchAt(), p.actorId(),
                context.resolveCorrelationId(request)));
    }

    @PostMapping("/switch")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<SenderCertificateStore.View> switchNow(@PathVariable String connectionId,
                                                                 HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.switchNow(p.tenantId(), id(connectionId), p.actorId(),
                context.resolveCorrelationId(request)));
    }

    @PostMapping("/schedule")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<SenderCertificateStore.View> schedule(@PathVariable String connectionId,
                                                                @RequestBody ScheduleRequest body,
                                                                HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.scheduleSwitch(p.tenantId(), id(connectionId), body == null ? null : body.at(),
                p.actorId(), context.resolveCorrelationId(request)));
    }

    @PostMapping("/discard-next")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<SenderCertificateStore.View> discardNext(@PathVariable String connectionId,
                                                                   HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.discardNext(p.tenantId(), id(connectionId), p.actorId(),
                context.resolveCorrelationId(request)));
    }

    private static IntegrationConnectionId id(String raw) {
        try {
            return IntegrationConnectionId.fromString(raw);
        } catch (RuntimeException e) {
            throw new ValidationException(LvErrorCode.CFG_003, "Invalid integration connection id");
        }
    }
}
