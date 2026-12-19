package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.port.out.WorkCopyPort;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** A watched-folder file's work copy reads back what was copied, any number of times, until it is closed. */
class SealedWorkCopyAdapterTest {

    @Test
    void theCopyReadsBackTheSameBytesEveryTimeAndClosingDeletesIt() throws Exception {
        byte[] bytes = "%PDF-1.7 a folder file".getBytes(StandardCharsets.US_ASCII);
        WorkCopyPort.WorkCopy copy = new SealedWorkCopyAdapter().copy(new ByteArrayInputStream(bytes));
        assertEquals(bytes.length, copy.contentLength());
        for (int read = 0; read < 2; read++) {
            try (InputStream in = copy.openStream()) {
                assertArrayEquals(bytes, in.readAllBytes());
            }
        }
        copy.close();
        assertThrows(RuntimeException.class, copy::openStream, "a closed copy can't be read");
    }
}
