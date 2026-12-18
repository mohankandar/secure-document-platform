package com.securedoc.platform.infrastructure.pdf;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SealedRandomAccessTest {

    @TempDir
    Path temp;

    @BeforeEach
    void folder() throws IOException {
        WorkFolder.configure(temp.resolve("work"), "node");
    }

    @AfterEach
    void forget() {
        WorkFolder.reset();
    }

    /** Made-up content several pages long, with a marker repeated so it would show in a plain file. */
    private static byte[] content(int size) {
        byte[] marker = "MADE-UP-SSN-123-45-6789 ".getBytes(StandardCharsets.US_ASCII);
        byte[] bytes = new byte[size];
        for (int i = 0; i < size; i++) bytes[i] = marker[i % marker.length];
        return bytes;
    }

    @Test
    void whatIsReadBackIsWhatWasWrittenAndTheFileOnDiskHoldsNoneOfItInPlain() throws IOException {
        byte[] plain = content(5 * SealedRandomAccess.PAGE + 123);
        try (SealedRandomAccess file = SealedRandomAccess.of(new ByteArrayInputStream(plain), "test-")) {
            assertEquals(plain.length, file.length());
            byte[] back = new byte[plain.length];
            file.readFully(back);
            assertArrayEquals(plain, back);
            assertTrue(file.isEOF());

            Path onDisk = file.path();
            assertEquals(WorkFolder.current(), onDisk.getParent(), "in the work folder");
            String disk = new String(Files.readAllBytes(onDisk), StandardCharsets.US_ASCII);
            assertFalse(disk.contains("MADE-UP-SSN"), "no plain bytes on disk");
        }
    }

    @Test
    void anyPositionCanBeReadAndWrittenAndOtherBytesStayAsTheyWere() throws IOException {
        byte[] plain = content(3 * SealedRandomAccess.PAGE + 7);
        byte[] expected = plain.clone();
        Random random = new Random(42);
        try (SealedRandomAccess file = SealedRandomAccess.of(new ByteArrayInputStream(plain), "test-")) {
            for (int i = 0; i < 200; i++) {
                int at = random.nextInt(plain.length - 40);
                byte[] patch = new byte[1 + random.nextInt(40)];
                random.nextBytes(patch);
                file.seek(at);
                file.write(patch);
                System.arraycopy(patch, 0, expected, at, patch.length);
                int probe = random.nextInt(plain.length);
                file.seek(probe);
                assertEquals(expected[probe] & 0xff, file.read(), "byte " + probe);
            }
            file.seek(file.length());
            file.write(new byte[]{1, 2, 3});
            byte[] longer = Arrays.copyOf(expected, expected.length + 3);
            longer[expected.length] = 1;
            longer[expected.length + 1] = 2;
            longer[expected.length + 2] = 3;
            byte[] back = new byte[longer.length];
            file.seek(0);
            file.readFully(back);
            assertArrayEquals(longer, back);
            var view = file.createView(10, 20);
            byte[] part = new byte[20];
            view.readFully(part);
            assertArrayEquals(Arrays.copyOfRange(longer, 10, 30), part);
        }
    }

    @Test
    void aBufferThatFitsInOnePageNeverTouchesTheDisk() throws IOException {
        try (SealedRandomAccess file = SealedRandomAccess.create("test-")) {
            file.write(content(SealedRandomAccess.PAGE));
            file.seek(0);
            assertEquals('M', file.read());
            assertNull(file.path());
        }
        try (var files = Files.list(WorkFolder.current())) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void closingDeletesTheFileAndClearForgetsTheContent() throws IOException {
        SealedRandomAccess file = SealedRandomAccess.of(new ByteArrayInputStream(content(3 * SealedRandomAccess.PAGE)), "test-");
        Path onDisk = file.path();
        file.clear();
        assertEquals(0, file.length());
        assertEquals(-1, file.read());
        file.write(7);
        file.seek(0);
        assertEquals(7, file.read());
        file.close();
        assertFalse(Files.exists(onDisk));
        assertTrue(file.isClosed());
        assertThrows(IOException.class, file::read);
    }

    @Test
    void aPageWrittenAgainIsEncryptedWithANewKeystream() throws IOException {
        byte[] plain = content(3 * SealedRandomAccess.PAGE);
        try (SealedRandomAccess file = SealedRandomAccess.of(new ByteArrayInputStream(plain), "test-")) {
            byte[] first = Arrays.copyOf(Files.readAllBytes(file.path()), SealedRandomAccess.PAGE);
            file.seek(0);
            file.write(Arrays.copyOf(plain, SealedRandomAccess.PAGE));
            file.seek(2L * SealedRandomAccess.PAGE);
            file.read(); // another page is loaded, so the first is written back
            byte[] second = Arrays.copyOf(Files.readAllBytes(file.path()), SealedRandomAccess.PAGE);
            for (int i = 0; i < first.length; i += 16) {
                assertFalse(Arrays.equals(first, i, i + 16, second, i, i + 16), "block " + i / 16 + " shares a keystream");
            }
            byte[] back = new byte[plain.length];
            file.seek(0);
            file.readFully(back);
            assertArrayEquals(plain, back);
        }
    }

    @Test
    void theCounterIsTheWriteCountThenTheBlockNumber() {
        byte[] counter = SealedRandomAccess.counterAt(2, 0x0102L);
        assertArrayEquals(new byte[]{0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 1, 2}, counter);
    }

    @Test
    void twoFilesWithTheSameContentAreEncryptedDifferently() throws IOException {
        byte[] plain = content(2 * SealedRandomAccess.PAGE + 1);
        try (SealedRandomAccess a = SealedRandomAccess.of(new ByteArrayInputStream(plain), "test-");
             SealedRandomAccess b = SealedRandomAccess.of(new ByteArrayInputStream(plain), "test-")) {
            assertFalse(Arrays.equals(Files.readAllBytes(a.path()), Files.readAllBytes(b.path())), "a key per file");
        }
    }
}
