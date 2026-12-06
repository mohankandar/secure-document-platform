package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.port.out.WordLabellerPort;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0259: the reading service's labeller, POST /v1/label; anything but one well-formed label per word is refused. */
class Task0259LabellerClientTest {

    private static final List<WordLabellerPort.Word> WORDS = List.of(
            new WordLabellerPort.Word("SSN", 0.1, 0.1, 0.05, 0.01, 0.9),
            new WordLabellerPort.Word("900-12-3456", 0.2, 0.1, 0.1, 0.01, 1.0));

    private HttpServer server;
    private final List<String> asked = new ArrayList<>();

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @Test
    void labelsOnePerWord() throws Exception {
        String url = serve(200, "{\"contract\":\"1\",\"labeller\":\"555b01973f35\",\"labels\":"
                + "[{\"tag\":\"B-SSN-LABEL\",\"p\":0.99},{\"tag\":\"B-SSN-VALUE\",\"p\":0.98}]}");
        WordLabellerPort.Labels labels = client(url).label(WORDS);
        assertEquals("555b01973f35", labels.version());
        assertEquals(List.of(new WordLabellerPort.Label("B-SSN-LABEL", 0.99), new WordLabellerPort.Label("B-SSN-VALUE", 0.98)),
                labels.labels());
        assertEquals(1, asked.size());
        String sent = asked.get(0);
        assertTrue(sent.startsWith("application/json|{\"words\":[{\"text\":\"SSN\",\"left\":0.1"), sent);
    }

    @Test
    void refusesWhatIsNotOneWellFormedLabelPerWord() throws Exception {
        assertEquals("BAD_ANSWER", reason(200, "{\"contract\":\"1\",\"labels\":[{\"tag\":\"O\",\"p\":1}]}"));
        assertEquals("BAD_ANSWER", reason(200, "{\"contract\":\"1\",\"labels\":[{\"tag\":\"O\",\"p\":1},{\"tag\":\"X\",\"p\":1}]}"));
        assertEquals("BAD_ANSWER", reason(200, "{\"contract\":\"1\",\"labels\":[{\"tag\":\"O\",\"p\":1},{\"tag\":\"O\",\"p\":1.5}]}"));
        assertEquals("BAD_ANSWER", reason(200, "not json"));
        assertEquals("OTHER_CONTRACT", reason(200, "{\"contract\":\"2\",\"labels\":[]}"));
        assertEquals("HTTP_404_LABELLER_OFF", reason(404, "{\"error\":\"LABELLER_OFF\"}"));
        assertEquals("HTTP_400", reason(400, "{\"error\":\"bad 900-12-3456\"}"));
    }

    @Test
    void noServiceIsConnectFailed() throws Exception {
        String url = serve(200, "{}");
        server.stop(0);
        server = null;
        WordLabellerPort.Unavailable e = assertThrows(WordLabellerPort.Unavailable.class, () -> client(url).label(WORDS));
        assertEquals("CONNECT_FAILED", e.reason());
    }

    @Test
    void noAddressRefusesToBuild() {
        assertThrows(IllegalArgumentException.class, () -> client(" "));
    }

    private String reason(int status, String body) throws IOException {
        String url = serve(status, body);
        return assertThrows(WordLabellerPort.Unavailable.class, () -> client(url).label(WORDS)).reason();
    }

    private String serve(int status, String answer) throws IOException {
        if (server != null) server.stop(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/label", exchange -> {
            asked.add(exchange.getRequestHeaders().getFirst("Content-Type") + "|"
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    private static ReadingServiceLabellerClient client(String url) {
        return new ReadingServiceLabellerClient(url, Duration.ofSeconds(2), Duration.ofSeconds(5));
    }
}
