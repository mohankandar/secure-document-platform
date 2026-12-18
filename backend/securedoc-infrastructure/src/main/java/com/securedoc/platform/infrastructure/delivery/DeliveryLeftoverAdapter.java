package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.application.port.out.DeliveryLeftoverPort;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.infrastructure.erasure.LexaVaultErasures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0097: finds staging folders a killed server left ({@link StagingFolder}). One is removed only when
 * <ul>
 *   <li>its case exists in this database, in that entity (the location may be shared with another installation);</li>
 *   <li>the case's export job is not running, and its processing lease (export without jobs) has run out by the
 *       database's clock;</li>
 *   <li>it holds nothing but document folders with files, and nothing in it was written for the quiet time;</li>
 *   <li>it can be set aside (on Windows not while a file in it is open).</li>
 * </ul>
 * Anything else is kept, and so are the destination check's own test files (no case data). Links are never followed.
 * R27-C2: on every install, in the install's folder when it is there, and in every entity's own main-destination folder.
 */
@Component
public class DeliveryLeftoverAdapter implements DeliveryLeftoverPort {
    private static final Logger log = LoggerFactory.getLogger(DeliveryLeftoverAdapter.class);

    private static final String IDLE_SQL = """
            SELECT EXISTS (SELECT 1 FROM document_packages WHERE id = :packageId AND tenant_id = :tenantId)
               AND NOT EXISTS (SELECT 1 FROM pipeline_jobs
                                WHERE package_id = :packageId AND stage IN ('EXPORT', 'SPLIT_STORE_EXPORT') AND status = 'RUNNING')
               AND NOT EXISTS (SELECT 1 FROM package_processing_leases
                                WHERE package_id = :packageId AND lease_expires_at > clock_timestamp())
            """;

    private final Path root;
    private final NamedParameterJdbcTemplate jdbc;
    private final LexaVaultErasures erasures;
    private final IntegrationConnectionRepository connections;

    @org.springframework.beans.factory.annotation.Autowired
    public DeliveryLeftoverAdapter(LocalDeliveryProperties properties, NamedParameterJdbcTemplate jdbc,
                                   LexaVaultErasures erasures, IntegrationConnectionRepository connections) {
        this.root = Path.of(properties.getOutputPath()).toAbsolutePath().normalize();
        this.jdbc = jdbc;
        this.erasures = erasures;
        this.connections = connections;
    }

    /** The install's folder only. */
    public DeliveryLeftoverAdapter(LocalDeliveryProperties properties, NamedParameterJdbcTemplate jdbc,
                                   LexaVaultErasures erasures) {
        this(properties, jdbc, erasures, null);
    }

    @Override
    public Map<TenantId, Integer> removeLeftovers(Duration quiet, int limit) {
        Map<TenantId, Integer> removed = new HashMap<>();
        Instant quietSince = earlier(databaseTime(), Instant.now()).minus(quiet);
        int total = entityFolders(quietSince, limit, removed);
        if (total >= limit || !Files.isDirectory(root)) return removed;
        for (Path entity : list(root)) {
            if (!StagingFolder.isId(entity.getFileName().toString())) continue;
            TenantId tenantId = TenantId.of(UUID.fromString(entity.getFileName().toString()));
            Optional<Path> staging;
            try {
                staging = StagingFolder.staging(root, tenantId.value());
            } catch (IOException unsure) {
                skipped(unsure);
                continue;
            }
            if (staging.isEmpty()) continue;
            for (Path candidate : list(staging.get())) {
                if (total >= limit) return removed;
                Optional<StagingFolder> folder = StagingFolder.parse(candidate.getFileName().toString());
                if (folder.isPresent() && remove(tenantId, staging.get(), candidate, folder.get(), quietSince)) {
                    total++;
                    removed.merge(tenantId, 1, Integer::sum);
                }
            }
        }
        return removed;
    }

    /**
     * R27-C2: the same in each entity's own main-destination folder (switched on or off), under the same rules; each
     * removal is logged with the main destination it was in.
     */
    private int entityFolders(Instant quietSince, int limit, Map<TenantId, Integer> removed) {
        if (connections == null) return 0;
        int total = 0;
        for (IntegrationConnection c : connections.findFolderConnections()) {
            if (!c.isMainDestinationFolder()) continue;
            Optional<Path> folder = MainDestinationFolders.parse(c.fileShareRoot());
            if (folder.isEmpty()) continue;
            Optional<Path> staging;
            try {
                staging = StagingFolder.stagingIn(folder.get());
            } catch (IOException unsure) {
                skipped(unsure);
                continue;
            }
            if (staging.isEmpty()) continue;
            for (Path candidate : list(staging.get())) {
                if (total >= limit) return total;
                Optional<StagingFolder> found = StagingFolder.parse(candidate.getFileName().toString());
                if (found.isPresent() && remove(c.tenantId(), c.id().value(), staging.get(), candidate, found.get(), quietSince)) {
                    total++;
                    removed.merge(c.tenantId(), 1, Integer::sum);
                }
            }
        }
        return total;
    }

    private boolean remove(TenantId tenantId, Path staging, Path candidate, StagingFolder folder, Instant quietSince) {
        return remove(tenantId, null, staging, candidate, folder, quietSince);
    }

    /** @param connectionId the entity's own folder's main destination, or null for the install's folder */
    private boolean remove(TenantId tenantId, UUID connectionId, Path staging, Path candidate, StagingFolder folder,
                           Instant quietSince) {
        try {
            if (!isOwnAndQuiet(candidate, quietSince) || !isIdle(tenantId, folder)) return false;
            folder.setAside(staging);
            ErasurePort.Reason reason = ErasurePort.Reason.rule("delivery-leftover-sweep");
            return connectionId == null ? erasures.eraseDeliveryLeftover(tenantId, folder, reason)
                    : erasures.eraseEntityFolderLeftover(tenantId, connectionId, folder, reason);
        } catch (IOException | RuntimeException e) {
            log.warn("DELIVERY_LEFTOVER_NOT_REMOVED package={} cycle={} type={}", folder.packageId(), folder.exportCycle(),
                    e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean isIdle(TenantId tenantId, StagingFolder folder) {
        return Boolean.TRUE.equals(jdbc.queryForObject(IDLE_SQL, new MapSqlParameterSource("packageId", folder.packageId())
                .addValue("tenantId", tenantId.value()), Boolean.class));
    }

    /** Real folders named by a document's id with regular files in them, and none of it written since. */
    private static boolean isOwnAndQuiet(Path folder, Instant quietSince) throws IOException {
        if (!isQuietFolder(folder, quietSince)) return false;
        for (Path document : StagingFolder.children(folder)) {
            if (!StagingFolder.isId(document.getFileName().toString()) || !isQuietFolder(document, quietSince)) return false;
            for (Path file : StagingFolder.children(document)) {
                Optional<BasicFileAttributes> found = StagingFolder.look(file);
                if (found.isEmpty() || !found.get().isRegularFile() || !isBefore(found.get(), quietSince)) return false;
            }
        }
        return true;
    }

    private static boolean isQuietFolder(Path path, Instant quietSince) throws IOException {
        Optional<BasicFileAttributes> found = StagingFolder.look(path);
        return found.isPresent() && StagingFolder.isRealFolder(found.get()) && isBefore(found.get(), quietSince);
    }

    private static boolean isBefore(BasicFileAttributes attributes, Instant time) {
        return attributes.lastModifiedTime().toInstant().isBefore(time);
    }

    private Instant databaseTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Map.of(), Timestamp.class).toInstant();
    }

    private static Instant earlier(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    private static List<Path> list(Path folder) {
        try {
            return StagingFolder.children(folder);
        } catch (IOException unreadable) {
            skipped(unreadable);
            return List.of();
        }
    }

    private static void skipped(IOException e) {
        log.warn("DELIVERY_LEFTOVER_FOLDER_SKIPPED type={}", e.getClass().getSimpleName());
    }
}
