package com.securedoc.platform.application.integration;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.AuditPort;
import com.securedoc.platform.application.port.out.ClientCertificatePort;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationPollingScheduleType;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0309: IT's actions on a connection's client certificates: only the entity's own connections, each change
 * audited with the state and the fingerprint (public values), refusals as fixed LV codes.
 */
class ClientCertificateServiceTest {

    private static final String SHA = "ab".repeat(32);
    private final TenantId tenant = TenantId.generate();
    private final ActorId actor = ActorId.generate();
    private final CorrelationId correlation = CorrelationId.generate();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final IntegrationConnection connection = IntegrationConnection.create(tenant, "Pickups", null,
            IntegrationPurpose.INGESTION_SOURCE, IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
            IntegrationAuthenticationType.MTLS, null, "https://localhost:9", null, null, 60, 2, 24, 50,
            262144000L, 500, IntegrationPollingScheduleType.INTERVAL, 60, null, null, 100,
            IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, true, Instant.now())
            .withAllowedHosts(java.util.Set.of("localhost"));
    private ClientCertificatePort.Refused refuse;
    private ClientCertificatePort.Refused nextTest;
    private final List<String> calls = new ArrayList<>();

    private final ClientCertificateService service = new ClientCertificateService(repository(), port(),
            new AuditService((AuditPort) audits::add));

    @Test
    void anAddedCertificateIsAuditedWithItsStateAndFingerprintOnly() {
        ClientCertificatePort.View v = service.add(tenant, connection.id(), "file:LEXAVAULT_SECRET_X_P12",
                "env:LEXAVAULT_SECRET_X_PASS", "client", null, actor, correlation);
        assertEquals("CURRENT", v.state());
        assertEquals(List.of("useKeystore by " + actor.value()), calls);
        AuditRecord a = audits.get(0);
        assertEquals(AuditAction.INTEGRATION_CLIENT_CERTIFICATE_CHANGED, a.action());
        assertEquals(connection.id().toString(), a.resourceId());
        assertTrue(a.detail().contains("change=added") && a.detail().contains("state=CURRENT")
                && a.detail().contains("sha256=" + SHA), a.detail());
        assertFalse(a.detail().contains("LEXAVAULT_SECRET"), "no reference in the audit line");
    }

    @Test
    void switchingSchedulingAndDiscardingAreEachAudited() {
        service.switchNow(tenant, connection.id(), actor, correlation);
        service.scheduleSwitch(tenant, connection.id(), Instant.parse("2026-12-24T08:00:00Z"), actor, correlation);
        service.discardNext(tenant, connection.id(), actor, correlation);
        assertEquals(List.of("change=switched", "change=switch-scheduled", "change=next-discarded"),
                audits.stream().map(a -> a.detail().split(",")[0]).toList());
    }

    @Test
    void anotherEntitysConnectionIsNotFoundAndNothingIsCalled() {
        assertThrows(NotFoundException.class, () -> service.list(TenantId.generate(), connection.id()));
        assertThrows(NotFoundException.class, () -> service.switchNow(TenantId.generate(), connection.id(), actor, correlation));
        assertTrue(calls.isEmpty());
        assertTrue(audits.isEmpty());
    }

    @Test
    void refusalsAreFixedLvCodes() {
        refuse = new ClientCertificatePort.Refused("INT_CREDENTIAL_PASSWORD_WRONG", true, "The keystore's password is wrong");
        ValidationException notUsable = assertThrows(ValidationException.class, () -> service.add(tenant, connection.id(),
                "file:A", "env:B", null, null, actor, correlation));
        assertEquals(LvErrorCode.CFG_016, notUsable.lvCode());
        refuse = new ClientCertificatePort.Refused("INT_CREDENTIAL_NEXT_EXISTS", false, "There is a next certificate already");
        assertEquals(LvErrorCode.CFG_003, assertThrows(ValidationException.class,
                () -> service.switchNow(tenant, connection.id(), actor, correlation)).lvCode());
        assertEquals(LvErrorCode.CFG_017, ClientCertificateService.lvCode(
                new ClientCertificatePort.Refused("INT_CREDENTIAL_REFUSED", false, "refused")));
        assertTrue(audits.isEmpty(), "a refused change is not a change");
    }

    @Test
    void theTestOfTheNextCertificateSaysWorksOrGivesItsLvCodeAndIsAudited() {
        ClientCertificateService.TestResult works = service.testNext(tenant, connection.id(), actor, correlation);
        assertTrue(works.works());
        assertNull(works.lvCode());
        nextTest = new ClientCertificatePort.Refused("INT_CREDENTIAL_REFUSED", false, "refused");
        ClientCertificateService.TestResult refused = service.testNext(tenant, connection.id(), actor, correlation);
        assertFalse(refused.works());
        assertEquals("LV-CFG-017", refused.lvCode());
        assertEquals("INT_CREDENTIAL_REFUSED", refused.detail());
        assertEquals(List.of(AuditAction.INTEGRATION_CONNECTION_TESTED, AuditAction.INTEGRATION_CONNECTION_TESTED),
                audits.stream().map(AuditRecord::action).toList());
        assertTrue(audits.get(1).detail().contains("certificate=NEXT,works=false"));
    }

    // ---------------------------------------------------------------- helpers

    private ClientCertificatePort port() {
        return new ClientCertificatePort() {
            private View v(String state) {
                if (refuse != null) throw refuse;
                return new View(UUID.randomUUID(), state, "CN=client", "CN=ca", "01", SHA, Instant.now(),
                        Instant.now().plusSeconds(86400), "file:LEXAVAULT_SECRET_X_P12", "client", null, "it",
                        Instant.now(), null);
            }

            @Override
            public List<View> list(IntegrationConnection c) {
                return List.of();
            }

            @Override
            public List<Change> history(IntegrationConnection c) {
                return List.of();
            }

            @Override
            public View useKeystore(IntegrationConnection c, String k, String p, String alias, Instant at, String by) {
                View v = v("CURRENT");
                calls.add("useKeystore by " + by);
                return v;
            }

            @Override
            public View switchNow(IntegrationConnection c, String by) {
                calls.add("switch");
                return v("CURRENT");
            }

            @Override
            public View scheduleSwitch(IntegrationConnection c, Instant at, String by) {
                calls.add("schedule");
                return v("NEXT");
            }

            @Override
            public View discardNext(IntegrationConnection c, String by) {
                calls.add("discard");
                return v("RETIRED");
            }

            @Override
            public Refused testNext(IntegrationConnection c) {
                return nextTest;
            }

            @Override
            public List<View> switchDue(Instant now) {
                return List.of();
            }

            @Override
            public List<Expiring> expiring(Instant now) {
                return List.of();
            }
        };
    }

    /** Only findByTenantIdAndId is used. */
    private IntegrationConnectionRepository repository() {
        return (IntegrationConnectionRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{IntegrationConnectionRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findByTenantIdAndId")) {
                        TenantId t = (TenantId) args[0];
                        IntegrationConnectionId id = (IntegrationConnectionId) args[1];
                        return Optional.of(connection).filter(c -> c.tenantId().equals(t) && c.id().equals(id));
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
