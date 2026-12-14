package com.securedoc.platform.api.intake.sender;

import com.documentplatform.integration.testkit.TestCertificates;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.AccessDeniedAuditRecorder;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.integration.SenderCertificateCheck;
import com.securedoc.platform.application.integration.SenderCertificates;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Task 0309b: the sender certificate on the two sender paths, in addition to the token. */
class SenderCertificateInterceptorTest {

    static final String PROXY = "10.0.0.5";

    @TempDir
    static Path dir;
    static TestCertificates.Credential accepted;
    static TestCertificates.Credential stranger;
    static TestCertificates.Credential expired;

    @BeforeAll
    static void certificates() throws Exception {
        accepted = TestCertificates.credential(dir, "sender-accepted", -1, 60);
        stranger = TestCertificates.credential(dir, "sender-stranger", -1, 60);
        expired = TestCertificates.credential(dir, "sender-expired", -20, 5);
    }

    final TenantId tenant = TenantId.generate();
    final IntegrationConnectionId pushId = IntegrationConnectionId.generate();
    final IntegrationConnectionId scannerId = IntegrationConnectionId.generate();
    final AuthenticatedPrincipal principal = new AuthenticatedPrincipal(ActorId.generate(), tenant, "sender-client", Set.of());
    final RequestContextResolver contextResolver = mock(RequestContextResolver.class);
    final IntegrationConnectionService connections = mock(IntegrationConnectionService.class);
    final AuditService audit = mock(AuditService.class);
    final SenderCertificateReader reader = new SenderCertificateReader(List.of(PROXY), "X-Client-Cert");
    final Clock clock = Clock.fixed(Instant.now(), ZoneOffset.UTC);
    Set<IntegrationConnectionId> asking = Set.of(pushId);
    Set<String> acceptedNow;

    @BeforeEach
    void wire() throws Exception {
        acceptedNow = Set.of(sha256(accepted));
        IntegrationConnection push = mock(IntegrationConnection.class);
        when(push.id()).thenReturn(pushId);
        IntegrationConnection scanner = mock(IntegrationConnection.class);
        when(scanner.id()).thenReturn(scannerId);
        when(contextResolver.resolveIntegrationPrincipal(any())).thenReturn(principal);
        when(connections.resolveEnabledPushSource(tenant, "sender-client")).thenReturn(push);
        when(connections.resolveEnabledScannerSource(tenant, "sender-client")).thenReturn(scanner);
    }

    SenderCertificateInterceptor interceptor(SenderCertificates certificates) {
        return new SenderCertificateInterceptor(reader, new SenderCertificateCheck(certificates), contextResolver,
                connections, audit, clock);
    }

    SenderCertificateInterceptor asking() {
        return interceptor((t, c, now) -> asking.contains(c) ? Optional.of(acceptedNow) : Optional.empty());
    }

    static String sha256(TestCertificates.Credential credential) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(credential.certificate().getEncoded()));
    }

    static MockHttpServletRequest request(String path, String address, TestCertificates.Credential certificate) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        request.setRemoteAddr(address);
        if (certificate != null) {
            request.addHeader("X-Client-Cert",
                    URLEncoder.encode(certificate.pem(), StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return request;
    }

    boolean admits(SenderCertificateInterceptor interceptor, MockHttpServletRequest request) {
        return interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @Test
    void withNoStoreSetUpEverySenderWorksAsTodayAndNothingIsLookedUp() {
        SenderCertificateInterceptor none = interceptor(SenderCertificates.NONE);
        assertTrue(admits(none, request("/api/v1/external-intakes", PROXY, null)));
        assertTrue(admits(none, request("/api/v1/scanner-intakes/x/documents/y", PROXY, accepted)));
        verifyNoInteractions(connections, audit);
    }

    @Test
    void theHeaderFromANonProxyAddressIsRefusedBeforeAnythingElse() {
        AccessDeniedException refused = assertThrows(AccessDeniedException.class,
                () -> admits(asking(), request("/api/v1/external-intakes", "203.0.113.7", accepted)));
        assertEquals(LvErrorCode.AUT_011, refused.lvCode());
        verifyNoInteractions(connections);
    }

    @Test
    void anAcceptedCertificateWithTheTokenIsAdmitted() {
        assertTrue(admits(asking(), request("/api/v1/external-intakes/p/documents/d", PROXY, accepted)));
        verifyNoInteractions(audit);
    }

    @Test
    void noCertificateOnAConnectionThatAsksIsRefusedAndAudited() {
        MockHttpServletRequest request = request("/api/v1/external-intakes", PROXY, null);
        assertEquals(LvErrorCode.AUT_012, assertThrows(AccessDeniedException.class, () -> admits(asking(), request)).lvCode());
        String detail = auditedDetail();
        assertTrue(detail.contains("code=LV-AUT-012"), detail);
        assertTrue(detail.contains("fingerprint=none"), detail);
        assertTrue(detail.contains("reason=missing"), detail);
        assertTrue(AccessDeniedAuditRecorder.isRecorded(request), "recorded once, not again by the general recorder");
    }

    @Test
    void aCertificateNotOnTheListIsRefusedAndAuditedByFingerprintOnly() throws Exception {
        assertThrows(AccessDeniedException.class,
                () -> admits(asking(), request("/api/v1/external-intakes", PROXY, stranger)));
        String detail = auditedDetail();
        assertTrue(detail.contains("fingerprint=sha256:" + sha256(stranger)), detail);
        assertTrue(detail.contains("reason=not_accepted"), detail);
        assertFalse(detail.contains("BEGIN CERTIFICATE"), "never the certificate itself");
    }

    @Test
    void anExpiredCertificateIsRefusedEvenWhenListed() throws Exception {
        acceptedNow = Set.of(sha256(expired));
        assertThrows(AccessDeniedException.class,
                () -> admits(asking(), request("/api/v1/external-intakes", PROXY, expired)));
        assertTrue(auditedDetail().contains("reason=expired"));
    }

    @Test
    void theScannerPathAsksTheScannerConnection() {
        asking = Set.of(scannerId);
        assertThrows(AccessDeniedException.class,
                () -> admits(asking(), request("/api/v1/scanner-intakes", PROXY, null)));
        assertTrue(admits(asking(), request("/api/v1/external-intakes", PROXY, null)), "the push connection does not ask");
    }

    private String auditedDetail() {
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(audit).recordDenied(eq(tenant), eq(principal.actorId()), eq(AuditAction.AUTHORIZATION_FAILED),
                eq("IntegrationConnection"), any(), any(), detail.capture());
        return detail.getValue();
    }
}
