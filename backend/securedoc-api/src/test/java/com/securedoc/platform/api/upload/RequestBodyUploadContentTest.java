package com.securedoc.platform.api.upload;

import com.securedoc.platform.infrastructure.pdf.WorkFolder;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class RequestBodyUploadContentTest {

    @Test
    void spoolsLargeRequestBodyToRepeatableDiskBackedContent() throws Exception {
        byte[] bytes = "%PDF-1.4\nscanner\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        try (RequestBodyUploadContent content = RequestBodyUploadContent.from(
                new ByteArrayInputStream(bytes), bytes.length, 1024 * 1024)) {
            assertEquals(bytes.length, content.contentLength());
            try (var first = content.openStream(); var second = content.openStream()) {
                assertArrayEquals(bytes, first.readAllBytes());
                assertArrayEquals(bytes, second.readAllBytes());
            }
        }
    }

    @Test
    void rejectsBodyThatExceedsAbsoluteScannerCeilingWithoutBufferingItAll() {
        byte[] bytes = new byte[32];
        assertThrows(IllegalArgumentException.class, () -> RequestBodyUploadContent.from(
                new ByteArrayInputStream(bytes), -1, 16));
    }

    @Test
    void rejectsDeclaredLengthMismatch() {
        byte[] bytes = new byte[8];
        assertThrows(IllegalArgumentException.class, () -> RequestBodyUploadContent.from(
                new ByteArrayInputStream(bytes), 9, 16));
    }

    /** Task 0144: the copy sits in the work folder, encrypted, and is gone after close. */
    @Test
    void theScannerCopyIsSealedInTheWorkFolderAndRemovedOnClose() throws Exception {
        byte[] bytes = "%PDF-1.4 SSN 123-45-6789 %%EOF".getBytes(StandardCharsets.US_ASCII);
        Path copy;
        try (RequestBodyUploadContent content = RequestBodyUploadContent.from(new ByteArrayInputStream(bytes), -1, 1024)) {
            copy = content.copyPath();
            assertEquals(WorkFolder.current(), copy.getParent());
            assertFalse(new String(Files.readAllBytes(copy), StandardCharsets.ISO_8859_1).contains("123-45-6789"));
        }
        assertFalse(Files.exists(copy));
    }

    /** Task 0144: a refused scanner body leaves nothing in the work folder. */
    @Test
    void aRefusedScannerBodyLeavesNothingBehind() throws Exception {
        Set<Path> before = entries();
        assertThrows(IllegalArgumentException.class, () -> RequestBodyUploadContent.from(new ByteArrayInputStream(new byte[32]), -1, 16));
        assertEquals(before, entries());
    }

    /** Task 0144 (REGISTER LV-002): an upload whose copy fails used to leave its temp file for ever. */
    @Test
    void anUploadWhoseCopyFailsLeavesNothingBehind() throws Exception {
        Set<Path> before = entries();
        MockMultipartFile broken = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[10]) {
            @Override
            public InputStream getInputStream() {
                return new InputStream() {
                    private int sent;
                    @Override
                    public int read() throws IOException {
                        if (sent++ < 5) return 'x';
                        throw new IOException("connection reset");
                    }
                };
            }
        };
        assertThrows(java.io.UncheckedIOException.class, () -> MultipartUploadContent.from(broken));
        assertEquals(before, entries());
    }

    @Test
    void anUploadCopyIsSealedReadableTwiceAndRemovedOnClose() throws Exception {
        byte[] bytes = "%PDF-1.4 DOB 01/02/1980 %%EOF".getBytes(StandardCharsets.US_ASCII);
        Path copy;
        try (MultipartUploadContent content = MultipartUploadContent.from(
                new MockMultipartFile("file", "a.pdf", "application/pdf", bytes))) {
            copy = content.copyPath();
            assertEquals(WorkFolder.current(), copy.getParent());
            assertFalse(new String(Files.readAllBytes(copy), StandardCharsets.ISO_8859_1).contains("01/02/1980"));
            try (var first = content.openStream(); var second = content.openStream()) {
                assertArrayEquals(bytes, first.readAllBytes());
                assertArrayEquals(bytes, second.readAllBytes());
            }
        }
        assertFalse(Files.exists(copy));
    }

    private static Set<Path> entries() throws IOException {
        try (Stream<Path> list = Files.list(WorkFolder.current())) {
            return list.collect(Collectors.toSet());
        }
    }
}
