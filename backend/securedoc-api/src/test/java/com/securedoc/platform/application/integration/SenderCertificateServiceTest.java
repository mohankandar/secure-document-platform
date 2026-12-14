package com.securedoc.platform.application.integration;

import com.documentplatform.integration.testkit.TestCertificates;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.SenderCertificateStore;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Task 0309b part 2: the sender's certificate is read here (exactly one PEM certificate, never a key) and only its
 * fingerprint and dates go to the store; only push API and scanner connections take one; the switch goes on only with a
 * certificate to accept; every change is audited with the fingerprint and dates only. Certificates are made in a
 * temporary folder by the testkit; none is in the repository.
 */
class SenderCertificateServiceTest {

    @TempDir
    static Path dir;
    static TestCertificates.Credential sender;

    final TenantId tenant = TenantId.generate();
    final IntegrationConnectionId id = IntegrationConnectionId.generate();
    final ActorId actor = ActorId.generate();
    final Instant now = Instant.parse("2026-12-10T09:00:00Z");
    final IntegrationConnectionRepository connections = mock(IntegrationConnectionRepository.class);
    final SenderCertificateStore store = mock(SenderCertificateStore.class);
    final AuditService audit = mock(AuditService.class);
    final IntegrationConnection connection = mock(IntegrationConnection.class);
    SenderCertificateService service;

    @BeforeAll
    static void certificates() throws Exception {
        sender = TestCertificates.credential(dir, "sender-0309b2", -1, 60);
    }

    @BeforeEach
    void wire() {
        when(connection.id()).thenReturn(id);
        when(connection.tenantId()).thenReturn(tenant);
        when(connection.direction()).thenReturn(IntegrationDirection.INBOUND);
        when(connection.providerType()).thenReturn(IntegrationProviderType.PUSH_API);
        when(connections.findByTenantIdAndId(tenant, id)).thenReturn(Optional.of(connection));
        service = new SenderCertificateService(connections, store, audit, Clock.fixed(now, ZoneOffset.UTC));
    }

    /** The sender's public certificate alone, as IT pastes it (the testkit's {@code pem()} also holds the key). */
    static String certificatePem() throws Exception {
        return "-----BEGIN CERTIFICATE-----\n"
                + java.util.Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(sender.certificate().getEncoded())
                + "\n-----END CERTIFICATE-----\n";
    }

    static String sha256() throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sender.certificate().getEncoded()));
    }

    SenderCertificateStore.View view(String state) throws Exception {
        return new SenderCertificateStore.View(UUID.randomUUID(), id.value(), tenant.value(), state, sha256(),
                sender.certificate().getNotBefore().toInstant(), sender.certificate().getNotAfter().toInstant(), null,
                actor.value().toString(), now, null);
    }

    @Test
    void onlyTheFingerprintAndDatesOfThePastedCertificateAreKept() throws Exception {
        when(store.add(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(view("CURRENT"));
        service.add(tenant, id, "Pasted:\n" + certificatePem(), null, actor, CorrelationId.generate());
        verify(store).add(tenant, id, sha256(), sender.certificate().getNotBefore().toInstant(),
                sender.certificate().getNotAfter().toInstant(), null, actor.value().toString(), now);
        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(audit).recordSuccess(eq(tenant), eq(actor), eq(AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED),
                eq("IntegrationConnection"), eq(id.toString()), any(), detail.capture());
        assertTrue(detail.getValue().startsWith("certificate=sender,change=added,state=CURRENT,sha256=" + sha256()));
        assertFalse(detail.getValue().contains("CN="), "no name from the certificate");
    }

    @Test
    void aKeyTwoCertificatesOrTextThatIsNoCertificateAreRefused() throws Exception {
        String pem = certificatePem();
        assertTrue(sender.pem().contains("PRIVATE KEY"), "the testkit's file holds the key: refused below");
        for (String bad : List.of("", "   ", "not a certificate",
                "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n" + pem, sender.pem(), pem + "\n" + pem,
                "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----", "x".repeat(SenderCertificateService.MAX_PEM_CHARS + 1))) {
            ValidationException e = assertThrows(ValidationException.class,
                    () -> service.add(tenant, id, bad, null, actor, CorrelationId.generate()));
            assertEquals(LvErrorCode.CFG_003, e.lvCode());
        }
        verifyNoInteractions(store, audit);
    }

    @Test
    void onlyConnectionsSendersSignInOnTakeACertificate() throws Exception {
        when(connection.direction()).thenReturn(IntegrationDirection.OUTBOUND);
        when(connection.providerType()).thenReturn(IntegrationProviderType.HTTP_API);
        String pem = certificatePem();
        assertThrows(ValidationException.class, () -> service.add(tenant, id, pem, null, actor, CorrelationId.generate()));
        assertThrows(ValidationException.class, () -> service.setRequired(tenant, id, true, actor, CorrelationId.generate()));
        when(connection.direction()).thenReturn(IntegrationDirection.INBOUND);
        when(connection.providerType()).thenReturn(IntegrationProviderType.SCANNER);
        assertTrue(SenderCertificateService.receivesFromSenders(connection));
        verifyNoInteractions(store);
    }

    @Test
    void theSwitchGoesOnOnlyWithACertificateToAcceptAndEachChangeIsAudited() throws Exception {
        when(store.list(tenant, id)).thenReturn(List.of());
        assertThrows(ValidationException.class, () -> service.setRequired(tenant, id, true, actor, CorrelationId.generate()));
        verify(store, never()).setRequired(any(), any(), anyBoolean(), any(), any());

        when(store.list(tenant, id)).thenReturn(List.of(view("CURRENT")));
        when(store.required(tenant, id)).thenReturn(false, true);
        assertTrue(service.setRequired(tenant, id, true, actor, CorrelationId.generate()).required());
        verify(store).setRequired(tenant, id, true, actor.value().toString(), now);
        verify(audit).recordSuccess(eq(tenant), eq(actor), eq(AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED),
                eq("IntegrationConnection"), eq(id.toString()), any(), eq("certificate=sender,change=required"));
        // Turning it off needs no certificate.
        when(store.list(tenant, id)).thenReturn(List.of());
        when(store.required(tenant, id)).thenReturn(true, false);
        service.setRequired(tenant, id, false, actor, CorrelationId.generate());
        verify(audit).recordSuccess(eq(tenant), eq(actor), eq(AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED),
                eq("IntegrationConnection"), eq(id.toString()), any(), eq("certificate=sender,change=not-required"));
    }

    @Test
    void theSignInCheckAsksOnlyWhenTheSwitchIsOn() {
        when(store.acceptedIfRequired(tenant, id, now)).thenReturn(null);
        assertTrue(service.acceptedAt(tenant, id, now).isEmpty());
        when(store.acceptedIfRequired(tenant, id, now)).thenReturn(Set.of("ab"));
        assertEquals(Optional.of(Set.of("ab")), service.acceptedAt(tenant, id, now));
        assertFalse(new SenderCertificateCheck(service).asksNobody());
    }

    @Test
    void aStoreRefusalBecomesAFixedCode() {
        when(store.switchNow(any(), any(), any(), any())).thenThrow(new SenderCertificateStore.Refused("NO_NEXT", "There is no next certificate"));
        ValidationException e = assertThrows(ValidationException.class,
                () -> service.switchNow(tenant, id, actor, CorrelationId.generate()));
        assertEquals(LvErrorCode.CFG_003, e.lvCode());
        assertTrue(e.getMessage().contains("NO_NEXT"));
        verifyNoInteractions(audit);
    }
}
