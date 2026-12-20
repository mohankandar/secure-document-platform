package com.securedoc.platform.infrastructure.storage;

import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.application.port.out.UnrecordedFileSweepPort;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.erasure.LexaVaultErasures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds files without a record in the processing storage folders: what a crash between writing a file and committing
 * its record leaves. Only LexaVault's own places are looked at: {@code <entity>/<case>/<document>/<kind>/<artifact>}
 * for every artifact kind, originals included, and {@code derived/<case>/cycle-<n>/<document>/<artifact>.pdf} for split
 * redacted copies, and {@code <entity>/<case>/CASE_INSTRUCTIONS/<file>} for replaced case instructions (checked against
 * the case's instructions record, see {@link #sweepInstructions}). A file is removed only when
 * <ul>
 *   <li>its document exists in this database, in that case and entity; or, under {@code <entity>/<case>/}, no document
 *       has its document's id and the case exists in this database in that entity (an upload whose transaction never
 *       committed). A folder shared with another installation never loses that installation's files: its cases are
 *       not in this database;</li>
 *   <li>no artifact record that is not DELETED has its key or its artifact id;</li>
 *   <li>it was last written before the delay.</li>
 * </ul>
 * Links are never followed. Anything unreadable or unexpected is kept.
 */
@Component
public class UnrecordedFileSweepAdapter implements UnrecordedFileSweepPort {
    private static final Logger log = LoggerFactory.getLogger(UnrecordedFileSweepAdapter.class);
    private static final Set<String> KINDS =
            Arrays.stream(ArtifactType.values()).map(Enum::name).collect(Collectors.toUnmodifiableSet());
    private static final Set<String> REDACTED_KINDS =
            Set.of(ArtifactType.REDACTED.name(), ArtifactType.DERIVED_REDACTED.name());
    private static final String INSTRUCTIONS = "CASE_INSTRUCTIONS";
    private static final Pattern CYCLE = Pattern.compile("cycle-\\d+");
    private static final Pattern UUID_NAME =
            Pattern.compile("([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(\\.pdf)?");

    private final ProcessingStorageConfigurationRepository configuration;
    private final NamedParameterJdbcTemplate jdbc;
    private final LexaVaultErasures erasures;

    public UnrecordedFileSweepAdapter(ProcessingStorageConfigurationRepository configuration,
                                      NamedParameterJdbcTemplate jdbc, LexaVaultErasures erasures) {
        this.erasures = erasures;
        this.configuration = configuration;
        this.jdbc = jdbc;
    }

    private static final class Run {
        private final Instant olderThan;
        private final int limit;
        private final Map<TenantId, Removed> removed = new HashMap<>();
        private int total;

        private Run(Instant olderThan, int limit) {
            this.olderThan = olderThan;
            this.limit = limit;
        }

        private boolean full() {
            return total >= limit;
        }
    }

    @Override
    public Map<TenantId, Removed> removeUnrecorded(Instant olderThan, int limit) {
        Run run = new Run(olderThan, limit);
        Set<Path> roots = new HashSet<>();
        configuration.findAllProviders().forEach(p -> roots.add(Path.of(p.rootPath()).toAbsolutePath().normalize()));
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            for (Path first : folders(root)) {
                if (first.getFileName().toString().equals("derived")) {
                    sweepDerived(run, root, first);
                    continue;
                }
                UUID tenantId = id(first);
                if (tenantId == null) continue;
                for (Path pkg : folders(first)) {
                    for (Path document : folders(pkg)) {
                        if (run.full()) return run.removed;
                        if (document.getFileName().toString().equals(INSTRUCTIONS)) {
                            sweepInstructions(run, tenantId, id(pkg), oldFiles(run, document));
                            continue;
                        }
                        List<Path> files = new ArrayList<>();
                        for (Path kind : folders(document)) {
                            String name = kind.getFileName().toString();
                            if (KINDS.contains(name)) {
                                files.addAll(oldFiles(run, kind));
                            }
                        }
                        sweepDocument(run, root, tenantId, id(pkg), id(document), files);
                    }
                }
            }
        }
        return run.removed;
    }

    private void sweepDerived(Run run, Path root, Path derived) {
        for (Path pkg : folders(derived)) {
            for (Path cycle : folders(pkg)) {
                if (!CYCLE.matcher(cycle.getFileName().toString()).matches()) continue;
                for (Path document : folders(cycle)) {
                    if (run.full()) return;
                    sweepDocument(run, root, null, id(pkg), id(document), oldFiles(run, document));
                }
            }
        }
    }

    private void sweepDocument(Run run, Path root, UUID tenantId, UUID packageId, UUID documentId, List<Path> files) {
        if (files.isEmpty() || packageId == null || documentId == null) return;
        MapSqlParameterSource params = new MapSqlParameterSource("documentId", documentId)
                .addValue("packageId", packageId)
                .addValue("ids", files.stream().map(UnrecordedFileSweepAdapter::id).toList());
        List<UUID> owner = jdbc.queryForList("SELECT tenant_id FROM documents WHERE id = :documentId"
                + " AND package_id = :packageId", params, UUID.class);
        if (owner.isEmpty() && tenantId != null && neverCommitted(tenantId, packageId, documentId)) {
            owner = List.of(tenantId);
        }
        if (owner.size() != 1 || (tenantId != null && !owner.get(0).equals(tenantId))) return;
        Set<String> keys = new HashSet<>();
        Set<UUID> ids = new HashSet<>();
        jdbc.query("SELECT id, storage_key FROM artifacts WHERE (document_id = :documentId"
                        + " OR id IN (:ids)) AND status <> 'DELETED'",
                params, rs -> {
                    ids.add(rs.getObject("id", UUID.class));
                    keys.add(rs.getString("storage_key"));
                });
        for (Path file : files) {
            if (run.full()) return;
            String key = root.relativize(file).toString().replace('\\', '/');
            if (keys.contains(key) || ids.contains(id(file))) continue;
            try {
                // Task 0060: through the erase log.
                erasures.eraseUnrecorded(TenantId.of(owner.get(0)), packageId, documentId, id(file),
                        ErasurePort.Reason.rule("unrecorded-file-sweep"));
            } catch (RuntimeException e) {
                log.warn("UNRECORDED_FILE_NOT_REMOVED document={} type={}", documentId, e.getClass().getSimpleName());
                continue;
            }
            run.total++;
            run.removed.merge(TenantId.of(owner.get(0)), counted(tenantId == null ? null : file.getParent()),
                    Removed::plus);
        }
    }

    /**
     * {@code <entity>/<case>/CASE_INSTRUCTIONS/<file>}: a file the case's instructions record does not point to (left
     * when the instructions were changed and the old file could not be deleted, or by a crash before the record was
     * saved). Only for a case of this database, in that entity.
     */
    private void sweepInstructions(Run run, UUID tenantId, UUID packageId, List<Path> files) {
        if (files.isEmpty() || packageId == null) return;
        MapSqlParameterSource params = new MapSqlParameterSource("packageId", packageId).addValue("tenantId", tenantId);
        if (jdbc.queryForList("SELECT 1 FROM document_packages WHERE id = :packageId AND tenant_id = :tenantId",
                params, Integer.class).isEmpty()) {
            return;
        }
        Set<UUID> recorded = new HashSet<>(jdbc.queryForList("SELECT file_id FROM case_instructions"
                + " WHERE package_id = :packageId AND tenant_id = :tenantId", params, UUID.class));
        for (Path file : files) {
            if (run.full()) return;
            if (recorded.contains(id(file))) continue;
            try {
                erasures.eraseUnrecordedInstructions(TenantId.of(tenantId), packageId, id(file),
                        ErasurePort.Reason.rule("unrecorded-file-sweep"));
            } catch (RuntimeException e) {
                log.warn("UNRECORDED_FILE_NOT_REMOVED case={} type={}", packageId, e.getClass().getSimpleName());
                continue;
            }
            run.total++;
            run.removed.merge(TenantId.of(tenantId), new Removed(1, 0, 0), Removed::plus);
        }
    }

    /** No document has this id anywhere, and its case is this database's, in this entity. */
    private boolean neverCommitted(UUID tenantId, UUID packageId, UUID documentId) {
        MapSqlParameterSource params = new MapSqlParameterSource("documentId", documentId)
                .addValue("packageId", packageId).addValue("tenantId", tenantId);
        Integer found = jdbc.queryForObject("SELECT (SELECT count(*) FROM documents WHERE id = :documentId) = 0"
                + " AND EXISTS (SELECT 1 FROM document_packages WHERE id = :packageId AND tenant_id = :tenantId)"
                + " AS never_committed", params, (rs, n) -> rs.getBoolean(1) ? 1 : 0);
        return found != null && found == 1;
    }

    /** A split copy ({@code derived/}, no kind folder) is a redacted file. */
    private static Removed counted(Path kindFolder) {
        String kind = kindFolder == null ? ArtifactType.DERIVED_REDACTED.name() : kindFolder.getFileName().toString();
        if (ArtifactType.ORIGINAL.name().equals(kind)) return new Removed(0, 0, 1);
        return REDACTED_KINDS.contains(kind) ? new Removed(0, 1, 0) : new Removed(1, 0, 0);
    }

    private static List<Path> oldFiles(Run run, Path folder) {
        return list(folder).stream().filter(file -> {
            try {
                return id(file) != null && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        && Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toInstant()
                                .isBefore(run.olderThan);
            } catch (IOException unreadable) {
                return false;
            }
        }).toList();
    }

    private static List<Path> folders(Path folder) {
        return list(folder).stream().filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).toList();
    }

    private static List<Path> list(Path folder) {
        List<Path> found = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            entries.forEach(found::add);
        } catch (IOException | DirectoryIteratorException unreadable) {
            log.warn("UNRECORDED_FILE_SWEEP_FOLDER_SKIPPED type={}", unreadable.getClass().getSimpleName());
            return List.of();
        }
        return found;
    }

    private static UUID id(Path path) {
        Matcher name = UUID_NAME.matcher(path.getFileName().toString());
        return name.matches() ? UUID.fromString(name.group(1)) : null;
    }
}
