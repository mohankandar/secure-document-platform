package com.securedoc.platform.api.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0144: the timer sweep covers every server's subfolder and Tomcat's upload parts, and keeps the folders. */
class WorkFolderConfigTest {

    @TempDir
    Path root;

    @Test
    void imageReadingKeepsNoCacheFileOutsideTheWorkFolder() {
        javax.imageio.ImageIO.setUseCache(true);
        new WorkFolderConfig(root.resolve("work").toString(), 12, "test", "0");
        assertFalse(javax.imageio.ImageIO.getUseCache());
    }

    @Test
    void theTimerSweepDeletesOldCopiesOfEveryServerAndKeepsTheUploadFolder() throws Exception {
        Instant now = Instant.now();
        FileTime old = FileTime.from(now.minus(Duration.ofHours(13)));
        Path serverA = Files.createDirectories(root.resolve("a"));
        Path uploads = Files.createDirectories(serverA.resolve("uploads"));
        Files.setLastModifiedTime(uploads, old);
        Path oldPart = Files.writeString(uploads.resolve("upload_1.tmp"), "x");
        Files.setLastModifiedTime(oldPart, old);
        Path newPart = Files.writeString(uploads.resolve("upload_2.tmp"), "x");
        Path oldCopy = Files.writeString(serverA.resolve("lexavault-pdf-1.pdf"), "x");
        Files.setLastModifiedTime(oldCopy, old);
        Path serverB = Files.createDirectories(root.resolve("b"));
        Path goneServersCopy = Files.writeString(serverB.resolve("poll-1.sealed"), "x");
        Files.setLastModifiedTime(goneServersCopy, old);
        Path newCopy = Files.writeString(serverB.resolve("poll-2.sealed"), "x");

        assertEquals(3, WorkFolderConfig.sweepAll(root, Duration.ofHours(12), now));

        assertFalse(Files.exists(oldPart));
        assertFalse(Files.exists(oldCopy));
        assertFalse(Files.exists(goneServersCopy));
        assertTrue(Files.isDirectory(uploads), "Tomcat's upload folder stays");
        assertTrue(Files.exists(newPart));
        assertTrue(Files.exists(newCopy));
    }
}
