package com.securedoc.platform.infrastructure.routing;

import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.port.out.DerivedDestinationDeliveryPort;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0310 (R14): a routed document is received, definitely not received, or maybe received. A maybe is LV-DLV-017,
 * not retryable, so it is never sent again blindly. A real HTTP client against a local server (or a raw socket for a
 * cut connection and a timeout); made-up bytes only.
 */
class DerivedDeliveryReceivedOrNotTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private static final byte[] BODY = new byte[64 * 1024];
    static { Arrays.fill(BODY, (byte) 'P'); }

    private static DerivedDestinationDeliveryPort.DeliveryRequest request() {
        return new DerivedDestinationDeliveryPort.DeliveryRequest("derived-0310", "routed.pdf", "application/pdf",
                BODY.length, "a".repeat(64), "TITLE-001", Map.of("packageId", "pkg-1"), () -> new ByteArrayInputStream(BODY));
    }

    private static IntegrationConnection http(int port, int timeoutSeconds) {
        return IntegrationConnection.create(TenantId.generate(), "Routed", null,
                IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationDirection.OUTBOUND,
                IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                "http://localhost:" + port + "/in", null, null, timeoutSeconds, 1, 24, 10, 10_000_000L, 100,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, true, Instant.now())
                .withAllowedHosts(Set.of("http://localhost"));
    }

    private static DerivedDestinationDeliveryAdapter adapter() {
        return new DerivedDestinationDeliveryAdapter(JsonMapper.builderWithJackson2Defaults().build(),
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(), true);
    }

    /** A server that reads the whole body, then answers with this status and body. */
    private int answering(int status, String json) throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/in", exchange -> {
            try (InputStream in = exchange.getRequestBody()) { in.readAllBytes(); }
            byte[] out = json.getBytes(StandardCharsets.UTF_8);
            if (status == 429) exchange.getResponseHeaders().add("Retry-After", "30");
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
            if (out.length > 0) exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        return server.getAddress().getPort();
    }

    private static TechnicalDependencyException fails(IntegrationConnection c) {
        return assertThrows(TechnicalDependencyException.class, () -> adapter().deliver(c, request()));
    }

    private static void maybe(TechnicalDependencyException e) {
        assertEquals(LvErrorCode.DLV_017, e.lvCode(), e.getMessage());
        assertFalse(e.retryable(), "a maybe is never retried blindly");
    }

    private static void notReceived(TechnicalDependencyException e) {
        assertNotEquals(LvErrorCode.DLV_017, e.lvCode(), e.getMessage());
    }

    @Test
    void aReceiptIsReceived() throws Exception {
        var receipt = adapter().deliver(http(answering(201, "{\"receiptId\":\"r-1\"}"), 5), request());
        assertEquals("r-1", receipt.destinationReference());
    }

    @Test
    void noConnectionIsDefinitelyNotReceivedAndRetryable() throws Exception {
        int closed;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { closed = s.getLocalPort(); }
        TechnicalDependencyException e = fails(http(closed, 2));
        notReceived(e);
        assertTrue(e.retryable());
    }

    @Test
    void aRefusalAfterTheBodyIsDefinitelyNotReceived() throws Exception {
        TechnicalDependencyException e = fails(http(answering(400, "{\"code\":\"BAD-1\"}"), 5));
        notReceived(e);
        assertEquals(LvErrorCode.DLV_004, e.lvCode());
        TechnicalDependencyException signIn = fails(http(answering(403, ""), 5));
        assertEquals(LvErrorCode.DLV_005, signIn.lvCode());
    }

    @Test
    void a429WaitsAsTodayAndIsNotAMaybe() throws Exception {
        TechnicalDependencyException e = fails(http(answering(429, ""), 5));
        notReceived(e);
        assertTrue(e.rateLimited());
    }

    @Test
    void aServerErrorAfterTheBodyWasSentIsMaybe() throws Exception {
        maybe(fails(http(answering(500, ""), 5)));
    }

    @Test
    void a2xxWithoutAReceiptIsMaybe() throws Exception {
        maybe(fails(http(answering(200, "{}"), 5)));
        maybe(fails(http(answering(200, "not json"), 5)));
    }

    /** The whole body read by the destination, then no answer within the connection's timeout. */
    @Test
    void aTimeoutAfterTheWholeBodyWasSentIsMaybe() throws Exception {
        AtomicInteger read = new AtomicInteger();
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = Thread.ofVirtual().start(() -> {
                try (Socket s = socket.accept()) {
                    InputStream in = s.getInputStream();
                    byte[] buf = new byte[8192];
                    for (int n; read.get() < BODY.length && (n = in.read(buf)) > 0; ) read.addAndGet(n);
                    Thread.sleep(4000); // no answer
                } catch (Exception ignored) { }
            });
            maybe(fails(http(socket.getLocalPort(), 1)));
            t.interrupt();
        }
        assertTrue(read.get() >= BODY.length, "the destination got the whole body: " + read.get());
    }

    /** The connection is cut while the body is being sent. */
    @Test
    void aConnectionCutDuringTheBodyIsMaybe() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = Thread.ofVirtual().start(() -> {
                try (Socket s = socket.accept()) {
                    s.getInputStream().readNBytes(2048);
                    s.setSoLinger(true, 0); // reset, not a clean close
                } catch (Exception ignored) { }
            });
            maybe(fails(http(socket.getLocalPort(), 5)));
            t.join(5000);
        }
    }

    @Test
    void aFileWhollyAtItsPlaceCountsAsThereAndAPartOneDoesNot(@TempDir Path root) throws Exception {
        Path target = root.resolve("derived-0310__routed.pdf");
        assertFalse(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length));
        Files.write(target, Arrays.copyOf(BODY, 10));
        assertFalse(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length), "a part is not the document");
        Files.write(target, BODY);
        assertTrue(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length));
    }

    @Test
    void aFileOfTheRightSizeButOtherBytesIsNotTheSplit(@TempDir Path root) throws Exception {
        Path target = root.resolve("derived-0310__routed.pdf");
        String sha = DerivedDestinationDeliveryAdapterTest.sha256(BODY);
        Files.write(target, BODY);
        assertTrue(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length, sha));
        byte[] other = BODY.clone();
        other[100] = 'Q';
        Files.write(target, other);
        assertTrue(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length), "the size alone can't tell");
        assertFalse(DerivedDestinationDeliveryAdapter.wholeThere(target, BODY.length, sha));
    }

    private static IntegrationConnection withChecks(IntegrationConnection c, boolean expectContinue, DerivedDeliveryChecks.PresenceCheck p) {
        return c.withDerivedChecks(new DerivedDeliveryChecks(expectContinue, p));
    }

    private static final DerivedDeliveryChecks.PresenceCheck CHECK =
            new DerivedDeliveryChecks.PresenceCheck("GET", "/documents/{sourceDerivedDocumentId}", List.of(200), List.of(404));

    /** A destination whose presence check answers with this status; notes the method and path asked. */
    private int presenceAnswering(int status, AtomicReference<String> asked) throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/in/documents/", exchange -> {
            asked.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        return server.getAddress().getPort();
    }

    @Test
    void thePresenceCheckAsksUnderTheDestinationsAddressAndReadsItsOwnAnswers() throws Exception {
        AtomicReference<String> asked = new AtomicReference<>();
        var present = withChecks(http(presenceAnswering(200, asked), 5), false, CHECK);
        assertEquals(DerivedDeliveryChecks.Presence.PRESENT, adapter().checkPresence(present, "derived-0310"));
        assertEquals("GET /in/documents/derived-0310", asked.get());
        stop();
        var absent = withChecks(http(presenceAnswering(404, asked), 5), false, CHECK);
        assertEquals(DerivedDeliveryChecks.Presence.ABSENT, adapter().checkPresence(absent, "derived-0310"));
        stop();
        var unclear = withChecks(http(presenceAnswering(500, asked), 5), false, CHECK);
        assertEquals(DerivedDeliveryChecks.Presence.UNCLEAR, adapter().checkPresence(unclear, "derived-0310"), "a 500 is no clear answer");
        stop();
        server = null;
        int closed;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { closed = s.getLocalPort(); }
        assertEquals(DerivedDeliveryChecks.Presence.UNCLEAR, adapter().checkPresence(withChecks(http(closed, 2), false, CHECK), "derived-0310"),
                "no answer is no clear answer");
        assertEquals(DerivedDeliveryChecks.Presence.NOT_SET_UP, adapter().checkPresence(http(closed, 2), "derived-0310"));
        assertEquals(DerivedDeliveryChecks.Presence.NOT_SET_UP, adapter().checkPresence(withChecks(http(closed, 2), true, null), "derived-0310"));
    }

    /** Q3: with Expect: 100-continue a destination that refuses before the body leaves nothing that may have arrived. */
    @Test
    void withExpectContinueARefusalBeforeTheBodyIsDefinitelyNotReceived() throws Exception {
        AtomicReference<String> headers = new AtomicReference<>("");
        AtomicInteger bodyBytes = new AtomicInteger();
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = Thread.ofVirtual().start(() -> {
                try (Socket s = socket.accept()) {
                    InputStream in = s.getInputStream();
                    StringBuilder head = new StringBuilder();
                    while (!head.toString().endsWith("\r\n\r\n")) {
                        int b = in.read();
                        if (b < 0) break;
                        head.append((char) b);
                    }
                    headers.set(head.toString());
                    s.getOutputStream().write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    s.getOutputStream().flush();
                    s.setSoTimeout(1000);
                    byte[] buf = new byte[8192];
                    try { for (int n; (n = in.read(buf)) > 0; ) bodyBytes.addAndGet(n); } catch (Exception ignored) { }
                } catch (Exception ignored) { }
            });
            TechnicalDependencyException e = fails(withChecks(http(socket.getLocalPort(), 5), true, null));
            t.join(5000);
            assertTrue(headers.get().toLowerCase(java.util.Locale.ROOT).contains("expect: 100-continue"), headers.get());
            notReceived(e);
            assertTrue(e.retryable(), "nothing was sent, so it is sent again on the schedule");
            assertEquals(0, bodyBytes.get(), "the body was never sent");
        }
    }

    @Test
    void expectContinueIsOffByDefault() throws Exception {
        AtomicReference<String> expect = new AtomicReference<>("unset");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/in", exchange -> {
            expect.set(String.valueOf(exchange.getRequestHeaders().getFirst("Expect")));
            try (InputStream in = exchange.getRequestBody()) { in.readAllBytes(); }
            byte[] out = "{\"receiptId\":\"r-2\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(201, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        assertEquals("r-2", adapter().deliver(http(server.getAddress().getPort(), 5), request()).destinationReference());
        assertEquals("null", expect.get());
    }
}
