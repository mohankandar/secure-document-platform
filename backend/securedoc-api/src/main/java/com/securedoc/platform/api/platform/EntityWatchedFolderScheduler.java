package com.securedoc.platform.api.platform;

import com.securedoc.platform.api.dto.WatchedFolderScanResponse;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.watched.WatchedFolderIntakeService;
import com.securedoc.platform.application.intake.watched.WatchedFolderScanLease;
import com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.port.out.WatchedFolderLeasePort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.infrastructure.intake.LocalWatchedFolderSourceAdapter;
import com.securedoc.platform.infrastructure.intake.WatchedFolderPaths;
import com.securedoc.platform.infrastructure.intake.WatchedFolderProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Task 0274 (owner 7 Dec, R11-4): each entity's own watched folder, set by its IT admin in Admin > Integrations (a
 * WATCHED_FOLDER connection with a folder). Behind {@code securedoc.intake.watched-folder.per-entity} (default off:
 * only the installed folder is read, by {@link WatchedFolderScheduler}, exactly as before).
 * <ul>
 *   <li>Each folder is read by its own actor (derived from the entity and the connection) under its own cluster lease
 *   ({@code watched-folder-intake:<connectionId>}), so the cluster reads each folder once and different servers may
 *   read different folders.</li>
 *   <li>Its path is checked again before every scan ({@link WatchedFolderPaths}); a refused folder is not read.</li>
 *   <li>The licence, the safety stop, the pacing and the source switch apply per folder, as for the installed one.</li>
 *   <li>Status and a manual scan are per folder, and only for the caller's own entity.</li>
 * </ul>
 * Logs name the connection and a reason code; never the path or a drop folder's name.
 */
@Component
public class EntityWatchedFolderScheduler {
    private static final Logger log = LoggerFactory.getLogger(EntityWatchedFolderScheduler.class);
    static final String LEASE_PREFIX = "watched-folder-intake:";
    static final String NOT_CONFIGURED = "NOT_CONFIGURED";
    static final String REFUSED = "REFUSED";
    static final String SWITCHED_OFF = "SWITCHED_OFF";

    private final WatchedFolderIntakeService installed;
    private final WatchedFolderProperties properties;
    private final PlatformAdminProperties platformAdmin;
    private final AuditService auditService;
    private final WatchedFolderLeasePort leasePort;
    private final IntegrationConnectionService connections;
    private final WatchedFolderPaths paths;
    private final WatchedFolderSettingsService settings;
    private final String processInstanceId = UUID.randomUUID().toString();
    private final Map<UUID, FolderState> states = new ConcurrentHashMap<>();
    private volatile long lastScheduledAt = System.nanoTime() - Long.MAX_VALUE / 2;

    /** Task 0293: each folder's trigger file rule (null: every folder as installed). */
    private final com.securedoc.platform.application.intake.watched.trigger.TriggerMappingService mappings;
    private final com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort reader;

    public EntityWatchedFolderScheduler(WatchedFolderIntakeService installed, WatchedFolderProperties properties,
                                        PlatformAdminProperties platformAdmin, AuditService auditService,
                                        WatchedFolderLeasePort leasePort, IntegrationConnectionService connections,
                                        WatchedFolderPaths paths, WatchedFolderSettingsService settings) {
        this(installed, properties, platformAdmin, auditService, leasePort, connections, paths, settings, null, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public EntityWatchedFolderScheduler(WatchedFolderIntakeService installed, WatchedFolderProperties properties,
                                        PlatformAdminProperties platformAdmin, AuditService auditService,
                                        WatchedFolderLeasePort leasePort, IntegrationConnectionService connections,
                                        WatchedFolderPaths paths, WatchedFolderSettingsService settings,
                                        com.securedoc.platform.application.intake.watched.trigger.TriggerMappingService mappings,
                                        com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort reader) {
        this.mappings = mappings;
        this.reader = reader;
        this.installed = installed;
        this.properties = properties;
        this.platformAdmin = platformAdmin;
        this.auditService = auditService;
        this.leasePort = leasePort;
        this.connections = connections;
        this.paths = paths;
        this.settings = settings;
    }

    public boolean switchedOn() {
        return properties.isPerEntity();
    }

    @Scheduled(fixedDelayString = "${securedoc.platform-admin.watched-folder-scan-interval-ms:60000}")
    public void scheduledScan() {
        if (!switchedOn()) return;
        long everyNanos = Math.max(1000L, platformAdmin.getWatchedFolderScanIntervalMs()) * 1_000_000L;
        int slowdown = installed.gate().slowdown();
        if (slowdown > 1 && System.nanoTime() - lastScheduledAt < everyNanos * slowdown - everyNanos / 2) return;
        lastScheduledAt = System.nanoTime();
        List<IntegrationConnection> folders;
        try {
            folders = connections.listEnabledWatchedFolders();
        } catch (RuntimeException unavailable) {
            log.warn("WATCHED_FOLDER_ENTITY_LIST_FAILED reasonCode=CONNECTIONS_UNAVAILABLE exceptionType={}",
                    unavailable.getClass().getSimpleName());
            return;
        }
        for (IntegrationConnection folder : folders) {
            // The source switch (task 0079) is the connection's own, as for every other connection.
            if (!installed.gate().sourceOpen(folder.tenantId(), folder.id().value().toString())) continue;
            try {
                scan(folder, systemPrincipal(folder), CorrelationId.generate(), "SCHEDULED");
            } catch (RuntimeException alreadyRecorded) {
                // scan(...) audited and logged it (code and type only); the next folder is still read.
            }
        }
    }

    /** A person's scan of one of their entity's folders. Another entity's connection is not found. */
    public WatchedFolderScanResponse scanManual(AuthenticatedPrincipal principal, IntegrationConnectionId connectionId,
                                                CorrelationId correlationId) {
        IntegrationConnection folder = connections.get(principal.tenantId(), connectionId);
        if (folder.providerType() != IntegrationProviderType.WATCHED_FOLDER) {
            throw new ValidationException(LvErrorCode.CFG_001, "This connection is not a watched folder");
        }
        if (!switchedOn()) {
            throw new ValidationException(LvErrorCode.CFG_007, "An entity's own watched folder is switched off on this install");
        }
        if (!folder.enabled()) throw new ValidationException(LvErrorCode.CFG_001, "The watched folder is switched off");
        return scan(folder, principal, correlationId, "MANUAL");
    }

    /** The caller's entity's watched folders, each with how it was last read. */
    public List<EntityWatchedFolderStatus> status(TenantId tenantId) {
        List<EntityWatchedFolderStatus> result = new ArrayList<>();
        for (IntegrationConnection folder : connections.list(tenantId)) {
            if (folder.providerType() != IntegrationProviderType.WATCHED_FOLDER) continue;
            FolderState state = states.get(folder.id().value());
            Optional<String> refusal = configured(folder)
                    ? paths.refusal(folder.tenantId(), folder.id(), folder.fileShareRoot()) : Optional.empty();
            result.add(new EntityWatchedFolderStatus(folder.id().value().toString(),
                    WatchedFolderSettingsService.connectionFolder(folder.id().value()), switchedOn(), folder.enabled(),
                    configured(folder), refusal.orElse(null),
                    state == null ? null : state.role, state == null ? null : state.at,
                    state == null ? "NEVER_RUN" : state.outcome, state == null ? null : state.result));
        }
        return result;
    }

    private WatchedFolderScanResponse scan(IntegrationConnection folder, AuthenticatedPrincipal principal,
                                           CorrelationId correlationId, String mode) {
        UUID id = folder.id().value();
        String key = WatchedFolderSettingsService.connectionFolder(id);
        if (!configured(folder)) return note(id, null, NOT_CONFIGURED, mode);
        Optional<String> refusal = paths.refusal(folder.tenantId(), folder.id(), folder.fileShareRoot());
        if (refusal.isPresent()) {
            FolderState before = states.get(id);
            if (before == null || !REFUSED.equals(before.outcome)) {
                log.warn("WATCHED_FOLDER_ENTITY_REFUSED connectionId={} mode={} reasonCode=FOLDER_PATH_REFUSED", id, mode);
            }
            if ("MANUAL".equals(mode)) {
                note(id, null, REFUSED, mode);
                throw new ValidationException(LvErrorCode.CFG_003, "fileShareRoot: " + refusal.get());
            }
            return note(id, null, REFUSED, mode);
        }
        Optional<WatchedFolderScanLease> lease = lease(id);
        if (lease.isEmpty()) return note(id, stateRole(id), stateRole(id), mode);
        if (installed.gate().full()) {
            note(id, "ACTIVE", WatchedFolderScheduler.BUSY, mode);
            if ("MANUAL".equals(mode)) installed.gate().requireSpace();
            return empty(WatchedFolderScheduler.BUSY);
        }
        var stopped = installed.licenceRefusal(folder.tenantId());
        if (stopped.isPresent()) {
            FolderState before = states.get(id);
            if (before == null || !WatchedFolderScheduler.LICENCE_STOPPED.equals(before.outcome)) {
                log.warn("WATCHED_FOLDER_SCAN_STOPPED_BY_LICENCE mode={} connectionId={} reasonCode={} code={}", mode, id,
                        stopped.get().errorCode(), LvErrorCodes.of(stopped.get()).code());
            }
            note(id, "ACTIVE", WatchedFolderScheduler.LICENCE_STOPPED, mode);
            if ("MANUAL".equals(mode)) installed.requireLicence(principal, correlationId);
            return empty(WatchedFolderScheduler.LICENCE_STOPPED);
        }
        Path root = WatchedFolderPaths.parse(folder.fileShareRoot()).orElseThrow();
        // Task 0293: the folder's own trigger file rule, read at each scan (a new version applies to the next scan).
        var rule = mappings == null ? null : mappings.current(folder.tenantId(), key);
        WatchedFolderIntakeService service = installed.forFolder(key,
                rule == null || rule.version() == null ? LocalWatchedFolderSourceAdapter.forRoot(properties, root)
                        : LocalWatchedFolderSourceAdapter.forRoot(properties, root, rule.rule(), rule.version(), reader),
                tenant -> settings.sensitivityLevel(tenant, key));
        try {
            var result = service.scan(principal, correlationId, lease.get());
            var response = new WatchedFolderScanResponse(result.discovered(), result.waitingForTrigger(),
                    result.accepted(), result.rejected(), result.duplicates(), WatchedFolderScanResponse.SCANNED);
            FolderState previous = states.get(id);
            states.put(id, new FolderState("ACTIVE", Instant.now(), "SUCCESS", response));
            boolean activity = result.discovered() > 0 || result.accepted() > 0 || result.rejected() > 0
                    || result.duplicates() > 0;
            if (!"SCHEDULED".equals(mode) || activity) {
                auditService.recordSuccess(principal.tenantId(), principal.actorId(),
                        AuditAction.WATCHED_FOLDER_SCAN_TRIGGERED, "WatchedFolder", key, correlationId,
                        "Watched-folder scan completed: mode=" + mode + ", discovered=" + result.discovered());
                if (WatchedFolderScheduler.worthAnInfoLine(mode, response, previous == null ? null : previous.result)) {
                    log.info("WATCHED_FOLDER_SCAN_COMPLETED mode={} folder={} fencingToken={} discovered={} waiting={} accepted={} rejected={} duplicates={}",
                            mode, key, lease.get().fencingToken(), result.discovered(), result.waitingForTrigger(),
                            result.accepted(), result.rejected(), result.duplicates());
                }
            }
            return response;
        } catch (RuntimeException e) {
            states.put(id, new FolderState("ACTIVE", Instant.now(), "FAILED", null));
            String type = e.getClass().getSimpleName();
            auditService.recordFailure(principal.tenantId(), principal.actorId(), AuditAction.WATCHED_FOLDER_SCAN_TRIGGERED,
                    "WatchedFolder", key, correlationId, "Watched-folder scan failed: " + LvErrorCodes.auditDetail(
                            LvErrorCode.INT_034, "SCAN_FAILED", "mode=" + mode + ", exceptionType=" + type));
            log.warn("WATCHED_FOLDER_SCAN_FAILED mode={} folder={} fencingToken={} reasonCode=SCAN_FAILED exceptionType={}",
                    mode, key, lease.get().fencingToken(), type);
            throw e;
        }
    }

    /** One lease per folder; with coordination off, this server alone reads it (token 0), as for the installed one. */
    private Optional<WatchedFolderScanLease> lease(UUID id) {
        if (!platformAdmin.isWatchedFolderCoordinationEnabled()) {
            role(id, "ACTIVE_SINGLE_NODE");
            return Optional.of(WatchedFolderScanLease.singleNode());
        }
        String node = platformAdmin.getWatchedFolderNodeId();
        if (node == null || node.isBlank()) {
            role(id, NOT_CONFIGURED);
            return Optional.empty();
        }
        String owner = node.trim() + "/" + processInstanceId;
        String name = LEASE_PREFIX + id;
        try {
            Optional<WatchedFolderLeasePort.LeaseSnapshot> before = leasePort.current(name);
            Optional<WatchedFolderLeasePort.LeaseSnapshot> acquired = leasePort.acquireOrRenew(name, owner,
                    Duration.ofMillis(Math.max(1000L, platformAdmin.getWatchedFolderLeaseDurationMs())));
            if (acquired.isEmpty()) {
                role(id, "STANDBY");
                return Optional.empty();
            }
            role(id, "ACTIVE");
            if (before.isPresent() && !owner.equals(before.get().ownerId())
                    && acquired.get().fencingToken() > before.get().fencingToken()) {
                log.info("WATCHED_FOLDER_LEASE_TAKEOVER connectionId={} fencingToken={} priorOwnerPresent=true", id,
                        acquired.get().fencingToken());
            }
            return Optional.of(new WatchedFolderScanLease(name, owner, acquired.get().fencingToken()));
        } catch (RuntimeException unavailable) {
            // Fail closed: never read a folder without the shared lease when coordination is on.
            role(id, "COORDINATION_DEGRADED");
            log.warn("WATCHED_FOLDER_COORDINATION_UNAVAILABLE connectionId={} reasonCode=LEASE_STORE_UNAVAILABLE", id);
            return Optional.empty();
        }
    }

    /** The folder's own actor: the same for the entity and the connection on every server. */
    static AuthenticatedPrincipal systemPrincipal(IntegrationConnection folder) {
        UUID actor = UUID.nameUUIDFromBytes(("lexavault-watched-folder:" + folder.tenantId() + ":" + folder.id())
                .getBytes(StandardCharsets.UTF_8));
        return AuthenticatedPrincipal.of(ActorId.of(actor), folder.tenantId(), "folder:" + folder.id(),
                Set.of("PLATFORM_OPERATIONS_ADMIN"));
    }

    private static boolean configured(IntegrationConnection folder) {
        return folder.fileShareRoot() != null && !folder.fileShareRoot().isBlank();
    }

    private final Map<UUID, String> roles = new ConcurrentHashMap<>();

    private void role(UUID id, String role) {
        roles.put(id, role);
    }

    private String stateRole(UUID id) {
        return roles.getOrDefault(id, "UNKNOWN");
    }

    private WatchedFolderScanResponse note(UUID id, String role, String outcome, String mode) {
        WatchedFolderScanResponse response = empty(outcome);
        states.put(id, new FolderState(role, Instant.now(), outcome, response));
        if ("MANUAL".equals(mode) && !NOT_CONFIGURED.equals(outcome)) {
            log.warn("WATCHED_FOLDER_SCAN_SKIPPED mode={} connectionId={} reasonCode={}", mode, id, outcome);
        }
        return response;
    }

    private static WatchedFolderScanResponse empty(String outcome) {
        return new WatchedFolderScanResponse(0, 0, 0, 0, 0, outcome);
    }

    private record FolderState(String role, Instant at, String outcome, WatchedFolderScanResponse result) {}
}
