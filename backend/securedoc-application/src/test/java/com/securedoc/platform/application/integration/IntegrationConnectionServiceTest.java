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

    /**
     * R27-C2: an entity's own folder as its main destination. Its folder is checked on save and again when it is
     * switched on (the reason is given, never the path); it needs no profile; still only one main destination is on.
     */
    @Test
    void aMainDestinationFolderIsCheckedOnSaveAndWhenSwitchedOnAndNeedsNoProfile() {
        Set<String> refused = new HashSet<>(Set.of("/share/lexavault-export"));
        IntegrationConnectionService folders = new IntegrationConnectionService(repository, new AuditService(auditPort))
                .withMainDestinationFolders((entity, id, path) -> refused.contains(path)
                        ? Optional.of("the folder overlaps one of LexaVault's own folders") : Optional.empty())
                .withDestinationProfiles(new com.securedoc.platform.application.port.out.DestinationProfilePort() {
                    @Override public List<Profile> list() { return List.of(); }
                    @Override public IntegrationConnection checked(IntegrationConnection c) { throw new AssertionError("a folder has no profile"); }
                });
        ValidationException overlap = assertThrows(ValidationException.class,
                () -> folders.create(tenantA, actor, correlation, mainFolder("Own folder", "/share/lexavault-export", true)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_003, overlap.lvCode());
        assertEquals("fileShareRoot: the folder overlaps one of LexaVault's own folders", overlap.getMessage());
        assertTrue(repository.findByTenantId(tenantA).isEmpty());

        IntegrationConnection off = folders.create(tenantA, actor, correlation, mainFolder("Own folder", "/share/entity-a", false));
        assertTrue(off.isMainDestinationFolder());
        // Another folder came there since it was saved: switching it on checks again.
        refused.add("/share/entity-a");
        assertThrows(ValidationException.class, () -> folders.setEnabled(tenantA, off.id(), true, actor, correlation));
        assertFalse(folders.get(tenantA, off.id()).enabled());
        refused.remove("/share/entity-a");
        assertTrue(folders.setEnabled(tenantA, off.id(), true, actor, correlation).enabled(), "no profile asked for");

        ValidationException second = assertThrows(ValidationException.class,
                () -> folders.create(tenantA, actor, correlation, mainFolder("Second folder", "/share/entity-a2", true)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_005, second.lvCode());
        assertDoesNotThrow(() -> folders.create(tenantB, actor, correlation, mainFolder("Own folder", "/share/entity-b", true)));
    }

    /**
     * R27-C2 (design chat 18 Dec 08:45): IT retires a switched-off main destination with a reason (audited); it is never
     * switched on or changed again, and the entity may add a new one.
     */
    @Test
    void aSwitchedOffMainDestinationIsRetiredWithAReasonAndIsFinal() {
        IntegrationConnectionService folders = new IntegrationConnectionService(repository, new AuditService(auditPort))
                .withMainDestinationFolders((entity, id, path) -> Optional.empty());
        IntegrationConnection on = folders.create(tenantA, actor, correlation, mainFolder("Own folder", "/share/entity-a", true));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_003, assertThrows(ValidationException.class,
                () -> folders.retire(tenantA, on.id(), "Moved", actor, correlation)).lvCode(), "switched on");
        folders.setEnabled(tenantA, on.id(), false, actor, correlation);
        assertThrows(ValidationException.class, () -> folders.retire(tenantA, on.id(), "  ", actor, correlation), "a reason");
        assertThrows(ValidationException.class, () -> folders.retire(tenantA, on.id(), "x".repeat(501), actor, correlation));
        assertThrows(NotFoundException.class, () -> folders.retire(tenantB, on.id(), "Moved", actor, correlation), "own entity only");
        audits.clear();

        IntegrationConnection retired = folders.retire(tenantA, on.id(), " Moved to\nthe new archive ", actor, correlation);

        assertTrue(retired.isRetired());
        assertTrue(folders.get(tenantA, on.id()).isRetired(), "saved");
        assertEquals(1, audits.size());
        assertEquals(AuditAction.INTEGRATION_CONNECTION_RETIRED, audits.get(0).action());
        assertTrue(audits.get(0).detail().endsWith(",retired=true,reason=Moved to the new archive"), audits.get(0).detail());
        ValidationException again = assertThrows(ValidationException.class,
                () -> folders.setEnabled(tenantA, on.id(), true, actor, correlation));
        assertEquals(IntegrationConnectionService.RETIRED, again.getMessage());
        assertThrows(ValidationException.class, () -> folders.update(tenantA, on.id(), actor, correlation,
                mainFolder("Own folder", "/share/entity-a", false)));
        assertThrows(ValidationException.class, () -> folders.retire(tenantA, on.id(), "Again", actor, correlation));
        // A new main destination may be added and switched on.
        assertTrue(folders.create(tenantA, actor, correlation, mainFolder("New folder", "/share/entity-a-new", true)).enabled());
    }

    /**
     * LV-339: a split (barcode) folder is checked under the main destination's rule on save and when it is switched on;
     * the error gives the reason, never the path.
     */
    @Test
    void aSplitFolderIsCheckedOnSaveAndWhenSwitchedOnUnderTheSameRule() {
        Set<String> refused = new HashSet<>(Set.of("/share/entity-b/split"));
        IntegrationConnectionService folders = new IntegrationConnectionService(repository, new AuditService(auditPort))
                .withMainDestinationFolders((entity, id, path) -> refused.contains(path)
                        ? Optional.of("the folder overlaps another folder LexaVault sends to or reads from") : Optional.empty());
        ValidationException overlap = assertThrows(ValidationException.class,
                () -> folders.create(tenantA, actor, correlation, splitFolder("Split", "/share/entity-b/split", true)));
        assertEquals(com.securedoc.platform.domain.error.LvErrorCode.CFG_003, overlap.lvCode());
        assertEquals("fileShareRoot: the folder overlaps another folder LexaVault sends to or reads from", overlap.getMessage());
        assertTrue(repository.findByTenantId(tenantA).isEmpty());

        IntegrationConnection off = folders.create(tenantA, actor, correlation, splitFolder("Split", "/share/entity-a/split", false));
        refused.add("/share/entity-a/split");
        assertThrows(ValidationException.class, () -> folders.setEnabled(tenantA, off.id(), true, actor, correlation));
        assertFalse(folders.get(tenantA, off.id()).enabled());
        assertThrows(ValidationException.class, () -> folders.update(tenantA, off.id(), actor, correlation,
                splitFolder("Split", "/share/entity-a/split", false)));
        refused.remove("/share/entity-a/split");
        assertTrue(folders.setEnabled(tenantA, off.id(), true, actor, correlation).enabled());
        // Without the rule no split folder is taken either.
        assertThrows(ValidationException.class,
                () -> service.create(tenantB, actor, correlation, splitFolder("Split", "/share/entity-b/split2", false)));
    }

    private static IntegrationConnectionService.ConnectionInput splitFolder(String name, String root, boolean enabled) {
        return new IntegrationConnectionService.ConnectionInput(name, null, IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.FILE_SHARE, IntegrationAuthenticationType.NONE,
                null, null, root, null, false, 60, 2, 24, 50, 262144000L, 500,
                IntegrationAcknowledgementMode.DURABLE_FILE_WRITE, enabled);
    }

    /** R27-C2: an install that has not set up the folder rule lets no entity choose a folder. */
    @Test
    void withoutTheFolderRuleNoFolderIsTaken() {
        assertThrows(ValidationException.class,
                () -> service.create(tenantA, actor, correlation, mainFolder("Own folder", "/share/entity-a", false)));
    }

    private static IntegrationConnectionService.ConnectionInput mainFolder(String name, String root, boolean enabled) {
        return new IntegrationConnectionService.ConnectionInput(name, null, IntegrationPurpose.DOCUMENT_STORE_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.FILE_SHARE, IntegrationAuthenticationType.NONE,
                null, null, root, null, false, 60, 2, 24, 50, 262144000L, 500,
                IntegrationAcknowledgementMode.DURABLE_FILE_WRITE, enabled);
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
        @Override public void save(IntegrationConnection connection) { values.put(connection.id().value(), connection); }
    }
}
