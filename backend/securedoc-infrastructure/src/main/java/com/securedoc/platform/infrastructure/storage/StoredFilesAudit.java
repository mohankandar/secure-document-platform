package com.securedoc.platform.infrastructure.storage;

import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.erasure.LexaVaultErasures;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Compares the stored files with their records, for a storage restored apart from the database.
 *
 * <p>A record whose file is not there is counted: the file is lost, and IT restores it or the case is redone. A file whose
 * record says it was erased is erased again at once, through the erase log: a backup of the storage must never bring
 * back what was erased. A storage folder that is missing or empty is counted as not reachable and its records are not
 * checked: a share that dropped leaves its mount point empty, and that is an outage, not lost files.
 *
 * <p>A file found missing is looked at again at the end of the run, and counted only when its record is still there and
 * its file still is not: an erase deletes the file and then its record in one transaction, so a run that reads between
 * the two would otherwise report a lost file for a day.
 *
 * <p>Read in batches by key, so a large store is never loaded at once. Counts only; never a file name or a key.
 */
@Component
public class StoredFilesAudit {
    static final int BATCH = 500;
    /** Missing keys kept per run for the second look; any beyond are counted at once (a storage that lost that many is not a race). */
    static final int SECOND_LOOK = 10_000;
    static final String RULE = "stored-file-erased-before-restore";

    private final ProcessingStorageConfigurationRepository storage;
    private final LocalStorageProperties legacy;
    private final NamedParameterJdbcTemplate jdbc;
    private final LexaVaultErasures erasures;

    public StoredFilesAudit(ProcessingStorageConfigurationRepository storage, LocalStorageProperties legacy,
                            NamedParameterJdbcTemplate jdbc, LexaVaultErasures erasures) {
        this.storage = Objects.requireNonNull(storage);
        this.legacy = Objects.requireNonNull(legacy);
        this.jdbc = Objects.requireNonNull(jdbc);
        this.erasures = Objects.requireNonNull(erasures);
    }

    /** What one check found: records checked, files missing, erased files erased again, storage folders not reachable. */
    public record Result(int checked, int missing, int erasedAgain, int unreachable) {
        public boolean clean() {
            return missing == 0 && unreachable == 0;
        }
    }

    public Result run() {
        int checked = 0;
        int missing = 0;
        int unreachable = 0;
        Map<String, List<String>> secondLook = new LinkedHashMap<>();
        int kept = 0;
        for (String provider : jdbc.getJdbcTemplate().queryForList(
                "select distinct storage_provider from stored_files order by storage_provider", String.class)) {
            Path root = present(root(provider));
            if (root == null) {
                unreachable++;
                continue;
            }
            String after = "";
            while (true) {
                List<String> keys = jdbc.queryForList("""
                        select storage_key from stored_files where storage_provider = :p and storage_key > :after
                         order by storage_key limit :n""",
                        new MapSqlParameterSource("p", provider).addValue("after", after).addValue("n", BATCH), String.class);
                for (String key : keys) {
                    checked++;
                    if (there(root, key)) continue;
                    if (kept < SECOND_LOOK) {
                        secondLook.computeIfAbsent(provider, p -> new ArrayList<>()).add(key);
                        kept++;
                    } else {
                        missing++;
                    }
                }
                if (keys.size() < BATCH) break;
                after = keys.get(keys.size() - 1);
            }
        }
        int erasedAgain = eraseAgain();
        for (var entry : secondLook.entrySet()) missing += stillMissing(entry.getKey(), entry.getValue());
        return new Result(checked, missing, erasedAgain, unreachable);
    }

    /** Of the keys found without a file, those whose record is still there and whose file still is not. */
    private int stillMissing(String provider, List<String> keys) {
        Path root = present(root(provider));
        if (root == null) return 0;
        int missing = 0;
        for (int from = 0; from < keys.size(); from += BATCH) {
            List<String> recorded = jdbc.queryForList("""
                    select storage_key from stored_files where storage_provider = :p and storage_key in (:keys)""",
                    new MapSqlParameterSource("p", provider)
                            .addValue("keys", keys.subList(from, Math.min(from + BATCH, keys.size()))), String.class);
            for (String key : recorded) {
                if (!there(root, key)) missing++;
            }
        }
        return missing;
    }

    private int eraseAgain() {
        int erased = 0;
        UUID after = new UUID(0, 0);
        while (true) {
            List<Erased> batch = jdbc.query("""
                    select a.id, a.tenant_id, d.package_id, a.document_id, a.storage_provider, a.storage_key
                      from artifacts a join documents d on d.id = a.document_id
                     where a.status = 'DELETED' and a.storage_key is not null and a.id > :after
                     order by a.id limit :n""",
                    new MapSqlParameterSource("after", after).addValue("n", BATCH),
                    (rs, n) -> new Erased(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6)));
            for (Erased file : batch) {
                Path root = present(root(file.provider()));
                if (root == null || !there(root, file.key())) continue;
                erasures.eraseUnrecorded(TenantId.of(file.tenant()), file.packageId(), file.documentId(), file.id(),
                        ErasurePort.Reason.rule(RULE));
                erased++;
            }
            if (batch.size() < BATCH) break;
            after = batch.get(batch.size() - 1).id();
        }
        return erased;
    }

    private record Erased(UUID id, UUID tenant, UUID packageId, UUID documentId, String provider, String key) {
    }

    private String root(String provider) {
        if ("local".equalsIgnoreCase(provider)) return legacy.getRootPath();
        try {
            return storage.findProvider(UUID.fromString(provider)).map(p -> p.rootPath()).orElse(null);
        } catch (IllegalArgumentException notAnId) {
            return null;
        }
    }

    /** The folder, when it is there and holds anything; null otherwise. */
    static Path present(String folder) {
        if (folder == null || folder.isBlank()) return null;
        try {
            Path root = Path.of(folder).toAbsolutePath().normalize();
            if (!Files.isDirectory(root)) return null;
            try (Stream<Path> entries = Files.list(root)) {
                return entries.findAny().isPresent() ? root : null;
            }
        } catch (IOException | InvalidPathException unreadable) {
            return null;
        }
    }

    /** A key that leaves the folder is never followed, and counts as not there. */
    private static boolean there(Path root, String key) {
        try {
            Path file = root.resolve(key).normalize();
            return file.startsWith(root) && Files.exists(file, LinkOption.NOFOLLOW_LINKS);
        } catch (InvalidPathException badKey) {
            return false;
        }
    }
}
