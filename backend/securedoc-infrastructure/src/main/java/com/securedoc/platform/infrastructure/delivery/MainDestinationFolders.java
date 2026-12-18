package com.securedoc.platform.infrastructure.delivery;

import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.MainDestinationFolderRule;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * R27-C2 (design chat 18 Dec 08:29): where an entity's own main-destination folder may be. Fail closed: one entity's
 * documents must never be able to land where another entity's are, or in LexaVault's own folders.
 * <ul>
 *   <li>an absolute path, with no {@code ..};</li>
 *   <li>no part of it that exists is a link or a junction (it is compared after resolving them);</li>
 *   <li>it is not inside, and does not hold, any of LexaVault's own folders (the install's export folder, storage,
 *   the work folder, the installed watched folder), nor any other connection's folder, of any entity.</li>
 * </ul>
 * A refusal is a short reason; it never repeats the path.
 */
public final class MainDestinationFolders implements MainDestinationFolderRule {

    public static final String NOT_A_PATH = "the folder must be a full path, without ..";
    public static final String LINK = "the folder path may not go through a link";
    public static final String LEXAVAULT = "the folder overlaps one of LexaVault's own folders";
    public static final String SHARED = "the folder overlaps another folder LexaVault sends to or reads from";
    public static final String UNREADABLE = "the folder path can't be checked";

    private final List<Path> protectedFolders;
    private final IntegrationConnectionRepository connections;

    /** @param protectedFolders LexaVault's own folders: never inside one, never holding one */
    public MainDestinationFolders(List<Path> protectedFolders, IntegrationConnectionRepository connections) {
        this.protectedFolders = List.copyOf(protectedFolders);
        this.connections = Objects.requireNonNull(connections);
    }

    @Override
    public Optional<String> refusal(TenantId tenantId, IntegrationConnectionId connectionId, String path) {
        List<Path> others = new ArrayList<>();
        for (IntegrationConnection other : connections.findFolderConnections()) {
            if (other.id().equals(connectionId)) continue;
            // A retired main destination's folder stays another entity's (its old cases are there), not this one's.
            if (other.isRetired() && other.tenantId().equals(tenantId)) continue;
            parse(other.fileShareRoot()).ifPresent(others::add);
        }
        return refusal(path, protectedFolders, others);
    }

    /** The rule itself, for a path, LexaVault's own folders and every other connection's folder. */
    public static Optional<String> refusal(String path, List<Path> protectedFolders, List<Path> others) {
        Optional<Path> parsed = parse(path);
        if (parsed.isEmpty()) return Optional.of(NOT_A_PATH);
        Path folder = parsed.get();
        Path real;
        try {
            real = real(folder);
        } catch (IOException unreadable) {
            return Optional.of(UNREADABLE);
        }
        if (!same(real, folder)) return Optional.of(LINK);
        for (Path own : protectedFolders) {
            if (overlaps(real, resolved(own))) return Optional.of(LEXAVAULT);
        }
        for (Path other : others) {
            if (overlaps(real, resolved(other))) return Optional.of(SHARED);
        }
        return Optional.empty();
    }

    /** The path, normalised; empty when it is blank, not absolute, not a path or climbs with "..". */
    public static Optional<Path> parse(String value) {
        if (value == null || value.isBlank() || value.contains("..")) return Optional.empty();
        try {
            Path path = Paths.get(value.trim());
            return path.isAbsolute() ? Optional.of(path.normalize()) : Optional.empty();
        } catch (RuntimeException notAPath) {
            return Optional.empty();
        }
    }

    /**
     * The folder with every link and junction of its existing part resolved; the part not made yet is added as
     * written. A folder that does not exist yet is checked by the nearest folder above it that does.
     */
    static Path real(Path folder) throws IOException {
        Path existing = folder;
        Path rest = null;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            Path name = existing.getFileName();
            rest = rest == null ? name : name.resolve(rest);
            existing = existing.getParent();
        }
        if (existing == null) return folder;
        Path real = existing.toRealPath();
        return rest == null ? real : real.resolve(rest).normalize();
    }

    /** A folder of LexaVault's or another connection's, resolved; one that can't be read is taken as written. */
    private static Path resolved(Path folder) {
        Path normal = folder.toAbsolutePath().normalize();
        try {
            return real(normal);
        } catch (IOException unreadable) {
            return normal;
        }
    }

    /** Inside, the same as, or holding the other folder (case ignored on Windows, as the file system does). */
    static boolean overlaps(Path a, Path b) {
        return a.startsWith(b) || b.startsWith(a);
    }

    private static boolean same(Path a, Path b) {
        return a.equals(b) || a.toString().equalsIgnoreCase(b.toString()) && isWindows();
    }

    private static boolean isWindows() {
        return java.io.File.separatorChar == '\\';
    }
}
