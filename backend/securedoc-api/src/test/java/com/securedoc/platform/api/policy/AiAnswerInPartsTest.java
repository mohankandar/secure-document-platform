package com.securedoc.platform.api.policy;

import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.PageContent;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * W10 (2): a one-page answer cut short at the token cap (finish_reason "length") is asked again in two halves and
 * joined, with {@code securedoc.ai.answer-in-parts.enabled} on. A stub server: the whole page loops to the cap, each half
 * answers. Made-up values.
 */
class AiAnswerInPartsTest {

    private HttpServer server;
    private ExecutorService executor;
    private final AtomicInteger requests = new AtomicInteger();

    /** 12 lines: an SSN near the top, another near the bottom. */
    private static final String PAGE = String.join("\n", "TOPMARK ACH authorization", "Member SSN 234-56-7891",
            "line 3", "line 4", "line 5", "line 6", "line 7", "line 8", "line 9", "line 10", "Joint SSN 345-67-8912",
            "BOTTOMMARK signed");

    @BeforeEach
    void start() throws IOException {
        com.securedoc.platform.ai.analysis.AiServerRequestLimit.set(0);
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext("/v1/chat/completions", this::answer);
        server.start();
    }

    @AfterEach
    void stop() {
        OpenAiCompatibleSensitiveContentAnalysisAdapter.answerInParts(false);
        server.stop(0);
        executor.shutdownNow();
    }

    private void answer(HttpExchange exchange) throws IOException {
        requests.incrementAndGet();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        boolean top = body.contains("TOPMARK");
        boolean bottom = body.contains("BOTTOMMARK");
        String content;
        String finish;
        if (top && bottom) {
            content = "{\"findings\":[{\"entityType\":\"CREDIT_CARD_NUMBER\",\"pageNumber\":1,\"matchedText\":\"x";
            finish = "length";
        } else {
            String value = top ? "234-56-7891" : "345-67-8912";
            content = "{\"findings\":[{\"entityType\":\"SSN\",\"pageNumber\":1,\"matchedText\":\"" + value
                    + "\",\"contextText\":\"SSN " + value + "\",\"confidence\":0.95}]}";
            finish = "stop";
        }
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"");
        byte[] bytes = ("{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"" + escaped
                + "\"},\"finish_reason\":\"" + finish + "\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5}}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private OpenAiCompatibleSensitiveContentAnalysisAdapter adapter() {
        return new OpenAiCompatibleSensitiveContentAnalysisAdapter("http://localhost:" + server.getAddress().getPort(),
                "test-model", "", Duration.ofSeconds(30), 1, 1, Duration.ZERO, true, 2048, 1, 14_000);
    }

    @Test
    void offACutAnswerFailsAsBefore() {
        assertThrows(RuntimeException.class, () -> adapter().analyze(List.of(new PageContent(1, PAGE))));
        assertEquals(1, requests.get());
    }

    @Test
    void onTheCutPageIsAskedInTwoHalvesAndTheAnswersJoined() {
        OpenAiCompatibleSensitiveContentAnalysisAdapter.answerInParts(true);
        var output = adapter().analyze(List.of(new PageContent(1, PAGE)));
        assertEquals(List.of("SSN:234-56-7891", "SSN:345-67-8912"), output.findings().stream()
                .map(f -> f.entityType() + ":" + f.matchedText()).sorted().toList());
        assertEquals(List.of(1, 1), output.findings().stream().map(f -> f.pageNumber()).toList());
        assertEquals(3, requests.get(), "the whole page once, then each half once");
    }

    @Test
    void onAPageTooShortToHalveFailsAsBefore() {
        OpenAiCompatibleSensitiveContentAnalysisAdapter.answerInParts(true);
        assertThrows(RuntimeException.class, () -> adapter().analyze(List.of(new PageContent(1,
                "TOPMARK Member SSN 234-56-7891\nBOTTOMMARK"))));
        assertEquals(1, requests.get());
    }
}
