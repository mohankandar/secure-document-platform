package com.securedoc.platform.infrastructure.ocr.readingservice;

import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0263 (owner 6 Dec 18:13, 18:14): his whole test ran while the reading service was not running; every page waited
 * for a refused connection and its retry, then fell back. Now a refused connection marks the service down: no retry, the
 * next pages fall back at once without a connection ({@code SERVICE_DOWN}), its health is asked at most once per recheck,
 * and when it answers the service is used again by itself. A connect that times out does not mark it down. A fake service
 * on a plain socket, on a port chosen first.
 */
class Task0263ReadingServiceDownTest {

    private static final String ANSWER = "{\"contract\":\"1\",\"engine\":\"fake\",\"engineVersion\":\"1\",\"mode\":\"page\","
            + "\"width\":10,\"height\":10,\"words\":[{\"text\":\"Hello\",\"block\":1,\"paragraph\":1,\"line\":1,\"word\":1,"
            + "\"left\":1,\"top\":1,\"width\":5,\"height\":3,\"confidence\":95.0}]}";
    private static final Duration RECHECK = Duration.ofSeconds(30);

    /** A clock the test moves. */
    static final class MovingClock extends Clock {
        private Instant now = Instant.parse("2026-12-06T18:00:00Z");

        void move(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private ServerSocket server;
    private Thread loop;
    private final AtomicInteger reads = new AtomicInteger();
    private final AtomicInteger healths = new AtomicInteger();
    private volatile String healthBody = "{\"status\":\"ok\",\"contract\":\"1\"}";
    private final MovingClock clock = new MovingClock();

    /** A free port with nothing listening on it (a service that is not running). */
    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        }
    }

    /** Starts the fake service on {@code port}: health and a whole reading. */
    private void start(int port) throws IOException {
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), port), 50);
        loop = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    String path = readRequest(s.getInputStream());
                    byte[] body;
                    if (path.startsWith("/v1/health")) {
                        healths.incrementAndGet();
                        body = healthBody.getBytes(StandardCharsets.UTF_8);
                    } else {
                        reads.incrementAndGet();
                        body = ANSWER.getBytes(StandardCharsets.UTF_8);
                    }
                    OutputStream out = s.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    out.write(body);
                    out.flush();
                } catch (IOException e) {
                    // closed
                }
            }
        });
        loop.setDaemon(true);
        loop.start();
    }

    /**
     * Closes the fake service and waits for its loop to end. CI flake (C 14 Dec 03:44, run 49245487097, and 2 of A's
     * 6 runs at 04:30; Linux only): on Linux the JDK's close of a listening socket whose thread is blocked in accept
     * only signals that thread, and the socket keeps listening until the thread leaves accept, so a connect right after
     * the close could still be served. Proved on Linux (JDK 21): a connect right after the close was answered in 35 of
     * 3000 tries without the join, 0 of 3000 with it. The check after the close keeps that visible.
     */
    private void stopService() throws IOException {
        if (server != null) server.close();
        if (loop != null) {
            try {
                loop.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** True when a plain connect to {@code port} is refused (nothing listens there). */
    private static boolean refused(int port) {
        try (Socket s = new Socket()) {
            s.connect(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000);
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    /** The request's path; its body is read and dropped. */
    private static String readRequest(InputStream in) throws IOException {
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
                return h.split(" ")[1];
            }
        }
        return "";
    }

    @AfterEach
    void stop() throws IOException {
        stopService();
    }

    private ReadingServiceClient client(int port) {
        return new ReadingServiceClient("http://127.0.0.1:" + port, Duration.ofSeconds(2), Duration.ofSeconds(5), clock,
                RECHECK);
    }

    private static ReadingServiceClient.Reading read(ReadingServiceClient client) throws ReadingServiceClient.Unavailable {
        return client.read(new byte[] {1, 2, 3}, "image/png", 10, 10, "eng", 6, false);
    }

    @Test
    void aServiceNotRunningAtStartIsDownAfterOneRefusedConnectAndThenAskedNoMore() throws Exception {
        int port = freePort();
        ReadingServiceClient client = client(port);

        ReadingServiceClient.Unavailable first = assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client));
        assertEquals("CONNECT_FAILED", first.reason());
        assertTrue(first.causeName().contains("ConnectException"), first.causeName());
        assertTrue(client.down());

        // The next pages fall back at once: no connection (the service now listens, but it is not asked).
        start(port);
        for (int i = 0; i < 3; i++) {
            assertEquals("SERVICE_DOWN", assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client)).reason());
        }
        assertEquals(0, reads.get());
        assertEquals(0, healths.get(), "no health asked before the recheck time");
    }

    @Test
    void aServiceBackIsUsedAgainByItselfAtTheNextRecheck() throws Exception {
        int port = freePort();
        ReadingServiceClient client = client(port);
        assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client));
        start(port);

        clock.move(RECHECK.minusSeconds(1));
        assertEquals("SERVICE_DOWN", assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client)).reason());
        assertEquals(0, healths.get());

        clock.move(Duration.ofSeconds(1));
        assertEquals(1, read(client).words(), "health answered: this page is read by the service");
        assertEquals(1, healths.get());
        assertEquals(1, reads.get());
        assertFalse(client.down());

        assertEquals(1, read(client).words());
        assertEquals(1, healths.get(), "up again: health is not asked per page");
    }

    @Test
    void task0270_aServiceBackIsUsedAtTheNextPage() throws Exception {
        // Task 0270: the outage's own check found the service back; the next page must not be refused as SERVICE_DOWN.
        int port = freePort();
        ReadingServiceClient client = new ReadingServiceClient("http://127.0.0.1:" + port, Duration.ofSeconds(2),
                Duration.ofSeconds(5), clock, TesseractOcrAdapter.RECHECK_WHILE_DOWN);
        assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client));
        assertTrue(client.down());
        assertEquals("SERVICE_DOWN", assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client)).reason());
        assertEquals(0, healths.get(), "still down: nothing listens, so no health is answered");

        start(port);
        assertEquals(1, read(client).words(), "no wait: health answered at this page, which the service reads");
        assertEquals(1, healths.get());
        assertFalse(client.down());
        assertEquals(1, read(client).words());
        assertEquals(2, reads.get(), "both pages read by the service");
    }

    @Test
    void aServiceThatStopsMidRunIsDownAtItsFirstRefusedPage() throws Exception {
        int port = freePort();
        start(port);
        ReadingServiceClient client = client(port);
        assertEquals(1, read(client).words());
        assertFalse(client.down());

        stopService();
        assertTrue(refused(port), "after the close something else listens on the port (CI flake 49245487097)");
        assertEquals("CONNECT_FAILED", assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client),
                "a plain connect was refused, so the client reused a connection (CI flake 49245487097)").reason());
        assertTrue(client.down());
        assertEquals("SERVICE_DOWN", assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client)).reason());
    }

    @Test
    void aHealthAnswerOfAnotherContractKeepsItDownAndIsAskedAgainOnlyAfterTheRecheck() throws Exception {
        int port = freePort();
        ReadingServiceClient client = client(port);
        assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client));
        healthBody = "{\"status\":\"ok\",\"contract\":\"2\"}";
        start(port);

        clock.move(RECHECK);
        assertEquals("SERVICE_DOWN", assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client)).reason());
        assertEquals(1, healths.get());
        assertEquals("SERVICE_DOWN", assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client)).reason());
        assertEquals(1, healths.get(), "asked once per recheck");
        assertEquals(0, reads.get());
        assertTrue(client.down());
    }

    @Test
    void aConnectThatTimesOutDoesNotMarkTheServiceDown() throws Exception {
        // B's 0263 proof (6 Dec 19:15): under load a running service was slow to take two connections; each timeout had
        // marked it down for 30 s and sent 23 more pages the standard way. Now only that page falls back. An address
        // that takes no connection (TEST-NET-1, RFC 5737) and a short connect timeout.
        ReadingServiceClient client = new ReadingServiceClient("http://192.0.2.1:8765", Duration.ofMillis(300),
                Duration.ofSeconds(2), clock, RECHECK);
        ReadingServiceClient.Unavailable first = assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client));
        assertTrue(java.util.Set.of("CONNECT_TIMEOUT", "CONNECT_FAILED").contains(first.reason()), first.reason());
        assertFalse(client.down(), "a page that could not connect in time is not a service that is down");
        ReadingServiceClient.Unavailable second = assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client));
        assertFalse("SERVICE_DOWN".equals(second.reason()), "the next page asks the service again");
    }

    @Test
    void aRefusedConnectionIsNotRetried() throws Exception {
        int port = freePort();
        ReadingServiceClient client = client(port);
        long started = System.nanoTime();
        assertThrows(ReadingServiceClient.Unavailable.class, () -> read(client));
        // One refused connect is immediate on the loopback; the retry it replaces would be a second one. The time bound
        // is loose on purpose; the reason it is not retried is checked by the down state and the log in the other tests.
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1500);
    }
}
