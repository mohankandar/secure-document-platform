package com.securedoc.platform.application.port.out;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A provider without its own block reading must not answer one with its page reading, which may straighten or turn the
 * image and so read slanted text a straight reading misses: the block reading fails, and counts as unread.
 */
class OcrPortBlockReadTest {

    @Test
    void aProviderWithoutABlockReadingFailsTheBlockReading() {
        OcrPort pageReadingOnly = input -> {
            throw new AssertionError("the page reading must not stand in for a block reading");
        };
        OcrPort.OcrPageInput area = new OcrPort.OcrPageInput(1, new byte[] {1}, "image/png", 10, 10);
        assertThrows(UnsupportedOperationException.class, () -> pageReadingOnly.readBlock(area));
    }
}
