package com.securedoc.platform.infrastructure.erasure;

import com.documentplatform.eraselog.EraseEntry;
import com.documentplatform.eraselog.EraseHandler;
import com.documentplatform.eraselog.EraseHandlerException;
import com.documentplatform.eraselog.EraseRequest;
import com.securedoc.platform.infrastructure.routing.DerivedDestinationDeliveryAdapter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * R27-C1: erases a split's in-progress file ({@code .lexavault-<split's id>.tmp}) that a killed server left in its folder
 * destination. The record holds the destination connection and the split's id, so a replay after a restore finds the
 * file also when the case is gone. A destination that is no folder destination of the entity in this database any more
 * has no place to look at: nothing to erase. A folder destination that is not there says nothing about its files and is a
 * failure, never "gone". Only a regular file is erased; links are never followed.
 */
@Component
public class SplitLeftoverErasure {
    private static final String ROOT_SQL = """
            SELECT file_share_root FROM integration_connections
             WHERE id = ? AND tenant_id = ? AND provider_type = 'FILE_SHARE' AND file_share_root IS NOT NULL
            """;

    private final StoredFileErasure files;
    private final JdbcTemplate jdbc;

    public SplitLeftoverErasure(StoredFileErasure files, JdbcTemplate jdbc) {
        this.files = Objects.requireNonNull(files);
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    /** Before anything is logged: an id of LexaVault's form, and a place that can be looked at. */
    void check(EraseRequest request) {
        EraseRecord.SplitDelivery.of(request);
        StoredFileErasure.guarded(() -> file(request));
    }

    EraseHandler.Applied erase(EraseEntry entry, EraseHandler.Context context) {
        EraseRecord.SplitDelivery split = EraseRecord.SplitDelivery.of(entry.request());
        return files.inTransaction(context, c -> {
            Optional<Path> file = file(entry.request());
            boolean erased = file.isPresent() && delete(file.get());
            StoredFileErasure.audit(c, entry, "SplitDelivery", split.deliveryId().toString(), split.packageId());
            return erased ? EraseHandler.Applied.ERASED : EraseHandler.Applied.ALREADY_GONE;
        });
    }

    /** One that is there came back with a backup of the folder only; its erasure is finished here. */
    EraseHandler.Verified verify(EraseEntry entry) {
        return StoredFileErasure.guarded(() -> {
            Optional<Path> file = file(entry.request());
            if (file.isEmpty()) return EraseHandler.Verified.GONE;
            delete(file.get());
            return Files.exists(file.get(), LinkOption.NOFOLLOW_LINKS)
                    ? EraseHandler.Verified.READABLE : EraseHandler.Verified.GONE;
        });
    }

    private Optional<Path> file(EraseRequest request) throws IOException {
        EraseRecord.SplitDelivery split = EraseRecord.SplitDelivery.of(request);
        List<String> roots = jdbc.queryForList(ROOT_SQL, String.class, split.connectionId(), request.entity());
        if (roots.isEmpty()) return Optional.empty();
        Path root = Path.of(roots.get(0)).toAbsolutePath().normalize();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new EraseHandlerException(StoredFileErasure.STORAGE_UNAVAILABLE, "the folder destination is not available");
        }
        return Optional.of(root.resolve(DerivedDestinationDeliveryAdapter.LEFTOVER_PREFIX + split.sourceId()
                + DerivedDestinationDeliveryAdapter.LEFTOVER_SUFFIX));
    }

    /** Deletes the file if it is a regular one; false when nothing is there. Anything else in its place is refused. */
    private static boolean delete(Path file) throws IOException {
        BasicFileAttributes found;
        try {
            found = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException gone) {
            return false;
        }
        if (!found.isRegularFile()) throw new EraseHandlerException("LV_ERASE_PATH_REFUSED", "not a regular file in its place");
        return Files.deleteIfExists(file);
    }
}
