package com.securedoc.platform.infrastructure.routing;

import com.securedoc.platform.application.port.out.DeliveryLeftoverPort;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.erasure.LexaVaultErasures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A server killed while it writes a split to a folder destination leaves {@code .lexavault-<id>.tmp} there
 * ({@link DerivedDestinationDeliveryAdapter}). Each such file is removed only when
 * <ul>
 *   <li>its name is a split's in-progress name, and a split of that id was sent to that very connection in this
 *       database, in that entity (a folder may be shared with another connection or installation);</li>
 *   <li>that delivery has ended (DELIVERED, ATTENTION_REQUIRED, UNCONFIRMED or RECONCILED) and no attempt of it is
 *       running;</li>
 *   <li>it is a regular file (links are never followed) and nothing was written to it for the quiet time.</li>
 * </ul>
 * Never by its name alone. Anything else is kept. Each removal goes through the erase log first
 * ({@link LexaVaultErasures#eraseSplitLeftover}: the delivery, the entity and when; no file name, no value), so it is done
 * again after a restore. Nothing about a file is logged but a count and a failure's type.
 */
@Component
public class DerivedFolderLeftoverAdapter implements DeliveryLeftoverPort {
    private static final Logger log = LoggerFactory.getLogger(DerivedFolderLeftoverAdapter.class);

    private static final Pattern LEFTOVER = Pattern.compile(Pattern.quote(DerivedDestinationDeliveryAdapter.LEFTOVER_PREFIX)
            + "(" + DerivedDestinationDeliveryAdapter.LEFTOVER_ID.pattern() + ")"
            + Pattern.quote(DerivedDestinationDeliveryAdapter.LEFTOVER_SUFFIX));

    private static final String FOLDERS_SQL = """
            SELECT tenant_id, id, file_share_root FROM integration_connections
             WHERE purpose = 'DERIVED_DOCUMENT_DELIVERY' AND provider_type = 'FILE_SHARE' AND file_share_root IS NOT NULL
            """;

    private static final String ENDED_SQL = """
            SELECT d.id, d.package_id FROM derived_deliveries d
             WHERE d.tenant_id = :tenantId AND d.destination_connection_id = :connectionId
               AND d.source_derived_document_id = :sourceId
               AND d.status IN ('DELIVERED', 'ATTENTION_REQUIRED', 'UNCONFIRMED', 'RECONCILED')
               AND NOT EXISTS (SELECT 1 FROM derived_delivery_attempts a
                                WHERE a.derived_delivery_id = d.id AND a.status = 'STARTED')
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final LexaVaultErasures erasures;

    public DerivedFolderLeftoverAdapter(NamedParameterJdbcTemplate jdbc, LexaVaultErasures erasures) {
        this.jdbc = jdbc;
        this.erasures = erasures;
    }

    private record Ended(UUID deliveryId, UUID packageId) {
    }

    private record Folder(TenantId tenantId, UUID connectionId, String root) {
    }

    @Override
    public Map<TenantId, Integer> removeLeftovers(Duration quiet, int limit) {
        Map<TenantId, Integer> removed = new HashMap<>();
        Instant quietSince = earlier(databaseTime(), Instant.now()).minus(quiet);
        List<Folder> folders = jdbc.query(FOLDERS_SQL, Map.of(), (rs, n) -> new Folder(
                TenantId.of(rs.getObject("tenant_id", UUID.class)), rs.getObject("id", UUID.class),
                rs.getString("file_share_root")));
        int total = 0;
        for (Folder folder : folders) {
            for (Path candidate : list(folder.root())) {
                if (total >= limit) return removed;
                Matcher name = LEFTOVER.matcher(candidate.getFileName().toString());
                if (!name.matches()) continue;
                if (remove(folder, candidate, name.group(1), quietSince)) {
                    total++;
                    removed.merge(folder.tenantId(), 1, Integer::sum);
                }
            }
        }
        if (total > 0) log.info("DERIVED_FOLDER_LEFTOVERS_REMOVED count={}", total);
        return removed;
    }

    private boolean remove(Folder folder, Path candidate, String sourceId, Instant quietSince) {
        try {
            BasicFileAttributes found = Files.readAttributes(candidate, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!found.isRegularFile() || !found.lastModifiedTime().toInstant().isBefore(quietSince)) return false;
            List<Ended> ended = jdbc.query(ENDED_SQL, new MapSqlParameterSource("tenantId", folder.tenantId().value())
                    .addValue("connectionId", folder.connectionId()).addValue("sourceId", sourceId), (rs, n) -> new Ended(
                    rs.getObject("id", UUID.class), rs.getObject("package_id", UUID.class)));
            if (ended.size() != 1) return false;
            return erasures.eraseSplitLeftover(folder.tenantId(), ended.get(0).packageId(), ended.get(0).deliveryId(),
                    folder.connectionId(), sourceId, ErasurePort.Reason.rule("delivery-leftover-sweep"));
        } catch (IOException | RuntimeException e) {
            log.warn("DERIVED_FOLDER_LEFTOVER_NOT_REMOVED type={}", e.getClass().getSimpleName());
            return false;
        }
    }

    private static List<Path> list(String root) {
        try {
            Path folder = Path.of(root).toAbsolutePath().normalize();
            if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) return List.of();
            try (Stream<Path> entries = Files.list(folder)) {
                return entries.toList();
            }
        } catch (IOException | RuntimeException unreadable) {
            log.warn("DERIVED_FOLDER_LEFTOVER_FOLDER_SKIPPED type={}", unreadable.getClass().getSimpleName());
            return List.of();
        }
    }

    private Instant databaseTime() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Map.of(), Timestamp.class).toInstant();
    }

    private static Instant earlier(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }
}
