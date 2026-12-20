package com.securedoc.platform.api.config;

import com.documentplatform.monitoring.DependencyCheck;
import com.documentplatform.monitoring.checks.FileLocationCheck;
import com.securedoc.platform.infrastructure.pdf.WorkFolder;
import jakarta.servlet.MultipartConfigElement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;

/**
 * Task 0144 (REGISTER LV-002): the work folder for every working copy of customer content (see {@link WorkFolder}).
 *
 * <ul>
 *   <li>{@code securedoc.work-folder.path}: inside the protected storage area IT sets up (default: a {@code .work}
 *       folder in {@code securedoc.storage.local.root-path}). Each server works in its own subfolder, named from
 *       {@code securedoc.logging.node-id}, the host name and the port.</li>
 *   <li>At start this server's subfolder is emptied (whatever is there was left by a crash), before any work runs.</li>
 *   <li>Every {@code sweep-interval-ms} anything older than {@code max-age-hours} is deleted from every server's
 *       subfolder (a server that is gone for good leaves nothing behind for long).</li>
 *   <li>Tomcat writes upload parts there too (the multipart location), not to its own temp folder.</li>
 * </ul>
 */
@Configuration
public class WorkFolderConfig {

    private static final Logger log = LoggerFactory.getLogger(WorkFolderConfig.class);

    private final Path root;
    private final Duration maxAge;

    public WorkFolderConfig(
            @Value("${securedoc.work-folder.path:${securedoc.storage.local.root-path:./securedoc-storage}/.work}") String path,
            @Value("${securedoc.work-folder.max-age-hours:12}") long maxAgeHours,
            @Value("${securedoc.logging.node-id:unknown}") String nodeId,
            @Value("${server.port:8080}") String port) {
        if (maxAgeHours < 1) throw new IllegalArgumentException("securedoc.work-folder.max-age-hours must be at least 1");
        this.root = Path.of(path).toAbsolutePath().normalize();
        this.maxAge = Duration.ofHours(maxAgeHours);
        try {
            WorkFolder.configure(root, nodeId + "-" + hostName() + "-" + port);
        } catch (IOException e) {
            throw new UncheckedIOException("The work folder can't be prepared (securedoc.work-folder.path)", e);
        }
    }

    /**
     * The work folder on the Support page ("Folder: work"): missing or not writable is down, a disk over 90 % full has
     * problems. Not needed to start: a full work folder is fixed by freeing space, with the app running.
     */
    @Bean
    public DependencyCheck workFolderSpaceCheck() {
        return workFolderCheck(WorkFolder.current());
    }

    public static DependencyCheck workFolderCheck(Path folder) {
        return new FileLocationCheck("work", folder, true, 90, 95, false);
    }

    /** Tomcat's upload parts go to the work folder, in a subfolder of their own (Tomcat names its own files). */
    @Bean
    public MultipartConfigElement multipartConfigElement(MultipartProperties properties) throws IOException {
        Path uploads = Files.createDirectories(WorkFolder.current().resolve("uploads"));
        properties.setLocation(uploads.toString());
        return properties.createMultipartConfig();
    }

    @Scheduled(fixedDelayString = "${securedoc.work-folder.sweep-interval-ms:900000}",
            initialDelayString = "${securedoc.work-folder.sweep-interval-ms:900000}")
    public void sweep() {
        sweepAll(root, maxAge, Instant.now());
    }

    /** Sweeps every server's subfolder, and Tomcat's upload folder inside each. */
    static int sweepAll(Path root, Duration maxAge, Instant now) {
        int removed = 0;
        try (Stream<Path> servers = Files.list(root)) {
            for (Path server : servers.filter(Files::isDirectory).toList()) {
                removed += WorkFolder.sweep(server.resolve("uploads"), maxAge, now);
                removed += sweepExceptUploads(server, maxAge, now);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("WORK_FOLDER_SWEEP_FAILED reasonCode={}", e.getClass().getSimpleName());
        }
        if (removed > 0) log.info("WORK_FOLDER_SWEPT removed={}", removed);
        return removed;
    }

    private static int sweepExceptUploads(Path server, Duration maxAge, Instant now) {
        // The uploads folder itself stays (Tomcat expects it); its content was swept above.
        Path uploads = server.resolve("uploads");
        int removed = 0;
        try (Stream<Path> entries = Files.list(server)) {
            for (Path entry : entries.toList()) {
                if (entry.equals(uploads)) continue;
                removed += WorkFolder.sweepOne(entry, maxAge, now) ? 1 : 0;
            }
        } catch (IOException | RuntimeException e) {
            log.warn("WORK_FOLDER_SWEEP_FAILED reasonCode={}", e.getClass().getSimpleName());
        }
        return removed;
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException | RuntimeException e) {
            return "host";
        }
    }
}
