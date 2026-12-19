package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The internal switch securedoc.reading.python.turned-text in both positions. Off (the default): the page is asked for
 * as before. On: a page reading says turned=on, so text printed sideways is read again turned; a sparse reading never
 * does (the service turns page readings only).
 */
class ReadingTurnedTextSwitchTest {

    private static final String ANSWER = "{\"contract\":\"1\",\"engine\":\"fake\",\"engineVersion\":\"1\",\"mode\":\"page\","
            + "\"width\":10,\"height\":10,\"words\":[{\"text\":\"Hello\",\"block\":1,\"paragraph\":1,\"line\":1,\"word\":1,"
            + "\"left\":1,\"top\":1,\"width\":5,\"height\":3,\"confidence\":95.0}]}";

    private ServerSocket server;
    private final List<String> requestLines = new CopyOnWriteArrayList<>();

    private String start() throws IOException {
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread loop = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    requestLines.add(readRequest(s.getInputStream()));
                    byte[] body = ANSWER.getBytes(StandardCharsets.UTF_8);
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
        return "http://127.0.0.1:" + server.getLocalPort();
    }

    /** The request line (method, path and query); the body is read and dropped. */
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
                return h.split("\r\n")[0];
            }
        }
        return "";
    }

    @AfterEach
    void stop() throws IOException {
        if (server != null) server.close();
    }

    @Test
    void offAsksForThePageAsBeforeAndTheAppsDefaultIsOn() throws Exception {
        String url = start();
        new ReadingServiceClient(url, Duration.ofSeconds(2), Duration.ofSeconds(5))
                .read(new byte[] {1, 2, 3}, "image/png", 10, 10, "eng", 6, false);
        assertEquals(List.of("POST /v1/read?mode=page&language=eng&psm=6 HTTP/1.1"), requestLines);
        assertTrue(new ReadingServiceProperties().isTurnedText()); // M1 batch 3: the app turns it on
    }

    @Test
    void onAsksAPageReadingToReadTurnedTextAndASparseReadingAsBefore() throws Exception {
        String url = start();
        ReadingServiceClient client = new ReadingServiceClient(url, Duration.ofSeconds(2), Duration.ofSeconds(5))
                .withTurnedText(true);
        ReadingServiceClient.Reading reading = client.read(new byte[] {1, 2, 3}, "image/png", 10, 10, "eng", 6, false);
        client.read(new byte[] {1, 2, 3}, "image/png", 10, 10, "eng", 6, true);
        assertEquals(List.of("POST /v1/read?mode=page&language=eng&psm=6&turned=on HTTP/1.1",
                "POST /v1/read?mode=sparse&language=eng&psm=6 HTTP/1.1"), requestLines);
        assertEquals(1, reading.words());
    }

    @Test
    void theAdapterTakesTheSwitchFromItsPropertiesInBothPositions() throws Exception {
        for (boolean position : new boolean[] {false, true}) {
            ReadingServiceProperties reading = new ReadingServiceProperties();
            reading.setUrl("http://127.0.0.1:1");
            reading.setTurnedText(position);
            TesseractOcrAdapter adapter = new TesseractOcrAdapter(new TesseractOcrProperties(), reading);
            java.lang.reflect.Field clientField = TesseractOcrAdapter.class.getDeclaredField("readingService");
            clientField.setAccessible(true);
            Object client = clientField.get(adapter);
            java.lang.reflect.Field turned = ReadingServiceClient.class.getDeclaredField("turnedText");
            turned.setAccessible(true);
            assertEquals(position, turned.get(client));
        }
    }
}
