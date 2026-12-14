package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.io.RandomAccessStreamCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Task 0144 (REGISTER LV-002): the one folder every working copy of customer content goes to: PDF staging, PDFBox
 * scratch files, decrypted copies, OCR page images, upload and polling copies. It lives inside the protected storage
 * area that IT configures ({@code securedoc.work-folder.path}), is readable by the app's own account only, and has one
 * subfolder per server, so a server emptying its own subfolder at start never touches another server's work.
 *
 * <p>Until {@link #configure} runs (unit tests, tools) the folder is {@code <java.io.tmpdir>/lexavault-work/default}.
 * Nothing here logs a path or a file name.
 */
public final class WorkFolder {

    private static final Logger log = LoggerFactory.getLogger(WorkFolder.class);
    private static volatile Path current;

    private WorkFolder() {}

    /**
     * Sets this server's work folder ({@code root/node}), creates it readable by the app account only, and empties it:
     * at start nothing of this server is in use, so whatever is there was left by a crash.
     *
     * @return how many leftover entries were deleted
     */
    public static synchronized int configure(Path root, String node) throws IOException {
        Path folder = Objects.requireNonNull(root).toAbsolutePath().normalize().resolve(safeName(node));
        createPrivate(root.toAbsolutePath().normalize());
        createPrivate(folder);
        current = folder;
        int removed = sweep(folder, Duration.ZERO, Instant.now());
        log.info("WORK_FOLDER_READY leftoversRemoved={}", removed);
        return removed;
    }

    /** This server's work folder. */
    public static Path current() {
        Path folder = current;
        if (folder != null) return folder;
        synchronized (WorkFolder.class) {
            if (current == null) {
                Path fallback = Path.of(System.getProperty("java.io.tmpdir"), "lexavault-work", "default");
                try {
                    createPrivate(fallback.getParent());
                    createPrivate(fallback);
                } catch (IOException e) {
                    throw new IllegalStateException("The work folder can't be created", e);
                }
                current = fallback;
            }
            return current;
        }
    }

    /** Test seam: forget the configured folder. */
    static synchronized void reset() {
        current = null;
    }

    public static Path newFile(String prefix, String suffix) throws IOException {
        return Files.createTempFile(present(), safePrefix(prefix), suffix);
    }

    public static Path newDirectory(String prefix) throws IOException {
        return Files.createTempDirectory(present(), safePrefix(prefix));
    }

    /** The folder, made again (owner-only) if someone removed it while the server runs. */
    private static Path present() throws IOException {
        Path folder = current();
        if (!Files.isDirectory(folder)) createPrivate(folder);
        return folder;
    }

    /** PDFBox scratch files (decoded streams of an open document) in the work folder instead of the OS temp folder. */
    public static RandomAccessStreamCache.StreamCacheCreateFunction pdfScratch() {
        try {
            return MemoryUsageSetting.setupTempFileOnly().setTempDir(present().toFile()).streamCache;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * Deletes every entry directly in {@code folder} (files, and folders with all they hold) last changed more than
     * {@code maxAge} before {@code now}. A file still open by a step can't be deleted on Windows; it is tried again
     * next time. Never throws.
     *
     * @return how many entries were deleted
     */
    public static int sweep(Path folder, Duration maxAge, Instant now) {
        if (folder == null || !Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) return 0;
        int removed = 0;
        List<Path> entries;
        try (Stream<Path> list = Files.list(folder)) {
            entries = list.toList();
        } catch (IOException | RuntimeException e) {
            log.warn("WORK_FOLDER_SWEEP_FAILED reasonCode={}", e.getClass().getSimpleName());
            return 0;
        }
        for (Path entry : entries) {
            if (sweepOne(entry, maxAge, now)) removed++;
        }
        return removed;
    }

    /**
     * Deletes one entry (a file, or a folder with all it holds) when it was last changed more than {@code maxAge}
     * before {@code now} ({@code maxAge} zero: always). Never throws.
     */
    public static boolean sweepOne(Path entry, Duration maxAge, Instant now) {
        try {
            Instant changed = Files.getLastModifiedTime(entry, LinkOption.NOFOLLOW_LINKS).toInstant();
            if (!maxAge.isZero() && changed.isAfter(now.minus(maxAge))) return false;
            return Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)
                    ? TempFileCleanup.deleteTreeQuietly(entry, "WORK_SWEEP")
                    : TempFileCleanup.deleteQuietly(entry, "WORK_SWEEP");
        } catch (IOException | RuntimeException e) {
            return false; // gone meanwhile, or not readable: the next sweep tries again
        }
    }

    /** Creates the folder if needed and limits it to the account the app runs as. */
    static void createPrivate(Path folder) throws IOException {
        Files.createDirectories(folder);
        FileStore store = Files.getFileStore(folder);
        if (store.supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"));
        } else if (store.supportsFileAttributeView("acl")) {
            AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
            UserPrincipal owner = Files.getOwner(folder);
            AclEntry only = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .setFlags(java.nio.file.attribute.AclEntryFlag.FILE_INHERIT,
                            java.nio.file.attribute.AclEntryFlag.DIRECTORY_INHERIT)
                    .build();
            view.setAcl(List.of(only));
        }
    }

    private static String safeName(String node) {
        String value = node == null || node.isBlank() ? "server" : node.replaceAll("[^A-Za-z0-9._-]", "-");
        return value.length() > 64 ? value.substring(0, 64) : value;
    }

    private static String safePrefix(String prefix) {
        String value = prefix == null ? "lexavault-" : prefix.replaceAll("[^A-Za-z0-9._-]", "-");
        while (value.length() < 3) value += "-";
        return value;
    }
}
