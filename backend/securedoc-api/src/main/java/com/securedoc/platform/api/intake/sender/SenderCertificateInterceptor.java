package com.securedoc.platform.api.intake.sender;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.AccessDeniedAuditRecorder;
import com.securedoc.platform.api.security.CapabilityAuthorizationInterceptor;
import com.securedoc.platform.api.security.MachineRoutes;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.integration.PresentedCertificate;
import com.securedoc.platform.application.integration.SenderCertificateCheck;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Task 0309b: on the two sender paths, a connection that asks for the sender's certificate needs one it accepts, in
 * addition to the sign-in token (never instead of it). A refusal is LV-AUT-012 and is audited with the fingerprint only.
 */
public class SenderCertificateInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(SenderCertificateInterceptor.class);

    public static final List<String> PATHS = List.of("/api/v1/external-intakes", "/api/v1/external-intakes/**",
            "/api/v1/scanner-intakes", "/api/v1/scanner-intakes/**");

    private final SenderCertificateReader reader;
    private final SenderCertificateCheck check;
    private final RequestContextResolver contextResolver;
    private final IntegrationConnectionService connections;
    private final AuditService auditService;
    private final Clock clock;

    public SenderCertificateInterceptor(SenderCertificateReader reader, SenderCertificateCheck check,
                                        RequestContextResolver contextResolver, IntegrationConnectionService connections,
                                        AuditService auditService, Clock clock) {
        this.reader = reader;
        this.check = check;
        this.contextResolver = contextResolver;
        this.connections = connections;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equals(request.getMethod()) || !MachineRoutes.machine(request)) return true;
        Optional<PresentedCertificate> presented = reader.read(request);
        if (check.asksNobody()) return true;
        AuthenticatedPrincipal principal = contextResolver.resolveIntegrationPrincipal(request);
        IntegrationConnection connection = MachineRoutes.scanner(request)
                ? connections.resolveEnabledScannerSource(principal.tenantId(), principal.username())
                : connections.resolveEnabledPushSource(principal.tenantId(), principal.username());
        Optional<SenderCertificateCheck.Refusal> refusal = check.check(principal.tenantId(), connection.id(), presented,
                clock.instant());
        if (refusal.isEmpty()) return true;
        AccessDeniedException denied = new AccessDeniedException(LvErrorCode.AUT_012,
                "Sender certificate not accepted for this connection");
        audit(request, principal, connection, presented, refusal.get());
        throw denied;
    }

    private void audit(HttpServletRequest request, AuthenticatedPrincipal principal, IntegrationConnection connection,
                       Optional<PresentedCertificate> presented, SenderCertificateCheck.Refusal refusal) {
        AccessDeniedAuditRecorder.markRecorded(request);
        String detail = LvErrorCodes.auditDetail(LvErrorCode.AUT_012, "SENDER_CERTIFICATE_" + refusal.name(), null)
                + ", connection=" + connection.id().value()
                + ", fingerprint=" + presented.map(c -> "sha256:" + c.sha256()).orElse("none")
                + ", method=" + CapabilityAuthorizationInterceptor.method(request)
                + ", route=" + CapabilityAuthorizationInterceptor.routePattern(request)
                + ", reason=" + refusal.name().toLowerCase(Locale.ROOT);
        try {
            auditService.recordDenied(principal.tenantId(), principal.actorId(), AuditAction.AUTHORIZATION_FAILED,
                    "IntegrationConnection", connection.id().value().toString(),
                    contextResolver.resolveCorrelationId(request), detail);
        } catch (RuntimeException failure) {
            // The refusal stands whether or not it could be written down.
            log.warn("SENDER_CERTIFICATE_REFUSAL_NOT_RECORDED reason={}", failure.getClass().getSimpleName());
        }
    }
}
