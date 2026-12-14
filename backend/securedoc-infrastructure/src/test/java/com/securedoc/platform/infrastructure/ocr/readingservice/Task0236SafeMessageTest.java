package com.securedoc.platform.infrastructure.ocr.readingservice;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0236 (B 6 Dec 01:04: a fallback logged {@code cause=IOException/IOException}, which tells nothing): the message
 * joins the cause, made safe: digits as "#", other characters but letters and ". / : -" as "_", at most 80 characters.
 */
class Task0236SafeMessageTest {

    @Test
    void aConnectMessageIsKeptWithItsDigitsMasked() {
        assertEquals("HTTP/#.#_header_parser_received_no_bytes",
                ReadingServiceClient.safeMessage(new IOException("HTTP/1.1 header parser received no bytes")));
    }

    @Test
    void noDigitAndNoSpaceReachesTheLog() {
        String safe = ReadingServiceClient.safeMessage(new IOException("value 123-45-6789 at http://127.0.0.1:8765 = x"));
        assertFalse(safe.matches(".*\\d.*"), safe);
        assertFalse(safe.contains(" ") || safe.contains("="), safe);
    }

    @Test
    void aLongMessageIsCutAndNoneIsEmpty() {
        assertEquals(ReadingServiceClient.MESSAGE_CHARACTERS,
                ReadingServiceClient.safeMessage(new IOException("x".repeat(500))).length());
        assertEquals("", ReadingServiceClient.safeMessage(new IOException((String) null)));
        assertTrue(ReadingServiceClient.safeMessage(null).isEmpty());
    }
}
