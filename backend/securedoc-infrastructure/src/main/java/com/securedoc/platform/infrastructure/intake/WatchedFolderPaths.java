package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.WatchedFolderPathRule;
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
 * Task 0274: where an entity's own watched folder may be. Fail closed:
 * <ul>
 *   <li>it is inside one of the bases set at install ({@code securedoc.intake.watched-folder.allowed-roots}), never a
 *   base itself; with no base, no entity may set a folder;</li>
 *   <li>no part of it below the base is a link or a junction;</li>
 *   <li>it is not inside, and does not hold, the installed folder or another entity's folder.</li>
 * </ul>
 * A refusal is a short reason; it never repeats the path.
 */
public final class WatchedFolderPaths implements WatchedFolderPathRule {

    public static final String NO_BASE = "an entity's own watched folder is not set up on this install";
    public static final String NOT_A_PATH = "not a folder path";
    public static final String OUTSIDE = "the folder must be inside a base folder set for this install";
    public static final String A_BASE = "the folder must be a folder inside the base, not the base itself";
    public static final String LINK = "the folder path may not go through a link";
    public static final String SHARED = "the folder overlaps another watched folder";

    private final WatchedFolderProperties properties;
    private final IntegrationConnectionRepository connections;

    public WatchedFolderPaths(WatchedFolderProperties properties, IntegrationConnectionRepository connections) {
        this.properties = Objects.requireNonNull(properties);
        this.connections = Objects.requireNonNull(connections);
    }

    @Override
    public Optional<String> refusal(TenantId tenantId, IntegrationConnectionId connectionId, String path) {
        List<Path> others = new ArrayList<>();
        if (properties.isEnabled()) parse(properties.getRootPath()).ifPresent(others::add);
        for (IntegrationConnection other : connections.findEnabledWatchedFolders()) {
            if (other.id().equals(connectionId)) continue;
            if (other.fileShareRoot() != null && !other.fileShareRoot().isBlank()) parse(other.fileShareRoot()).ifPresent(others::add);
        }
        return refusal(path, bases(), others);
    }

    /** The bases set at install, normalised; one that is not a path is left out. */
    public List<Path> bases() {
        List<Path> bases = new ArrayList<>();
        for (String base : properties.getAllowedRoots()) {
            if (base != null && !base.isBlank()) parse(base).ifPresent(bases::add);
        }
        return bases;
    }

    /** The rule itself, for a path, the bases and every other watched folder. */
    public static Optional<String> refusal(String path, List<Path> bases, List<Path> others) {
        if (bases.isEmpty()) return Optional.of(NO_BASE);
        Optional<Path> parsed = path == null || path.isBlank() ? Optional.empty() : parse(path);
        if (parsed.isEmpty()) return Optional.of(NOT_A_PATH);
        Path folder = parsed.get();
        Path base = bases.stream().filter(folder::startsWith).findFirst().orElse(null);
        if (base == null) return Optional.of(OUTSIDE);
        if (bases.stream().anyMatch(folder::equals)) return Optional.of(A_BASE);
        if (throughALink(base, folder)) return Optional.of(LINK);
        for (Path other : others) {
            if (folder.startsWith(other) || other.startsWith(folder)) return Optional.of(SHARED);
        }
        return Optional.empty();
    }

    /** The path, absolute and normalised; empty when it is not a path or climbs out with "..". */
    public static Optional<Path> parse(String value) {
        try {
            if (value.contains("..")) return Optional.empty();
            return Optional.of(Paths.get(value.trim()).toAbsolutePath().normalize());
        } catch (RuntimeException notAPath) {
            return Optional.empty();
        }
    }

    /** True when a part of the folder below its base is a link, or resolves somewhere else (a junction). */
    static boolean throughALink(Path base, Path folder) {
        Path step = base;
        for (Path part : base.relativize(folder)) {
            step = step.resolve(part);
            if (!Files.exists(step, LinkOption.NOFOLLOW_LINKS)) return false; // not made yet: nothing to follow
            if (Files.isSymbolicLink(step)) return true;
            try {
                if (!sameFile(step.toRealPath(), step.toRealPath(LinkOption.NOFOLLOW_LINKS))) return true;
            } catch (IOException unreadable) {
                return true;
            }
        }
        return false;
    }

    private static boolean sameFile(Path a, Path b) {
        return a.toString().equalsIgnoreCase(b.toString());
    }
}
