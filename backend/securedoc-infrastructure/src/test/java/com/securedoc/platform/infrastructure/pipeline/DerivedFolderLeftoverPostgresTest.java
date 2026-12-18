package com.securedoc.platform.infrastructure.pipeline;

import com.documentplatform.eraselog.EraseHandlers;
import com.documentplatform.eraselog.EraseLog;
import com.documentplatform.eraselog.EraseReplay;
import com.documentplatform.eraselog.Eraser;
import com.documentplatform.eraselog.testkit.InMemoryEraseLogStore;
import com.documentplatform.eraselog.testkit.InMemoryErasePosition;
import com.securedoc.platform.application.port.out.CaseFieldLock;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.infrastructure.erasure.CaseFieldErasure;
import com.securedoc.platform.infrastructure.erasure.LexaVaultEraseHandlers;
import com.securedoc.platform.infrastructure.erasure.LexaVaultErasures;
import com.securedoc.platform.infrastructure.erasure.SplitLeftoverErasure;
import com.securedoc.platform.infrastructure.erasure.StoredFileErasure;
import com.securedoc.platform.infrastructure.routing.DerivedFolderLeftoverAdapter;
import com.securedoc.platform.infrastructure.storage.LocalStorageProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A split's in-progress file in its folder destination is removed only when the database shows its delivery ended, each
 * through the erase log (one entry and one audit record per file), and a replay after a restore removes it again.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class DerivedFolderLeftoverPostgresTest {
    private static final Duration QUIET = Duration.ofMinutes(12);
    private static final Duration OLD = Duration.ofMinutes(13);

    @TempDir Path work;
    private Path folder;
    private PostgresTestDatabase db;
    private NamedParameterJdbcTemplate jdbc;
    private final TenantId tenant = TenantId.generate();
    private UUID connection;
    private PackageId pkg;
    private final InMemoryEraseLogStore logStore = new InMemoryEraseLogStore();
    private final InMemoryErasePosition position = new InMemoryErasePosition();

    @BeforeEach
    void database() throws Exception {
        folder = Files.createDirectories(work.resolve("splits"));
        db = PostgresTestDatabase.migrated("r27c1left");
        jdbc = db.jdbc();
        TestRows.tenant(jdbc, tenant);
        connection = folderConnection(tenant, folder);
        pkg = PackageId.generate();
        TestRows.packageRow(jdbc, tenant, pkg);
    }

    @AfterEach
    void drop() throws Exception {
        db.close();
    }

    @Test
    void onlyAnOldLeftoverOfAnEndedDeliveryToThisVeryConnectionIsRemoved() throws Exception {
        Path delivered = leftover(delivery("DELIVERED", false), OLD);
        Path attention = leftover(delivery("ATTENTION_REQUIRED", false), OLD);
        Path unconfirmed = leftover(delivery("UNCONFIRMED", false), OLD);
        Path reconciled = leftover(delivery("RECONCILED", false), OLD);

        Path stillGoing = leftover(delivery("RETRY_PENDING", false), OLD);
        Path delivering = leftover(delivery("DELIVERING", false), OLD);
        Path attemptRunning = leftover(delivery("ATTENTION_REQUIRED", true), OLD);
        Path young = leftover(delivery("DELIVERED", false), Duration.ofMinutes(5));
        Path unknown = leftover("derived-" + UUID.randomUUID(), OLD);
        Path otherName = Files.writeString(folder.resolve("derived-1__case.pdf"), "a delivered split");
        age(otherName, OLD);
        // Ended, but sent to another connection that shares the folder name pattern: not this connection's.
        UUID elsewhere = folderConnection(tenant, work.resolve("other"));
        Path notThisConnections = leftover(delivery("DELIVERED", false, elsewhere), OLD);

        Map<TenantId, Integer> removed = adapter().removeLeftovers(QUIET, 100);

        assertEquals(Map.of(tenant, 4), removed);
        for (Path gone : new Path[]{delivered, attention, unconfirmed, reconciled}) assertFalse(Files.exists(gone), gone.toString());
        for (Path kept : new Path[]{stillGoing, delivering, attemptRunning, young, unknown, otherName, notThisConnections}) {
            assertTrue(Files.exists(kept), kept.toString());
        }
        assertEquals(4, logStore.size(), "each in the erase log");
        assertEquals(4, jdbc.queryForObject("select count(*) from audit_records where action = 'FILES_ERASED'"
                + " and resource_type = 'SplitDelivery' and case_id = :pkg",
                Map.of("pkg", pkg.toString()), Integer.class), "one audit record each, under its case");
    }

    @Test
    void aLeftoverThatCameBackWithABackupOfTheFolderIsRemovedByTheReplay() throws Exception {
        Path leftover = leftover(delivery("DELIVERED", false), OLD);
        assertEquals(Map.of(tenant, 1), adapter().removeLeftovers(QUIET, 100));
        assertFalse(Files.exists(leftover));
        Files.writeString(leftover, "part of a made-up split, back from a backup");

        EraseReplay.Report report = replay();
        assertTrue(report.passed(), report.describe());
        assertFalse(Files.exists(leftover), "erased again");
        assertTrue(replay().passed(), "again, harmless");

        // The case's deliveries are gone meanwhile (purged): the record alone still finds the file.
        jdbc.update("delete from derived_delivery_attempts", Map.of());
        jdbc.update("delete from derived_deliveries where package_id = :pkg", Map.of("pkg", pkg.value()));
        Files.writeString(leftover, "back again");
        assertTrue(replay().passed());
        assertFalse(Files.exists(leftover));
    }

    @Test
    void aMissingFolderIsNeverCalledErased() throws Exception {
        leftover(delivery("DELIVERED", false), OLD);
        assertEquals(Map.of(tenant, 1), adapter().removeLeftovers(QUIET, 100));
        Path away = work.resolve("away");
        Files.move(folder, away);
        EraseReplay.Report missing = replay();
        assertFalse(missing.passed());
        assertEquals("LV_SYS_002", missing.handlerCode());
        Files.move(away, folder);
        assertTrue(replay().passed());
    }

    private DerivedFolderLeftoverAdapter adapter() {
        Eraser eraser = new Eraser(new EraseLog(logStore, Clock.systemUTC()), position, handlers());
        LexaVaultErasures erasures = new LexaVaultErasures(eraser, jdbc.getJdbcTemplate(),
                new CaseFieldErasure(jdbc.getJdbcTemplate()), CaseFieldLock.NONE,
                new DataSourceTransactionManager(jdbc.getJdbcTemplate().getDataSource()));
        return new DerivedFolderLeftoverAdapter(jdbc, erasures);
    }

    private EraseHandlers handlers() {
        ProcessingStorageConfigurationRepository none = (ProcessingStorageConfigurationRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ProcessingStorageConfigurationRepository.class}, (p, method, args) -> List.of());
        LocalStorageProperties storage = new LocalStorageProperties();
        storage.setRootPath(work.resolve("storage").toString());
        StoredFileErasure files = new StoredFileErasure(jdbc.getJdbcTemplate().getDataSource(), none, storage);
        return EraseHandlers.of(new LexaVaultEraseHandlers().splitLeftoverEraseHandler(
                new SplitLeftoverErasure(files, jdbc.getJdbcTemplate())));
    }

    private EraseReplay.Report replay() {
        return new EraseReplay(new EraseLog(logStore, Clock.systemUTC()), position, handlers(), Clock.systemUTC()).run();
    }

    @Test
    void aLinkIsNeverFollowedAndALimitStopsTheRun() throws Exception {
        leftover(delivery("DELIVERED", false), OLD);
        leftover(delivery("DELIVERED", false), OLD);
        assertEquals(Map.of(tenant, 1), adapter().removeLeftovers(QUIET, 1));
        try {
            Path target = Files.writeString(work.resolve("outside.txt"), "not ours");
            String id = delivery("DELIVERED", false);
            Path link = Files.createSymbolicLink(folder.resolve(".lexavault-" + id + ".tmp"), target);
            adapter().removeLeftovers(QUIET, 100);
            assertTrue(Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS), "a link is kept");
            assertTrue(Files.exists(target));
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException noLinksHere) {
            // Creating links needs a right Windows does not give every account; the rule is the same.
        }
    }

    private Path leftover(String sourceId, Duration age) throws Exception {
        Path file = Files.writeString(folder.resolve(".lexavault-" + sourceId + ".tmp"), "part of a made-up split");
        age(file, age);
        return file;
    }

    private static void age(Path file, Duration age) throws Exception {
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
    }

    private String delivery(String status, boolean attemptRunning) {
        return delivery(status, attemptRunning, connection);
    }

    /** A made-up split of a made-up document; returns its source derived document id. */
    private String delivery(String status, boolean attemptRunning, UUID destination) {
        UUID document = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO documents (id, tenant_id, package_id, document_type, status, file_name, mime_type,
                                       size_bytes, checksum_algorithm, checksum_value, page_count, created_at,
                                       updated_at, version)
                VALUES (:id, :tenant, :pkg, 'PDF', 'PROCESSED', 'case.pdf', 'application/pdf', 3, 'SHA-256',
                        :sum, 1, now(), now(), 0)
                """, new MapSqlParameterSource("id", document).addValue("tenant", tenant.value())
                .addValue("pkg", pkg.value()).addValue("sum", "a".repeat(64)));
        jdbc.update("""
                INSERT INTO derived_deliveries (id, tenant_id, package_id, source_document_id, export_cycle,
                                                destination_connection_id, page_numbers, source_derived_document_id,
                                                status, attempt_count, retryable, created_at, updated_at)
                VALUES (:id, :tenant, :pkg, :doc, 1, :dest, '1', :source, :status, 1, false, now(), now())
                """, new MapSqlParameterSource("id", id).addValue("tenant", tenant.value()).addValue("pkg", pkg.value())
                .addValue("doc", document).addValue("dest", destination).addValue("source", "derived-" + id)
                .addValue("status", status));
        if (attemptRunning) {
            jdbc.update("""
                    INSERT INTO derived_delivery_attempts (id, derived_delivery_id, attempt_number, connection_id,
                                                           connection_config_version, status, started_at)
                    VALUES (:id, :delivery, 2, :dest, 1, 'STARTED', now())
                    """, new MapSqlParameterSource("id", UUID.randomUUID()).addValue("delivery", id)
                    .addValue("dest", destination));
        }
        return "derived-" + id;
    }

    private UUID folderConnection(TenantId tenant, Path root) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO integration_connections
                    (id, tenant_id, name, purpose, direction, provider_type, authentication_type, timeout_seconds,
                     retry_max_attempts, acknowledgement_mode, enabled, configuration_version, health_status,
                     file_share_root, created_at, updated_at)
                VALUES (:id, :tenant, :name, 'DERIVED_DOCUMENT_DELIVERY', 'OUTBOUND', 'FILE_SHARE', 'NONE', 5, 0,
                        'DURABLE_FILE_WRITE', true, 1, 'UNKNOWN', :root, now(), now())
                """, new MapSqlParameterSource("id", id).addValue("tenant", tenant.value())
                .addValue("name", "Split folder " + id).addValue("root", root.toString()));
        return id;
    }
}
