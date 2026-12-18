package com.securedoc.platform.api.upload;

import com.securedoc.platform.api.testsupport.MultipartBody;
import com.securedoc.platform.infrastructure.pdf.WorkFolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** R27-C2b: an upload is read part by part; its file goes straight into an encrypted work file, nothing in plain. */
class StreamedUploadTest {

    private static final byte[] MADE_UP = "%PDF-1.4 MADE-UP-SSN 123-45-6789 %%EOF".getBytes(StandardCharsets.US_ASCII);
    private static final Set<String> PASSWORD = Set.of(StreamedUpload.PASSWORD);

    /** What the work folder held before the test (other work may share it); a test looks only at what it added. */
    private Set<Path> before;

    @BeforeEach
    void folder() {
        before = Set.copyOf(all());
    }

    private static StreamedUpload read(MockHttpServletRequest request, long maxFile, long maxRequest) throws Exception {
        return StreamedUpload.read(request, maxFile, maxRequest, PASSWORD);
    }

    private static StreamedUpload read(MultipartBody.Part... parts) throws Exception {
        return read(MultipartBody.request(parts), 1 << 20, 1 << 20);
    }

    @Test
    void theFileGoesStraightIntoAnEncryptedWorkFileAndIsReadableTwice() throws Exception {
        try (StreamedUpload upload = read(MultipartBody.field("note", "skipped".getBytes(StandardCharsets.UTF_8)),
                MultipartBody.file("case.pdf", "application/pdf", MADE_UP),
                MultipartBody.field(StreamedUpload.PASSWORD, "Made-Up-1".getBytes(StandardCharsets.UTF_8)))) {
            assertEquals("case.pdf", upload.fileName());
            assertEquals("application/pdf", upload.contentType());
            assertEquals(MADE_UP.length, upload.content().contentLength());
            try (var first = upload.content().openStream(); var second = upload.content().openStream()) {
                assertArrayEquals(MADE_UP, first.readAllBytes());
                assertArrayEquals(MADE_UP, second.readAllBytes());
            }
            assertArrayEquals("Made-Up-1".getBytes(StandardCharsets.UTF_8), upload.field(StreamedUpload.PASSWORD));
            assertNull(upload.field("note"), "only the fields asked for are kept");
            List<Path> files = entries();
            assertEquals(1, files.size());
            assertTrue(files.get(0).getFileName().toString().endsWith(".sealed"));
            String disk = new String(Files.readAllBytes(files.get(0)), StandardCharsets.ISO_8859_1);
            assertFalse(disk.contains("123-45-6789"), "no plain bytes on disk");
        }
        assertEquals(List.of(), entries(), "closing deletes the copy");
    }

    @Test
    void closingWipesTheKeptPassword() throws Exception {
        StreamedUpload upload = read(MultipartBody.pdf(),
                MultipartBody.field(StreamedUpload.PASSWORD, "Made-Up-1".getBytes(StandardCharsets.UTF_8)));
        byte[] kept = upload.field(StreamedUpload.PASSWORD);
        upload.close();
        assertArrayEquals(new byte[kept.length], kept);
    }

    @Test
    void aFieldLongerThanAnyPasswordIsNotKept() throws Exception {
        try (StreamedUpload upload = read(MultipartBody.pdf(),
                MultipartBody.field(StreamedUpload.PASSWORD, new byte[5000]))) {
            assertNull(upload.field(StreamedUpload.PASSWORD));
            assertTrue(upload.fieldTooLong(StreamedUpload.PASSWORD));
        }
    }

    @Test
    void anEmptyFileIsAnEmptyCopy() throws Exception {
        try (StreamedUpload upload = read(MultipartBody.file("", "application/pdf", new byte[0]))) {
            assertEquals(0, upload.content().contentLength());
        }
    }

    @Test
    void aFileOverItsLimitIsRefusedAndLeavesNothing() {
        MockHttpServletRequest request = MultipartBody.request(MultipartBody.file("a.pdf", "application/pdf", new byte[5000]));
        MaxUploadSizeExceededException refused = assertThrows(MaxUploadSizeExceededException.class,
                () -> read(request, 1000, 1 << 20));
        assertEquals(1000, refused.getMaxUploadSize());
        assertEquals(List.of(), entries());
    }

    @Test
    void aBodyOverTheRequestLimitIsRefusedAndLeavesNothing() {
        MockHttpServletRequest request = MultipartBody.request(MultipartBody.file("a.pdf", "application/pdf", new byte[5000]));
        assertThrows(MaxUploadSizeExceededException.class, () -> read(request, 1 << 20, 1000));
        assertEquals(List.of(), entries());
    }

    @Test
    void noFilePartIsAMissingPart() {
        MissingServletRequestPartException missing = assertThrows(MissingServletRequestPartException.class,
                () -> read(MultipartBody.field(StreamedUpload.FILE, "not a file".getBytes(StandardCharsets.UTF_8))));
        assertEquals(StreamedUpload.FILE, missing.getRequestPartName());
        assertThrows(MissingServletRequestPartException.class, () -> read());
    }

    @Test
    void twoFilesAreRefusedAndLeaveNothing() {
        assertThrows(MultipartException.class, () -> read(MultipartBody.pdf(), MultipartBody.pdf()));
        assertEquals(List.of(), entries());
    }

    @Test
    void aFieldSentTwiceIsRefusedAndLeavesNothing() {
        byte[] first = "Made-Up-1".getBytes(StandardCharsets.UTF_8);
        byte[] second = "Made-Up-2".getBytes(StandardCharsets.UTF_8);
        assertThrows(MultipartException.class, () -> read(MultipartBody.pdf(),
                MultipartBody.field(StreamedUpload.PASSWORD, first), MultipartBody.field(StreamedUpload.PASSWORD, second)));
        assertEquals(List.of(), entries());
        byte[] tooLong = new byte[StreamedUpload.MAX_FIELD_BYTES + 1];
        assertThrows(MultipartException.class, () -> read(MultipartBody.pdf(),
                MultipartBody.field(StreamedUpload.PASSWORD, tooLong), MultipartBody.field(StreamedUpload.PASSWORD, first)));
    }

    @Test
    void outsideARequestTheResolverRefusesBeforeReading() {
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        MockHttpServletRequest request = MultipartBody.request(MultipartBody.pdf());
        assertThrows(NullPointerException.class, () -> MultipartBody.resolver().resolveArgument(null, null,
                new org.springframework.web.context.request.ServletWebRequest(request), null));
        assertEquals(List.of(), entries());
    }

    @Test
    void tooManyPartsAreRefused() {
        MultipartBody.Part[] parts = new MultipartBody.Part[StreamedUpload.MAX_PARTS + 1];
        Arrays.fill(parts, MultipartBody.field("note", new byte[]{1}));
        parts[0] = MultipartBody.pdf();
        assertThrows(MultipartException.class, () -> read(parts));
        assertEquals(List.of(), entries());
    }

    @Test
    void aBodyCutShortIsRefusedAndLeavesNothing() {
        byte[] whole = MultipartBody.body(MultipartBody.file("a.pdf", "application/pdf", new byte[3000]));
        MockHttpServletRequest request = MultipartBody.request();
        request.setContent(Arrays.copyOf(whole, 2000));
        MultipartException refused = assertThrows(MultipartException.class, () -> read(request, 1 << 20, 1 << 20));
        assertFalse(refused instanceof MaxUploadSizeExceededException);
        assertEquals(List.of(), entries());
    }

    @Test
    void aBodyThatIsNoMultipartIsRefused() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
        request.setContentType("application/pdf");
        request.setContent(MADE_UP);
        assertThrows(MultipartException.class, () -> read(request, 1 << 20, 1 << 20));
    }

    private List<Path> entries() {
        return all().stream().filter(p -> !before.contains(p)).toList();
    }

    private static List<Path> all() {
        // Another test may have pointed the work folder at a folder it has since removed; it is made again on use.
        if (!Files.isDirectory(WorkFolder.current())) return List.of();
        try (Stream<Path> list = Files.list(WorkFolder.current())) {
            return list.toList();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
