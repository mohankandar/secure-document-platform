package com.securedoc.platform.application.integration;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.AuditPort;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.identity.*;
import com.securedoc.platform.domain.integration.*;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationConnectionServiceTest {
    private final TenantId tenantA = TenantId.generate();
    private final TenantId tenantB = TenantId.generate();
    private final ActorId actor = ActorId.generate();
    private final CorrelationId correlation = CorrelationId.generate();
    private final FakeRepository repository = new FakeRepository();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final AuditPort auditPort = audits::add;
    private final IntegrationConnectionService service = new IntegrationConnectionService(repository,
            new AuditService(auditPort), Clock.fixed(Instant.parse("2026-09-02T20:00:00Z"), ZoneOffset.UTC))
            // Hardening: secret references limited to approved names; this test's own approved name (the app's rule is
            // tested in securedoc-api).
            .withSecretReferences((entity, reference) -> {
                if (!reference.equals("vault://tenant-a/title-secret")) throw new IllegalArgumentException("refused");
            });

    /** Hardening: secret references limited to approved names. */
    @Test
    void aSecretNameTheRuleRefusesIsNotSavedAndTheErrorNamesOnlyTheField() {
        var refused = assertThrows(ValidationException.class, () -> service.create(tenantA, actor, correlation,
                new IntegrationConnectionService.ConnectionInput("Title API", null, IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY,
                        IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.JWT, null,
                        "https://title.example.test", null, "sys:user.home", false, 60, 2, 24, 50, 262144000L, 500,
                        IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_003, refused.lvCode());
        assertEquals(com.securedoc.platform.application.port.out.SecretReferenceRule.REFUSED, refused.getMessage());
        assertTrue(repository.findByTenantId(tenantA).isEmpty());
        assertTrue(audits.isEmpty());
    }

    @Test
    void tenantScopeIsAppliedToListAndGet() {
        var a = service.create(tenantA, actor, correlation, input("Source A"));
        service.create(tenantB, actor, correlation, input("Source B"));
        assertEquals(List.of(a), service.list(tenantA));
        assertThrows(NotFoundException.class, () -> service.get(tenantB, a.id()));
    }

    /** Task 0058: a daily schedule without a zone is taken only for an entity that has one; nothing is guessed. */
    @Test
    void aDailyScheduleWithoutAZoneNeedsAnEntityThatHasOne() {
        var daily = new IntegrationConnectionService.ConnectionInput("Daily source", null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                "https://source.example.test", null, null, false, 60, 2, 24, 50, 262144000L, 500,
                com.securedoc.platform.domain.integration.IntegrationPollingScheduleType.DAILY, null, java.time.LocalTime.of(1, 0), " ", 100,
                IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, true);
        var refused = assertThrows(ValidationException.class, () -> service.create(tenantA, actor, correlation, daily));
        assertEquals("Daily polling requires a time zone", refused.getMessage());
        service.withEntityTimeZones(entity -> entity.equals(tenantA) ? java.util.Optional.of(java.time.ZoneId.of("Europe/London")) : java.util.Optional.empty());
        assertNull(service.create(tenantA, actor, correlation, daily).pollingTimeZone(), "it follows the entity's, also when that changes");
        assertThrows(ValidationException.class, () -> service.create(tenantB, actor, correlation, daily));
    }

    @Test
    void duplicateNameWithinTenantIsRejectedCaseInsensitively() {
        service.create(tenantA, actor, correlation, input("Mortgage Source"));
        assertThrows(ValidationException.class, () -> service.create(tenantA, actor, correlation, input("mortgage source")));
        assertDoesNotThrow(() -> service.create(tenantB, actor, correlation, input("mortgage source")));
    }

    @Test
    void createUpdateAndDisableAreAuditedWithoutSecretValue() {
        var created = service.create(tenantA, actor, correlation, new IntegrationConnectionService.ConnectionInput(
                "Title API", null, IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
                IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.JWT, null, "https://title.example.test", null,
                "vault://tenant-a/title-secret", false, 60, 2, 24, 50, 262144000L, 500,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true));
        var updated = service.update(tenantA, created.id(), actor, correlation,
                new IntegrationConnectionService.ConnectionInput("Title API", "Updated", IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY,
                        IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.JWT, null,
                        "https://title2.example.test", null, null, true, 90, 3, 24, 50, 262144000L, 500,
                        IntegrationAcknowledgementMode.DESTINATION_RECEIPT, false));
        service.setEnabled(tenantA, updated.id(), false, actor, correlation);

        assertEquals(List.of(AuditAction.INTEGRATION_CONNECTION_CREATED, AuditAction.INTEGRATION_CONNECTION_UPDATED,
                        AuditAction.INTEGRATION_CONNECTION_DISABLED),
                audits.stream().map(AuditRecord::action).toList());
        assertTrue(audits.stream().allMatch(a -> a.detail() == null || !a.detail().contains("vault://")));
    }

    /** Task 0039: more than a case holds is refused on save, create or update, as LV-CFG-001 with the reason. */
    @Test
    void sourceLimitsAboveTheCaseLimitsAreRefusedAsLvCfg001() {
        ValidationException pages = assertThrows(ValidationException.class,
                () -> service.create(tenantA, actor, correlation, input("Too many pages", 50, 501)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_001, pages.lvCode());
        assertEquals("Maximum PDF pages must be between 1 and 500: a case takes files of up to 500 pages", pages.getMessage());
        ValidationException files = assertThrows(ValidationException.class,
                () -> service.create(tenantA, actor, correlation, input("Too many files", 1000, 500)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_001, files.lvCode());
        assertEquals("Maximum documents per intake must be between 1 and 50: a case holds up to 50 files", files.getMessage());

        var saved = service.create(tenantA, actor, correlation, input("At the limit", 50, 500));
        ValidationException update = assertThrows(ValidationException.class,
                () -> service.update(tenantA, saved.id(), actor, correlation, input("At the limit", 50, 2000)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_001, update.lvCode());
        assertEquals(500, service.get(tenantA, saved.id()).maxPdfPages(), "nothing changed");
        // The draft test goes through the same checks, so a draft over the limit is refused too.
        assertThrows(ValidationException.class, () -> service.draft(tenantA, null, input("Draft", 51, 500)));
    }

    /** Hardening: outbound addresses limited, checked on save; an internal host only by name in the allowed hosts. */
    @Test
    void anInternalOrPlainHttpAddressIsSavedOnlyWithItsHostNameAllowed() {
        for (String address : List.of("http://169.254.169.254/latest", "http://localhost:8080", "https://127.0.0.1",
                "http://source.example.test")) {
            var refused = assertThrows(ValidationException.class,
                    () -> service.create(tenantA, actor, correlation, polling("Source", address, null)), address);
            assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_003, refused.lvCode());
            assertTrue(refused.getMessage().startsWith("endpoint: "), refused.getMessage());
            assertFalse(refused.getMessage().contains("169.254") || refused.getMessage().contains("localhost"),
                    "the message names the field, not the address");
        }
        assertTrue(repository.findByTenantId(tenantA).isEmpty());

        // Task 0145: a listed host still needs https, unless IT wrote it as http://host.
        assertThrows(ValidationException.class, () -> service.create(tenantA, actor, correlation,
                polling("Source", "http://localhost:8080", Set.of(" LocalHost "))), "listed, but plain http not allowed");
        var allowed = service.create(tenantA, actor, correlation,
                polling("Source", "http://localhost:8080", Set.of(" HTTP://LocalHost ")));
        assertEquals(Set.of("http://localhost"), allowed.allowedHosts());
        assertEquals(Set.of("http://localhost"), service.update(tenantA, allowed.id(), actor, correlation,
                polling("Source", "http://localhost:9090", null)).allowedHosts(), "null keeps the stored hosts");
        assertThrows(ValidationException.class, () -> service.update(tenantA, allowed.id(), actor, correlation,
                polling("Source", "http://localhost:9090", Set.of())), "emptied: refused again");

        for (Set<String> bad : List.of(Set.of("127.0.0.1"), Set.of("http://127.0.0.1"), Set.of("https://host"), Set.of("host:80"), Set.of("http://host/x"))) {
            var refused = assertThrows(ValidationException.class,
                    () -> service.create(tenantA, actor, correlation, polling("Other", "https://example.test", bad)));
            assertTrue(refused.getMessage().startsWith("allowedHosts: "), refused.getMessage());
        }
    }

    /** Task 0309: a polling source signing in with OAuth 2.0 is switched on only with its token address and client ID. */
    @Test
    void aPollingSourceWithOAuth2IsSwitchedOnOnlyWithItsTokenSettings() {
        var refused = assertThrows(ValidationException.class,
                () -> service.create(tenantA, actor, correlation, oauthPolling("OAuth source", true, null)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_003, refused.lvCode());
        assertTrue(repository.findByTenantId(tenantA).isEmpty());

        var token = new com.securedoc.platform.domain.integration.DestinationSettings(null, null, null,
                "https://login.example.test/token", "lexavault", "pickups.read", null, false, false,
                Map.of(), List.of(), null, List.of(), Map.of());
        var saved = service.create(tenantA, actor, correlation, oauthPolling("OAuth source", true, token));
        assertEquals("https://login.example.test/token", saved.destination().tokenAddress());
        assertTrue(saved.enabled());
        // A draft may wait for its settings.
        assertDoesNotThrow(() -> service.create(tenantA, actor, correlation, oauthPolling("OAuth draft", false, null)));
    }

    private IntegrationConnectionService.ConnectionInput oauthPolling(String name, boolean enabled,
                                                                      com.securedoc.platform.domain.integration.DestinationSettings token) {
        return new IntegrationConnectionService.ConnectionInput(name, null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API,
                IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS, null,
                "https://source.example.test", null, "vault://tenant-a/title-secret", false, 60, 2, 24, 50, 262144000L, 500,
                com.securedoc.platform.domain.integration.IntegrationPollingScheduleType.INTERVAL, 15, null, null, 100,
                IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, enabled, token, null);
    }

    private IntegrationConnectionService.ConnectionInput polling(String name, String endpoint, Set<String> allowedHosts) {
        return new IntegrationConnectionService.ConnectionInput(name, null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                endpoint, null, null, false, 60, 2, 24, 50, 262144000L, 500,
                com.securedoc.platform.domain.integration.IntegrationPollingScheduleType.INTERVAL, 15, null, null, 100,
                IntegrationAcknowledgementMode.SOURCE_PICKUP_ACK, false, null, allowedHosts);
    }

    /** P1-C delivery must 1: an outcome recorded on the copy a send read never undoes IT's change made meanwhile. */
    @Test
    void anOutcomeRecordedAfterITChangedTheConnectionDoesNotWriteItsSettingsBack() {
        IntegrationConnection readBySend = service.create(tenantA, actor, correlation,
                new IntegrationConnectionService.ConnectionInput("Source A", null, IntegrationPurpose.INGESTION_SOURCE,
                        IntegrationDirection.INBOUND, IntegrationProviderType.PUSH_API, IntegrationAuthenticationType.NONE,
                        "client-a", null, null, null, false, 60, 2, 24, 50, 262144000L, 500,
                        IntegrationAcknowledgementMode.NONE, false));
        service.setEnabled(tenantA, readBySend.id(), true, actor, correlation);

        service.recordOperationalFailure(readBySend, "DELIVERY_IO");
        service.recordOperationalSuccess(readBySend);

        IntegrationConnection stored = service.get(tenantA, readBySend.id());
        assertTrue(stored.enabled(), "IT's change stands");
        assertEquals(readBySend.configurationVersion() + 1, stored.configurationVersion());
        assertNull(stored.lastFailureCategory());
        assertEquals(0, repository.wholeSavesAfterCreate(readBySend.id()), "an outcome is never saved as a whole connection");
        assertEquals(2, repository.healthSaves);
    }

    private IntegrationConnectionService.ConnectionInput input(String name) {
        return input(name, 50, 500);
    }

    private IntegrationConnectionService.ConnectionInput input(String name, int files, int pages) {
        return new IntegrationConnectionService.ConnectionInput(name, null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.INBOUND, IntegrationProviderType.PUSH_API, IntegrationAuthenticationType.NONE,
                null, null, null, null, false, 60, 2, 24, files, 262144000L, pages,
                IntegrationAcknowledgementMode.NONE, false);
    }

    private static final class FakeRepository implements IntegrationConnectionRepository {
        private final Map<UUID, IntegrationConnection> values = new LinkedHashMap<>();

        @Override public List<IntegrationConnection> findByTenantId(TenantId tenantId) {
            return values.values().stream().filter(v -> v.tenantId().equals(tenantId))
                    .sorted(Comparator.comparing(IntegrationConnection::name)).toList();
        }
        @Override public Optional<IntegrationConnection> findByTenantIdAndId(TenantId tenantId, IntegrationConnectionId id) {
            return Optional.ofNullable(values.get(id.value())).filter(v -> v.tenantId().equals(tenantId));
        }
        @Override public boolean existsByTenantIdAndNameIgnoreCase(TenantId tenantId, String name, IntegrationConnectionId excludeId) {
            return values.values().stream().anyMatch(v -> v.tenantId().equals(tenantId)
                    && (excludeId == null || !v.id().equals(excludeId)) && v.name().equalsIgnoreCase(name));
        }
        @Override public Optional<IntegrationConnection> findEnabledPushSourceByTenantIdAndClientPrincipal(TenantId tenantId, String clientPrincipal) {
            return values.values().stream().filter(v -> v.tenantId().equals(tenantId) && v.enabled()
                    && v.providerType() == IntegrationProviderType.PUSH_API
                    && clientPrincipal.equals(v.clientPrincipal())).findFirst();
        }
        @Override public Optional<IntegrationConnection> findEnabledScannerSourceByTenantIdAndClientPrincipal(TenantId tenantId, String clientPrincipal) {
            return values.values().stream().filter(v -> v.tenantId().equals(tenantId) && v.enabled()
                    && v.providerType() == IntegrationProviderType.SCANNER && clientPrincipal.equals(v.clientPrincipal())).findFirst();
        }
        @Override public boolean existsByTenantIdAndClientPrincipal(TenantId tenantId, String clientPrincipal, IntegrationConnectionId excludeId) {
            return values.values().stream().anyMatch(v -> v.tenantId().equals(tenantId)
                    && (excludeId == null || !v.id().equals(excludeId))
                    && clientPrincipal.equals(v.clientPrincipal()));
        }
        private final Map<UUID, Integer> wholeSaves = new HashMap<>();
        private int healthSaves;

        int wholeSavesAfterCreate(IntegrationConnectionId id) {
            return wholeSaves.getOrDefault(id.value(), 0) - 2; // create, then IT's enable
        }

        @Override public void save(IntegrationConnection connection) {
            values.put(connection.id().value(), connection);
            wholeSaves.merge(connection.id().value(), 1, Integer::sum);
        }

        /** Like the JPA adapter: the health fields only, and only at the same configuration version. */
        @Override public boolean saveHealth(IntegrationConnection connection) {
            healthSaves++;
            IntegrationConnection stored = values.get(connection.id().value());
            if (stored == null || !stored.tenantId().equals(connection.tenantId())
                    || stored.configurationVersion() != connection.configurationVersion()) return false;
            values.put(stored.id().value(), connection);
            return true;
        }
    }
}
