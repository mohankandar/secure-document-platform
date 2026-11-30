package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0144 (REGISTER LV-002): the work folder for working copies, its start-up emptying and its sweep. */
class WorkFolderTest {

    @TempDir
    Path temp;

    @AfterEach
    void forget() {
        WorkFolder.reset();
    }

    @Test
    void leftoversOfACrashAreRemovedWhenTheServerStarts() throws Exception {
        Path folder = temp.resolve("work").resolve("node-a");
        Files.createDirectories(folder.resolve("securedoc-ocr-123"));
        Files.writeString(folder.resolve("securedoc-ocr-123").resolve("page.png"), "image");
        Files.writeString(folder.resolve("lexavault-decrypt-out-9.pdf"), "plain copy");
        Path otherServer = temp.resolve("work").resolve("node-b");
        Files.createDirectories(otherServer);
        Files.writeString(otherServer.resolve("in-use.pdf"), "another server's work");

        int removed = WorkFolder.configure(temp.resolve("work"), "node-a");

        assertEquals(2, removed);
        assertEquals(folder, WorkFolder.current());
        assertEquals(0, count(folder));
        assertTrue(Files.exists(otherServer.resolve("in-use.pdf")), "another server's subfolder is left alone at start");
    }

    @Test
    void workingCopiesAndPdfStagingGoToTheWorkFolder() throws Exception {
        WorkFolder.configure(temp.resolve("work"), "node");
        Path file = WorkFolder.newFile("x-", ".tmp");
        Path dir = WorkFolder.newDirectory("securedoc-ocr-");
        assertEquals(WorkFolder.current(), file.getParent());
        assertEquals(WorkFolder.current(), dir.getParent());

        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(new ByteArrayInputStream(onePagePdf()),
                "lexavault-test-")) {
            assertEquals(WorkFolder.current(), staged.path().getParent());
        }
        try (PDDocument scratch = PdfBoxTempFileSupport.newDiskBackedDocument()) {
            scratch.addPage(new PDPage());
        }
        assertTrue(WorkFolder.pdfScratch() != null);
    }

    @Test
    void theFolderIsForTheAppAccountOnly() throws Exception {
        WorkFolder.configure(temp.resolve("work"), "node");
        Path folder = WorkFolder.current();
        FileStore store = Files.getFileStore(folder);
        if (store.supportsFileAttributeView("posix")) {
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(folder)));
        } else if (store.supportsFileAttributeView("acl")) {
            var acl = Files.getFileAttributeView(folder, AclFileAttributeView.class).getAcl();
            assertEquals(1, acl.size(), "one entry: the owner");
            assertEquals(Files.getOwner(folder), acl.get(0).principal());
        }
    }

    @Test
    void theSweepDeletesOnlyWhatIsOlderThanTheLongestStep() throws Exception {
        Path folder = Files.createDirectories(temp.resolve("sweep"));
        Path old = Files.writeString(folder.resolve("old.pdf"), "x");
        Path oldDir = Files.createDirectories(folder.resolve("securedoc-ocr-1"));
        Files.writeString(oldDir.resolve("page.png"), "x");
        Path fresh = Files.writeString(folder.resolve("fresh.pdf"), "x");
        Instant now = Instant.now();
        Files.setLastModifiedTime(old, FileTime.from(now.minus(Duration.ofHours(13))));
        Files.setLastModifiedTime(oldDir, FileTime.from(now.minus(Duration.ofHours(13))));

        assertEquals(2, WorkFolder.sweep(folder, Duration.ofHours(12), now));
        assertFalse(Files.exists(old));
        assertFalse(Files.exists(oldDir));
        assertTrue(Files.exists(fresh));
    }

    @Test
    void aSealedCopyIsUnreadableOnDiskReadableInMemoryAndGoneOnClose() throws Exception {
        WorkFolder.configure(temp.resolve("work"), "node");
        byte[] plain = "%PDF-1.7 Social Security Number 123-45-6789".getBytes(StandardCharsets.UTF_8);
        Path path;
        try (SealedWorkFile copy = SealedWorkFile.create("upload-")) {
            assertEquals(plain.length, copy.write(new ByteArrayInputStream(plain)));
            path = copy.path();
            assertEquals(WorkFolder.current(), path.getParent());
            byte[] onDisk = Files.readAllBytes(path);
            assertEquals(plain.length, onDisk.length);
            assertFalse(new String(onDisk, StandardCharsets.ISO_8859_1).contains("123-45-6789"));
            for (int i = 0; i < 2; i++) {
                try (InputStream in = copy.openInput()) {
                    assertArrayEquals(plain, in.readAllBytes());
                }
            }
        }
        assertFalse(Files.exists(path));
    }

    private static long count(Path folder) throws Exception {
        try (Stream<Path> list = Files.list(folder)) {
            return list.count();
        }
    }

    private static byte[] onePagePdf() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(out);
            return out.toByteArray();
        }
    }
}
