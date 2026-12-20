package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.storage.ProcessingStorageProvider;
import com.securedoc.platform.domain.storage.ProcessingStorageProviderType;
import com.securedoc.platform.infrastructure.storage.LocalStorageProperties;
import com.securedoc.platform.infrastructure.storage.StoredFilesAudit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** After a storage-only restore: stored files that are missing are counted, and files already erased are erased again. */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class StoredFilesAuditPostgresTest {
    @TempDir Path root;
    private com.documentplatform.eraselog.testkit.InMemoryEraseLogStore logStore;

    @Test
    void missingFilesAreCountedAndFilesWhoseRecordSaysErasedAreErasedAtOnce() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("storedfilesaudit")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            TenantId tenant = TenantId.generate();
            PackageId pkg = PackageId.generate();
            UUID document = UUID.randomUUID();
            TestRows.tenant(jdbc, tenant);
            TestRows.packageRow(jdbc, tenant, pkg);
            jdbc.update("""
                    INSERT INTO documents (id, tenant_id, package_id, file_name, mime_type, size_bytes,
                        checksum_algorithm, checksum_value, document_type, status, created_at, updated_at)
                    VALUES (:d, :t, :p, 'a.pdf', 'application/pdf', 1, 'SHA-256', 'x', 'PDF', 'UPLOADED', now(), now())""",
                    new MapSqlParameterSource("d", document).addValue("t", tenant.value()).addValue("p", pkg.value()));
            ProcessingStorageProvider provider = ProcessingStorageProvider.create("test",
                    ProcessingStorageProviderType.LOCAL_FILESYSTEM, root.toString(), UUID.randomUUID(), Instant.now());
            String folder = tenant + "/" + pkg + "/" + document + "/";

            String present = folder + "ORIGINAL/" + UUID.randomUUID();
            write(present);
            stored(jdbc, provider, tenant, present);
            stored(jdbc, provider, tenant, folder + "REDACTED/" + UUID.randomUUID()); // its file is missing
            UUID erased = UUID.randomUUID();
            String back = folder + "REDACTED/" + erased; // erased, then back with the storage's backup
            write(back);
            artifact(jdbc, tenant, document, erased, provider, back);
            UUID erasedAndGone = UUID.randomUUID();
            artifact(jdbc, tenant, document, erasedAndGone, provider, folder + "REDACTED/" + erasedAndGone);

            StoredFilesAudit.Result result = audit(jdbc, provider).run();

            assertEquals(2, result.checked());
            assertEquals(1, result.missing());
            assertEquals(1, result.erasedAgain());
            assertTrue(Files.exists(root.resolve(present)));
            assertFalse(Files.exists(root.resolve(back)), "its record says it was erased");
            assertEquals(1, logStore.size(), "through the erase log");
        }
    }

    @Test
    void aStorageFolderThatIsEmptyIsNotCountedAsMissingFiles() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("storedfilesempty")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            TenantId tenant = TenantId.generate();
            TestRows.tenant(jdbc, tenant);
            ProcessingStorageProvider provider = ProcessingStorageProvider.create("test",
                    ProcessingStorageProviderType.LOCAL_FILESYSTEM, root.toString(), UUID.randomUUID(), Instant.now());
            stored(jdbc, provider, tenant, tenant + "/" + UUID.randomUUID() + "/" + UUID.randomUUID() + "/ORIGINAL/x");

            StoredFilesAudit.Result result = audit(jdbc, provider).run();

            assertEquals(0, result.missing(), "a share that dropped leaves its folder empty: an outage, not lost files");
            assertEquals(1, result.unreachable());
        }
    }

    /**
     * An erase deletes the file and then its record in one transaction. A run that finds the record without its file
     * looks again at the end; by then the record is gone too, so nothing is missing.
     */
    @Test
    void aFileBeingErasedDuringTheRunIsNotCountedAsMissing() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("storedfileserasing")) {
            NamedParameterJdbcTemplate plain = db.jdbc();
            TenantId tenant = TenantId.generate();
            TestRows.tenant(plain, tenant);
            ProcessingStorageProvider provider = ProcessingStorageProvider.create("test",
                    ProcessingStorageProviderType.LOCAL_FILESYSTEM, root.toString(), UUID.randomUUID(), Instant.now());
            String folder = tenant + "/" + UUID.randomUUID() + "/" + UUID.randomUUID() + "/";
            String kept = folder + "ORIGINAL/" + UUID.randomUUID();
            write(kept);
            stored(plain, provider, tenant, kept);
            String beingErased = folder + "REDACTED/" + UUID.randomUUID(); // its file already deleted, record not yet
            stored(plain, provider, tenant, beingErased);
            String lost = folder + "REDACTED/" + UUID.randomUUID(); // record kept, file lost
            stored(plain, provider, tenant, lost);

            NamedParameterJdbcTemplate eraseCommitsBeforeTheSecondLook =
                    new NamedParameterJdbcTemplate(plain.getJdbcTemplate()) {
                        @Override
                        public <T> List<T> queryForList(String sql, org.springframework.jdbc.core.namedparam.SqlParameterSource params,
                                                        Class<T> type) {
                            if (sql.contains("storage_key in (:keys)")) {
                                plain.update("DELETE FROM stored_files WHERE storage_key = :k",
                                        new MapSqlParameterSource("k", beingErased));
                            }
                            return super.queryForList(sql, params, type);
                        }
                    };

            StoredFilesAudit.Result result = audit(eraseCommitsBeforeTheSecondLook, provider).run();

            assertEquals(3, result.checked());
            assertEquals(1, result.missing(), "only the file whose record is still there");
        }
    }

    private void write(String key) throws Exception {
        Path file = root.resolve(key);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "synthetic");
    }

    private static void stored(NamedParameterJdbcTemplate jdbc, ProcessingStorageProvider provider, TenantId tenant,
                               String key) {
        jdbc.update("INSERT INTO stored_files (storage_provider, storage_key, tenant_id, protection, created_at)"
                + " VALUES (:p, :k, :t, 'PLAIN', now())", new MapSqlParameterSource("p", provider.id().toString())
                .addValue("k", key).addValue("t", tenant.value()));
    }

    private static void artifact(NamedParameterJdbcTemplate jdbc, TenantId tenant, UUID document, UUID id,
                                 ProcessingStorageProvider provider, String key) {
        jdbc.update("""
                INSERT INTO artifacts (id, tenant_id, document_id, artifact_type, status, storage_provider,
                    storage_bucket, storage_key, mime_type, size_bytes, checksum_algorithm, checksum_value, created_at,
                    updated_at)
                VALUES (:id, :t, :d, 'REDACTED', 'DELETED', :p, 'b', :k, 'application/pdf', 1, 'SHA-256', 'x', now(),
                    now())""", new MapSqlParameterSource("id", id).addValue("t", tenant.value()).addValue("d", document)
                .addValue("p", provider.id().toString()).addValue("k", key));
    }

    private StoredFilesAudit audit(NamedParameterJdbcTemplate jdbc, ProcessingStorageProvider provider) {
        ProcessingStorageConfigurationRepository configuration = (ProcessingStorageConfigurationRepository)
                Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{ProcessingStorageConfigurationRepository.class}, (p, method, args) -> {
                            if (method.getName().equals("findAllProviders")) return List.of(provider);
                            if (method.getName().equals("findProvider")) return java.util.Optional.of(provider);
                            throw new UnsupportedOperationException(method.getName());
                        });
        var legacy = new LocalStorageProperties();
        legacy.setRootPath(root.resolve("legacy").toString());
        var files = new com.securedoc.platform.infrastructure.erasure.StoredFileErasure(
                jdbc.getJdbcTemplate().getDataSource(), configuration, legacy);
        logStore = new com.documentplatform.eraselog.testkit.InMemoryEraseLogStore();
        var eraser = new com.documentplatform.eraselog.Eraser(
                new com.documentplatform.eraselog.EraseLog(logStore, java.time.Clock.systemUTC()),
                new com.documentplatform.eraselog.testkit.InMemoryErasePosition(),
                com.documentplatform.eraselog.EraseHandlers.of(
                        new com.securedoc.platform.infrastructure.erasure.LexaVaultEraseHandlers()
                                .unrecordedFileEraseHandler(files)));
        var erasures = new com.securedoc.platform.infrastructure.erasure.LexaVaultErasures(eraser,
                jdbc.getJdbcTemplate(),
                new com.securedoc.platform.infrastructure.erasure.CaseFieldErasure(jdbc.getJdbcTemplate()),
                com.securedoc.platform.application.port.out.CaseFieldLock.NONE,
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(
                        jdbc.getJdbcTemplate().getDataSource()));
        return new StoredFilesAudit(configuration, legacy, jdbc, erasures);
    }
}
