package com.securedoc.platform.api.integration;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.integration.ClientCertificateService;
import com.securedoc.platform.application.port.out.ClientCertificatePort;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Task 0309: a connection's client certificates (mutual TLS). IT names the keystore it placed in the secret folder and
 * the secret holding its password; the answers hold public values only (subject, issuer, serial, SHA-256 fingerprint,
 * validity) and the references as IT wrote them, never a certificate, a key or a password.
 */
@RestController
@RequestMapping("/api/v1/integrations/{connectionId}/client-certificates")
public class ClientCertificateController {

    /** Adds the keystore as the current certificate (none yet) or the next one; {@code switchAt} only for a next one. */
    public record AddRequest(String keystoreReference, String passwordReference, String alias, Instant switchAt) {
    }

    public record ScheduleRequest(Instant at) {
    }

    private final ClientCertificateService service;
    private final RequestContextResolver context;

    public ClientCertificateController(ClientCertificateService service, RequestContextResolver context) {
        this.service = service;
        this.context = context;
    }

    @GetMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ClientCertificateService.Certificates> list(@PathVariable String connectionId,
                                                                      HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.list(p.tenantId(), id(connectionId)));
    }

    @PostMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ClientCertificatePort.View> add(@PathVariable String connectionId,
                                                          @RequestBody AddRequest body, HttpServletRequest request) {
        if (body == null) throw new ValidationException(LvErrorCode.CFG_003, "Name the keystore and its password's secret");
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.add(p.tenantId(), id(connectionId), body.keystoreReference(),
                body.passwordReference(), body.alias(), body.switchAt(), p.actorId(), context.resolveCorrelationId(request)));
    }

    @PostMapping("/switch")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ClientCertificatePort.View> switchNow(@PathVariable String connectionId,
                                                                HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.switchNow(p.tenantId(), id(connectionId), p.actorId(),
                context.resolveCorrelationId(request)));
    }

    @PostMapping("/schedule")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ClientCertificatePort.View> schedule(@PathVariable String connectionId,
                                                               @RequestBody ScheduleRequest body,
                                                               HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.scheduleSwitch(p.tenantId(), id(connectionId), body == null ? null : body.at(),
                p.actorId(), context.resolveCorrelationId(request)));
    }

    @PostMapping("/discard-next")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ClientCertificatePort.View> discardNext(@PathVariable String connectionId,
                                                                  HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.discardNext(p.tenantId(), id(connectionId), p.actorId(),
                context.resolveCorrelationId(request)));
    }

    /** A real secure connection to the address presenting the NEXT certificate; the answer: works, or an LV code. */
    @PostMapping("/test-next")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ClientCertificateService.TestResult> testNext(@PathVariable String connectionId,
                                                                        HttpServletRequest request) {
        var p = context.resolvePrincipal(request);
        return ResponseEntity.ok(service.testNext(p.tenantId(), id(connectionId), p.actorId(),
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
