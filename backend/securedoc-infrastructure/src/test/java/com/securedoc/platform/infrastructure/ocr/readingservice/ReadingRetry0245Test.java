package com.securedoc.platform.infrastructure.ocr.readingservice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0245 (design chat 6 Dec 03:38; B 03:16): the reading service's answer sometimes ended before its Content-Length
 * ("fixed content-length: N, bytes received: M") and the page fell back to the standard reading. The read is idempotent:
 * one retry, then the fallback as before. A fake service on a plain socket cuts the body of its first answers.
 */
class ReadingRetry0245Test {

    private static final String ANSWER = "{\"contract\":\"1\",\"engine\":\"fake\",\"engineVersion\":\"1\",\"mode\":\"page\","
            + "\"width\":10,\"height\":10,\"words\":[{\"text\":\"Hello\",\"block\":1,\"paragraph\":1,\"line\":1,\"word\":1,"
            + "\"left\":1,\"top\":1,\"width\":5,\"height\":3,\"confidence\":95.0}]}";

    private ServerSocket server;
    private Thread loop;
    private final AtomicInteger requests = new AtomicInteger();

    /** A fake service whose first {@code cut} answers end halfway through the body; later ones are whole. */
    private String start(int cut) throws IOException {
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        loop = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    readRequest(s.getInputStream());
                    int n = requests.incrementAndGet();
                    byte[] body = ANSWER.getBytes(StandardCharsets.UTF_8);
                    OutputStream out = s.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    out.write(body, 0, n <= cut ? body.length / 2 : body.length);
                    out.flush();
                } catch (IOException e) {
                    // closed
                }
            }
        });
        loop.setDaemon(true);
        loop.start();
        return "http://127.0.0.1:" + server.getLocalPort();
    }

    private static void readRequest(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            head.write(b);
            String h = head.toString(StandardCharsets.US_ASCII);
            if (h.endsWith("\r\n\r\n")) {
                int length = 0;
                for (String line : h.split("\r\n")) {
                    if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(15).strip());
                }
                in.readNBytes(length);
                return;
            }
        }
    }

    @AfterEach
    void stop() throws IOException {
        if (server != null) server.close();
    }

    private static ReadingServiceClient client(String url) {
        return new ReadingServiceClient(url, Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    @Test
    void anAnswerCutOnceIsReadOnTheRetry() throws Exception {
        String url = start(1);
        ReadingServiceClient.Reading reading = client(url).read(new byte[] {1, 2, 3}, "image/png", 10, 10, "eng", 6,
                false);
        assertEquals(1, reading.words());
        assertEquals(2, requests.get(), "one retry");
    }

    @Test
    void anAnswerCutTwiceFallsBackAsBefore() throws Exception {
        String url = start(2);
        ReadingServiceClient.Unavailable e = assertThrows(ReadingServiceClient.Unavailable.class,
                () -> client(url).read(new byte[] {1, 2, 3}, "image/png", 10, 10, "eng", 6, false));
        assertEquals("CONNECT_FAILED", e.reason());
        assertTrue(e.causeName().startsWith("IOException"), e.causeName());
        assertEquals(2, requests.get(), "one retry, no more");
    }

    @Test
    void aWholeAnswerIsSentOnce() throws Exception {
        String url = start(0);
        assertEquals(1, client(url).read(new byte[] {1, 2, 3}, "image/png", 10, 10, "eng", 6, false).words());
        assertEquals(1, requests.get());
    }
}
