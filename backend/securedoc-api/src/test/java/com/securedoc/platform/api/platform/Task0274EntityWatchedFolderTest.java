package com.securedoc.platform.api.platform;

import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.watched.IntakeObservation;
import com.securedoc.platform.application.intake.watched.WatchedFolderIntakeService;
import com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.port.out.IntakeObservationRepository;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.WatchedFolderLeasePort;
import com.securedoc.platform.application.port.out.WatchedFolderSettingsRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import com.securedoc.platform.infrastructure.intake.LocalWatchedFolderSourceAdapter;
import com.securedoc.platform.infrastructure.intake.WatchedFolderPaths;
import com.securedoc.platform.infrastructure.intake.WatchedFolderProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0274 (owner 7 Dec, R11-4): each entity's own watched folder. Two entities, two folders, two servers sharing one
 * lease store: each folder is read once, by its own actor, under its own lease; another entity's folder is never reached;
 * a refused path is not read; with the switch off nothing of this runs.
 */
class Task0274EntityWatchedFolderTest {

    @TempDir
    Path temp;

    private final TenantId north = TenantId.generate();
    private final TenantId south = TenantId.generate();
    private final MemoryLeases leases = new MemoryLeases();
    private final MemoryObservations observations = new MemoryObservations();
    private final List<IntegrationConnection> stored = new CopyOnWriteArrayList<>();
    private WatchedFolderProperties properties;
    private Path base;
    private IntegrationConnection northFolder;
    private IntegrationConnection southFolder;

    @BeforeEach
    void folders() throws IOException {
        base = Files.createDirectories(temp.resolve("entities"));
        properties = new WatchedFolderProperties();
        properties.setPerEntity(true);
        properties.setAllowedRoots(new ArrayList<>(List.of(base.toString())));
        properties.setRootPath(temp.resolve("installed").toString());
        northFolder = folder(north, "north", true);
        southFolder = folder(south, "south", true);
        Files.createDirectories(base.resolve("north").resolve("drop-a"));
        Files.createDirectories(base.resolve("south").resolve("drop-b"));
        Files.createDirectories(base.resolve("south").resolve("drop-c"));
    }

    @Test
    void twoServers_eachFolderIsReadOnce_underItsOwnLease_andTheOtherServerStandsBy() {
        EntityWatchedFolderScheduler one = server("node-1");
        EntityWatchedFolderScheduler two = server("node-2");
        one.scheduledScan();
        two.scheduledScan();

        EntityWatchedFolderStatus northOnOne = one.status(north).getFirst();
        assertEquals("SUCCESS", northOnOne.lastOutcome());
        assertEquals(1, northOnOne.lastResult().discovered());
        assertEquals(1, northOnOne.lastResult().waitingForTrigger(), "no trigger file yet: it waits");
        assertEquals(2, one.status(south).getFirst().lastResult().discovered());
        assertEquals("STANDBY", two.status(north).getFirst().role());
        assertEquals("STANDBY", two.status(south).getFirst().role());
        assertEquals(Set.of(EntityWatchedFolderScheduler.LEASE_PREFIX + northFolder.id(),
                EntityWatchedFolderScheduler.LEASE_PREFIX + southFolder.id()), leases.held.keySet(), "one lease per folder");

        // Each drop is recorded under its own entity and folder key, never by its folder name.
        String northKey = WatchedFolderSettingsService.connectionFolder(northFolder.id().value());
        assertTrue(observations.saved.stream().filter(o -> o.tenantId().equals(north))
                .allMatch(o -> o.sourceReference().startsWith(northKey + "/")), observations.saved.toString());
        assertEquals(1, observations.saved.stream().filter(o -> o.tenantId().equals(north)).count());
        assertEquals(2, observations.saved.stream().filter(o -> o.tenantId().equals(south)).count());
        assertTrue(observations.saved.stream().noneMatch(o -> o.sourceReference().contains("drop-")));

        // The first server stops; once its leases run out the second takes each folder over with a newer token.
        leases.expireAll();
        two.scheduledScan();
        assertEquals("ACTIVE", two.status(north).getFirst().role());
        assertEquals(2L, leases.held.get(EntityWatchedFolderScheduler.LEASE_PREFIX + northFolder.id()).fencingToken());
        assertTrue(leases.held.values().stream().allMatch(l -> l.ownerId().startsWith("node-2/")));
    }

    @Test
    void eachFolderHasItsOwnActor_theSameOnEveryServer() {
        AuthenticatedPrincipal a = EntityWatchedFolderScheduler.systemPrincipal(northFolder);
        assertEquals(a.actorId(), EntityWatchedFolderScheduler.systemPrincipal(northFolder).actorId());
        assertNotEquals(a.actorId(), EntityWatchedFolderScheduler.systemPrincipal(southFolder).actorId());
        assertEquals(north, a.tenantId());
    }

    @Test
    void switchOff_nothingOfThisRuns() {
        properties.setPerEntity(false);
        EntityWatchedFolderScheduler one = server("node-1");
        one.scheduledScan();
        assertTrue(leases.held.isEmpty());
        assertTrue(observations.saved.isEmpty());
        assertEquals("NEVER_RUN", one.status(north).getFirst().lastOutcome());
        assertFalse(one.status(north).getFirst().perEntitySwitchOn());
        assertThrows(ValidationException.class, () -> one.scanManual(person(north), northFolder.id(), CorrelationId.generate()));
    }

    @Test
    void aPersonScansOnlyTheirOwnEntitysFolder() {
        EntityWatchedFolderScheduler one = server("node-1");
        assertEquals(1, one.scanManual(person(north), northFolder.id(), CorrelationId.generate()).discovered());
        assertThrows(NotFoundException.class, () -> one.scanManual(person(north), southFolder.id(), CorrelationId.generate()),
                "another entity's folder is not found");
        assertTrue(one.status(north).stream().noneMatch(s -> s.connectionId().equals(southFolder.id().value().toString())));
    }

    @Test
    void aFolderWhosePathIsRefusedIsNotRead_andItsStatusSaysWhy() throws IOException {
        Path elsewhere = Files.createDirectories(temp.resolve("not-a-base").resolve("x"));
        IntegrationConnection moved = IntegrationConnection.create(TenantId.generate(), "Folder", null,
                IntegrationPurpose.INGESTION_SOURCE, IntegrationDirection.INBOUND, IntegrationProviderType.WATCHED_FOLDER,
                IntegrationAuthenticationType.NONE, null, null, elsewhere.toString(), null, null, null, null, null, null, null,
                IntegrationAcknowledgementMode.NONE, true, Instant.now());
        stored.add(moved); // stored as it was before the rule (the rule is checked again before every scan)
        Files.createDirectories(temp.resolve("not-a-base").resolve("x").resolve("drop"));
        EntityWatchedFolderScheduler one = server("node-1");
        one.scheduledScan();
        EntityWatchedFolderStatus status = one.status(moved.tenantId()).getFirst();
        assertEquals(EntityWatchedFolderScheduler.REFUSED, status.lastOutcome());
        assertEquals(WatchedFolderPaths.OUTSIDE, status.refusal());
        assertFalse(leases.held.containsKey(EntityWatchedFolderScheduler.LEASE_PREFIX + moved.id()));
        assertTrue(observations.saved.stream().noneMatch(o -> o.tenantId().equals(moved.tenantId())));
        assertThrows(ValidationException.class, () -> one.scanManual(person(moved.tenantId()), moved.id(), CorrelationId.generate()));
    }

    @Test
    void savingAWatchedFolderChecksItsPath_theErrorNeverRepeatsIt() {
        IntegrationConnectionService service = connections();
        String outside = temp.resolve("somewhere-else").toString();
        ValidationException refused = assertThrows(ValidationException.class, () -> service.create(south, ActorId.generate(),
                CorrelationId.generate(), input(outside)));
        assertEquals("fileShareRoot: " + WatchedFolderPaths.OUTSIDE, refused.getMessage());
        assertFalse(refused.getMessage().contains(outside));
        assertThrows(ValidationException.class, () -> service.create(south, ActorId.generate(), CorrelationId.generate(),
                input(base.resolve("north").toString())), "another entity's folder");
        assertEquals(base.resolve("west").toString(), service.create(south, ActorId.generate(), CorrelationId.generate(),
                input(base.resolve("west").toString())).fileShareRoot());
        assertNull(service.create(south, ActorId.generate(), CorrelationId.generate(), input(null)).fileShareRoot(),
                "a folder connection without a path is saved as before");
    }

    @Test
    void withoutTheRuleEveryPathIsRefused_failClosed() {
        IntegrationConnectionService plain = new IntegrationConnectionService(repository(), new AuditService(r -> { }));
        assertThrows(ValidationException.class, () -> plain.create(south, ActorId.generate(), CorrelationId.generate(),
                input(base.resolve("west").toString())));
    }

    // --------------------------------------------------------------------------------------------- helpers

    private EntityWatchedFolderScheduler server(String node) {
        PlatformAdminProperties admin = new PlatformAdminProperties();
        admin.setWatchedFolderCoordinationEnabled(true);
        admin.setWatchedFolderNodeId(node);
        AuditService audit = new AuditService(r -> { });
        WatchedFolderIntakeService installed = new WatchedFolderIntakeService(new LocalWatchedFolderSourceAdapter(properties),
                leases, observations, never(com.securedoc.platform.application.port.out.PackageRepository.class),
                never(com.securedoc.platform.application.port.in.CreatePackageUseCase.class),
                never(com.securedoc.platform.application.port.in.UploadDocumentUseCase.class),
                never(com.securedoc.platform.application.port.in.SubmitPackageUseCase.class),
                never(com.securedoc.platform.application.port.out.PackageProcessingDispatcher.class), audit,
                Duration.ofMinutes(15), Duration.ofMinutes(5));
        WatchedFolderSettingsService settings = new WatchedFolderSettingsService(new MemorySettings(), audit, null);
        return new EntityWatchedFolderScheduler(installed, properties, admin, audit, leases, connections(),
                new WatchedFolderPaths(properties, repository()), settings);
    }

    private IntegrationConnectionService connections() {
        return new IntegrationConnectionService(repository(), new AuditService(r -> { }))
                .withWatchedFolderPaths(new WatchedFolderPaths(properties, repository()));
    }

    private IntegrationConnection folder(TenantId tenant, String name, boolean enabled) {
        IntegrationConnection c = IntegrationConnection.create(tenant, "Folder " + name, null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.INBOUND, IntegrationProviderType.WATCHED_FOLDER, IntegrationAuthenticationType.NONE, null,
                null, name == null ? null : base.resolve(name).toString(), null, null, null, null, null, null, null,
                IntegrationAcknowledgementMode.NONE, enabled, Instant.now());
        stored.add(c);
        return c;
    }

    private static IntegrationConnectionService.ConnectionInput input(String path) {
        return new IntegrationConnectionService.ConnectionInput("Folder " + System.nanoTime(), null,
                IntegrationPurpose.INGESTION_SOURCE, IntegrationDirection.INBOUND, IntegrationProviderType.WATCHED_FOLDER,
                IntegrationAuthenticationType.NONE, null, null, path, null, false, null, null, null, null, null, null, null,
                null, null, null, null, IntegrationAcknowledgementMode.NONE, true);
    }

    private static AuthenticatedPrincipal person(TenantId tenant) {
        return AuthenticatedPrincipal.of(ActorId.generate(), tenant, "it-admin", Set.of("TENANT_ADMIN"));
    }

    @SuppressWarnings("unchecked")
    private static <T> T never(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return method.getName().equals("toString") ? "never" : null;
            throw new AssertionError("not expected in this test: " + method.getName());
        });
    }

    private IntegrationConnectionRepository repository() {
        return new IntegrationConnectionRepository() {
            @Override public List<IntegrationConnection> findEnabledWatchedFolders() {
                return stored.stream().filter(IntegrationConnection::enabled)
                        .filter(c -> c.providerType() == IntegrationProviderType.WATCHED_FOLDER).toList();
            }
            @Override public List<IntegrationConnection> findByTenantId(TenantId tenantId) {
                return stored.stream().filter(c -> c.tenantId().equals(tenantId)).toList();
            }
            @Override public Optional<IntegrationConnection> findByTenantIdAndId(TenantId tenantId, IntegrationConnectionId id) {
                return stored.stream().filter(c -> c.tenantId().equals(tenantId) && c.id().equals(id)).findFirst();
            }
            @Override public Optional<IntegrationConnection> findEnabledPushSourceByTenantIdAndClientPrincipal(TenantId t, String c) { return Optional.empty(); }
            @Override public Optional<IntegrationConnection> findEnabledScannerSourceByTenantIdAndClientPrincipal(TenantId t, String c) { return Optional.empty(); }
            @Override public boolean existsByTenantIdAndNameIgnoreCase(TenantId t, String n, IntegrationConnectionId e) { return false; }
            @Override public boolean existsByTenantIdAndClientPrincipal(TenantId t, String c, IntegrationConnectionId e) { return false; }
            @Override public boolean saveHealth(IntegrationConnection connection) { save(connection); return true; }
            @Override public void save(IntegrationConnection connection) {
                stored.removeIf(c -> c.id().equals(connection.id()));
                stored.add(connection);
            }
        };
    }

    /** One lease store for every "server", by name, like watched_folder_leases. */
    private static final class MemoryLeases implements WatchedFolderLeasePort {
        private final Map<String, LeaseSnapshot> held = new HashMap<>();
        private final Set<String> expired = new java.util.HashSet<>();

        @Override public synchronized Optional<LeaseSnapshot> acquireOrRenew(String name, String owner, Duration duration) {
            LeaseSnapshot current = held.get(name);
            Instant now = Instant.now();
            if (current == null || expired.contains(name) || current.ownerId().equals(owner)) {
                long token = current == null ? 1 : current.ownerId().equals(owner) ? current.fencingToken() : current.fencingToken() + 1;
                LeaseSnapshot lease = new LeaseSnapshot(name, owner, token, now, now, now.plus(duration));
                held.put(name, lease);
                expired.remove(name);
                return Optional.of(lease);
            }
            return Optional.empty();
        }
        @Override public synchronized Optional<LeaseSnapshot> current(String name) { return Optional.ofNullable(held.get(name)); }
        @Override public Instant currentTime() { return Instant.now(); }
        @Override public synchronized boolean isCurrent(String name, String owner, long token) {
            if ("single-node".equals(name)) return true;
            LeaseSnapshot lease = held.get(name);
            return lease != null && !expired.contains(name) && lease.ownerId().equals(owner) && lease.fencingToken() == token;
        }
        @Override public synchronized boolean release(String name, String owner, long token) { return held.remove(name) != null; }
        synchronized void expireAll() { expired.addAll(held.keySet()); }
    }

    private static final class MemoryObservations implements IntakeObservationRepository {
        private final List<IntakeObservation> saved = new CopyOnWriteArrayList<>();
        @Override public Optional<IntakeObservation> findByTenantAndSource(TenantId tenantId, String sourceReference) {
            return saved.stream().filter(o -> o.tenantId().equals(tenantId) && o.sourceReference().equals(sourceReference))
                    .reduce((a, b) -> b);
        }
        @Override public void save(IntakeObservation observation) { saved.add(observation); }
        @Override public List<IntakeObservation> findRecentByTenant(TenantId tenantId, int limit) {
            return saved.stream().filter(o -> o.tenantId().equals(tenantId)).toList();
        }
    }

    private static final class MemorySettings implements WatchedFolderSettingsRepository {
        private final Map<String, SensitivityLevel> levels = new HashMap<>();
        @Override public Optional<SensitivityLevel> findSensitivityLevel(TenantId tenantId, String folderKey) {
            return Optional.ofNullable(levels.get(tenantId + "|" + folderKey));
        }
        @Override public void saveSensitivityLevel(TenantId tenantId, String folderKey, SensitivityLevel level, ActorId by, Instant at) {
            levels.put(tenantId + "|" + folderKey, level);
        }
    }
}
