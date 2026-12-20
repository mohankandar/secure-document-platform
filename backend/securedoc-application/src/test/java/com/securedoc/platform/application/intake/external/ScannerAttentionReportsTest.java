package com.securedoc.platform.application.intake.external;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.ScanAttentionPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.*;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0154 (design chat 1 Dec 2026): each Scan Bridge reports its scans waiting for IT; unknown is never 0. */
class ScannerAttentionReportsTest {
    private final Instant start = Instant.parse("2026-12-01T08:00:00Z");
    private final MutableClock clock = new MutableClock(start);
    private final TenantId tenant = TenantId.generate();
    private final TenantId otherTenant = TenantId.generate();
    private final Connections connections = new Connections();
    private final ScannerAttentionReports reports = new ScannerAttentionReports(
            new IntegrationConnectionService(connections, new AuditService(record -> { })), clock);

    private AuthenticatedPrincipal scanner(TenantId entity, String client, boolean enabled, IntegrationProviderType type) {
        connections.values.add(IntegrationConnection.create(entity, "Scanner " + client, null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.INBOUND, type, IntegrationAuthenticationType.NONE,
                client, null, null, null, 60, 2, 24, 1, 10_000_000L, 100,
                IntegrationAcknowledgementMode.NONE, enabled, start));
        return AuthenticatedPrincipal.of(ActorId.generate(), entity, client, Set.of());
    }

    @Test
    void anEntityWithoutAScannerSourceHasNoScanner() {
        // Task 0203 (owner 1 Dec 10:00): no Scan Bridge ever set up: the report leaves its scans out.
        assertFalse(reports.anyScanner(tenant));
        scanner(tenant, "push-1", true, IntegrationProviderType.PUSH_API);
        assertFalse(reports.anyScanner(tenant), "another kind of source is no scanner");
    }

    @Test
    void anEntityWithAScannerSourceHasOneEvenDisabledOrSilent() {
        scanner(tenant, "scanner-1", false, IntegrationProviderType.SCANNER);
        assertTrue(reports.anyScanner(tenant), "set up but switched off: still \"not known\", not left out");
        assertEquals(Optional.empty(), reports.waiting(tenant));
        assertFalse(reports.anyScanner(otherTenant), "another entity's scanner is not this one's");
    }

    @Test
    void thePortsDefaultIsAScanner() {
        assertTrue(ScanAttentionPort.NOT_KNOWN.anyScanner(tenant), "can't be told: \"not known\", as before");
    }

    @Test
    void nothingReportedSinceStartIsNotKnown() {
        assertEquals(Optional.empty(), reports.waiting(tenant));
    }

    @Test
    void aReportIsCountedForItsOwnEntityOnly() {
        var bridge = scanner(tenant, "scanner-1", true, IntegrationProviderType.SCANNER);
        reports.report(bridge, 3L, start.minus(Duration.ofHours(5)));
        assertEquals(Optional.of(new ScanAttentionPort.Waiting(3, start.minus(Duration.ofHours(5)))), reports.waiting(tenant));
        assertEquals(Optional.empty(), reports.waiting(otherTenant));
    }

    @Test
    void zeroIsKnownAndHasNoOldest() {
        var bridge = scanner(tenant, "scanner-1", true, IntegrationProviderType.SCANNER);
        reports.report(bridge, 0L, start.minus(Duration.ofHours(5)));
        assertEquals(Optional.of(new ScanAttentionPort.Waiting(0, null)), reports.waiting(tenant));
    }

    @Test
    void twoBridgesAreAddedAndTheLatestReportOfEachCounts() {
        var first = scanner(tenant, "scanner-1", true, IntegrationProviderType.SCANNER);
        var second = scanner(tenant, "scanner-2", true, IntegrationProviderType.SCANNER);
        reports.report(first, 5L, start.minus(Duration.ofHours(1)));
        reports.report(first, 2L, start.minus(Duration.ofMinutes(30)));
        reports.report(second, 1L, start.minus(Duration.ofHours(3)));
        assertEquals(Optional.of(new ScanAttentionPort.Waiting(3, start.minus(Duration.ofHours(3)))), reports.waiting(tenant));
    }

    @Test
    void aReportOlderThanAnHourMakesItNotKnownUntilTheBridgeReportsAgain() {
        var first = scanner(tenant, "scanner-1", true, IntegrationProviderType.SCANNER);
        var second = scanner(tenant, "scanner-2", true, IntegrationProviderType.SCANNER);
        reports.report(first, 2L, start.minus(Duration.ofHours(1)));
        clock.set(start.plus(Duration.ofMinutes(45)));
        reports.report(second, 0L, null);
        clock.set(start.plus(Duration.ofMinutes(60)));
        assertTrue(reports.waiting(tenant).isPresent(), "exactly an hour is still fresh");
        clock.set(start.plus(Duration.ofMinutes(61)));
        assertEquals(Optional.empty(), reports.waiting(tenant), "one silent bridge: not known, never a partial count");
        reports.report(first, 1L, start.minus(Duration.ofHours(1)));
        assertEquals(Optional.of(new ScanAttentionPort.Waiting(1, start.minus(Duration.ofHours(1)))), reports.waiting(tenant));
    }

    @Test
    void onlyAnEnabledScannerSourceMayReport() {
        var disabled = scanner(tenant, "scanner-off", false, IntegrationProviderType.SCANNER);
        var push = scanner(tenant, "push-client", true, IntegrationProviderType.PUSH_API);
        var unknown = AuthenticatedPrincipal.of(ActorId.generate(), tenant, "nobody", Set.of());
        assertThrows(AccessDeniedException.class, () -> reports.report(disabled, 1L, start));
        assertThrows(AccessDeniedException.class, () -> reports.report(push, 1L, start));
        assertThrows(AccessDeniedException.class, () -> reports.report(unknown, 1L, start));
        var elsewhere = scanner(otherTenant, "scanner-x", true, IntegrationProviderType.SCANNER);
        var crossing = AuthenticatedPrincipal.of(elsewhere.actorId(), tenant, "scanner-x", Set.of());
        assertThrows(AccessDeniedException.class, () -> reports.report(crossing, 1L, start), "another entity's scanner");
        assertEquals(Optional.empty(), reports.waiting(tenant));
    }

    @Test
    void wrongNumbersAreRefusedAndChangeNothing() {
        var bridge = scanner(tenant, "scanner-1", true, IntegrationProviderType.SCANNER);
        reports.report(bridge, 1L, start.minus(Duration.ofHours(2)));
        assertThrows(ValidationException.class, () -> reports.report(bridge, null, start));
        assertThrows(ValidationException.class, () -> reports.report(bridge, -1L, start));
        assertThrows(ValidationException.class, () -> reports.report(bridge, ScannerAttentionReports.MAX_COUNT + 1, start));
        assertThrows(ValidationException.class, () -> reports.report(bridge, 2L, null), "a count needs its oldest wait");
        assertThrows(ValidationException.class, () -> reports.report(bridge, 2L, start.plus(Duration.ofHours(1))), "in the future");
        assertEquals(Optional.of(new ScanAttentionPort.Waiting(1, start.minus(Duration.ofHours(2)))), reports.waiting(tenant));
    }

    @Test
    void aBridgeClockSlightlyAheadIsReadAsNow() {
        var bridge = scanner(tenant, "scanner-1", true, IntegrationProviderType.SCANNER);
        reports.report(bridge, 1L, start.plus(Duration.ofMinutes(2)));
        assertEquals(Optional.of(new ScanAttentionPort.Waiting(1, start)), reports.waiting(tenant));
    }

    private static final class MutableClock extends Clock {
        private Instant instant;
        MutableClock(Instant instant) { this.instant = instant; }
        void set(Instant value) { instant = value; }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return instant; }
    }

    private static final class Connections implements IntegrationConnectionRepository {
        private final List<IntegrationConnection> values = new ArrayList<>();
        public List<IntegrationConnection> findByTenantId(TenantId t) { return values.stream().filter(v -> v.tenantId().equals(t)).toList(); }
        public Optional<IntegrationConnection> findByTenantIdAndId(TenantId t, IntegrationConnectionId id) { return values.stream().filter(v -> v.tenantId().equals(t) && v.id().equals(id)).findFirst(); }
        public Optional<IntegrationConnection> findEnabledPushSourceByTenantIdAndClientPrincipal(TenantId t, String p) { return values.stream().filter(v -> v.tenantId().equals(t) && v.enabled() && v.providerType() == IntegrationProviderType.PUSH_API && p.equals(v.clientPrincipal())).findFirst(); }
        public Optional<IntegrationConnection> findEnabledScannerSourceByTenantIdAndClientPrincipal(TenantId t, String p) { return values.stream().filter(v -> v.tenantId().equals(t) && v.enabled() && v.providerType() == IntegrationProviderType.SCANNER && p.equals(v.clientPrincipal())).findFirst(); }
        public boolean existsByTenantIdAndNameIgnoreCase(TenantId t, String n, IntegrationConnectionId e) { return false; }
        public boolean existsByTenantIdAndClientPrincipal(TenantId t, String p, IntegrationConnectionId e) { return false; }
        @Override public boolean saveHealth(IntegrationConnection c) { save(c); return true; }
        public void save(IntegrationConnection c) { values.add(c); }
    }
}
