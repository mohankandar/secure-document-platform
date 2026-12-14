package com.securedoc.platform.api.policy;

import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisOutput;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.PageContent;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0139: page batching and the request controls of the one connector (OpenAI-compatible chat format). */
class AiPerformanceProfileTest {

    /**
     * The AI request limit is static and shared by every test in this JVM: an application-context test turns learning on
     * (with its database store) and leaves it on, and a stub server may get an earlier test's port and its learned state.
     * These tests are about the connector, not the limit: none, fresh. Requests not about time get 30 s (was 5 s or 20 s),
     * so a busy machine does not turn an answer into "not read" (as VisionModelAdapterTest, B 30 Nov).
     */
    @org.junit.jupiter.api.BeforeEach
    void noSharedAiRequestLimit() {
        com.securedoc.platform.ai.analysis.AiServerRequestLimit.set(0);
    }

    private HttpServer server;
    private ExecutorService serverExecutor;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
        if (serverExecutor != null) serverExecutor.shutdownNow();
    }

    @Test
    void batchesFourModeratePagesAndSendsTheChatFormatControls() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CopyOnWriteArrayList<String> requestBodies = new CopyOnWriteArrayList<>();
        startServer(exchange -> {
            int call = calls.incrementAndGet();
            requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String content = call == 1
                    ? "{\"findings\":[{\"pageNumber\":2,\"entityType\":\"CREDIT_SCORE\",\"matchedText\":\"718\",\"contextText\":\"FICO score 718\",\"confidence\":0.98}]}"
                    : "{\"findings\":[]}";
            send(exchange, 200, envelope(content));
        });

        OpenAiCompatibleSensitiveContentAnalysisAdapter adapter = new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                "http://localhost:" + server.getAddress().getPort(),
                "text-model",
                "test-key",
                Duration.ofSeconds(30),
                1,
                1,
                Duration.ZERO,
                true,
                768,
                4,
                14_000);

        AnalysisOutput output = adapter.analyze(List.of(
                new PageContent(1, "No sensitive value here"),
                new PageContent(2, "FICO score 718"),
                new PageContent(3, "Another ordinary page"),
                new PageContent(4, "Final ordinary page")));

        assertEquals(1, calls.get(), "four moderate pages should use one provider call at batch-size four");
        assertEquals(1, output.findings().size());
        assertEquals(2, output.findings().getFirst().pageNumber());

        assertEquals(List.of("/v1/chat/completions"), paths);
        assertEquals(List.of("Bearer test-key"), authorizations, "a key, when set, is sent as a bearer token");
        String request = requestBodies.getFirst();
        assertTrue(request.contains("\"model\":\"text-model\""));
        assertTrue(request.contains("\"stream\":false"));
        assertTrue(request.contains("\"temperature\":0"));
        assertTrue(request.contains("\"max_tokens\":768"));
        assertTrue(request.contains("\"response_format\":{\"type\":\"json_schema\",\"json_schema\":{\"name\":\"answer\","
                + "\"strict\":true,\"schema\":{"), "the answer's JSON schema is asked for");
        assertTrue(request.contains("\"messages\":[{\"role\":\"system\",\"content\":"));
        assertTrue(request.contains("{\"role\":\"user\",\"content\":"));
        for (String serverTuning : List.of("keep_alive", "\"think\"", "num_ctx", "num_predict", "\"options\"", "\"format\"")) {
            assertFalse(request.contains(serverTuning), "no server-specific setting in the request: " + serverTuning);
        }
        assertTrue(request.contains("<PAGE number=\\\"1\\\">"));
        assertTrue(request.contains("<PAGE number=\\\"2\\\">"));
        assertTrue(request.contains("<PAGE number=\\\"3\\\">"));
        assertTrue(request.contains("<PAGE number=\\\"4\\\">"));
    }

    @Test
    void characterBudgetStillBoundsFourPageBatching() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        startServer(exchange -> {
            calls.incrementAndGet();
            send(exchange, 200, envelope("{\"findings\":[]}"));
        });

        String page = "X".repeat(400);
        OpenAiCompatibleSensitiveContentAnalysisAdapter adapter = new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                "http://localhost:" + server.getAddress().getPort(), "text-model", "", Duration.ofSeconds(30),
                1, 1, Duration.ZERO, true, 2048, 4, 1000);

        adapter.analyze(List.of(
                new PageContent(1, page),
                new PageContent(2, page),
                new PageContent(3, page),
                new PageContent(4, page)));

        assertEquals(2, calls.get(),
                "character budget must split a nominal four-page batch when combined text is too large");
    }

    @Test
    void rejectsBatchedFindingWhenMatchedTextIsNotOnDeclaredPage() throws Exception {
        startServer(exchange -> send(exchange, 200, envelope(
                "{\"findings\":[{\"pageNumber\":1,\"entityType\":\"CREDIT_SCORE\","
                        + "\"matchedText\":\"718\",\"contextText\":\"FICO score 718\",\"confidence\":0.98}]}")));

        OpenAiCompatibleSensitiveContentAnalysisAdapter adapter = new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                "http://localhost:" + server.getAddress().getPort(), "text-model", "", Duration.ofSeconds(30),
                1, 1, Duration.ZERO, true, 2048, 2, 14_000);

        AnalysisOutput output = adapter.analyze(List.of(
                new PageContent(1, "No score on this page"),
                new PageContent(2, "FICO score 718")));

        assertEquals(0, output.findings().size(), "batched output must be grounded on the declared page");
    }

    @Test
    void oversizedSinglePageIsIsolatedButNotSilentlyTruncated() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CopyOnWriteArrayList<String> requestBodies = new CopyOnWriteArrayList<>();
        startServer(exchange -> {
            calls.incrementAndGet();
            requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            send(exchange, 200, envelope("{\"findings\":[]}"));
        });

        String oversized = "X".repeat(1200);
        OpenAiCompatibleSensitiveContentAnalysisAdapter adapter = new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                "http://localhost:" + server.getAddress().getPort(), "text-model", "", Duration.ofSeconds(30),
                1, 1, Duration.ZERO, true, 2048, 2, 1000);

        adapter.analyze(List.of(new PageContent(1, oversized), new PageContent(2, "small page")));

        assertEquals(2, calls.get(), "oversized page must be isolated instead of forcing truncation or a mixed batch");
        assertTrue(requestBodies.stream().anyMatch(body -> body.contains(oversized)),
                "the oversized single page must be sent intact rather than silently truncated");
    }

    /** Task 0139: with the answer's shape off, plain JSON is asked for; no key set, none sent; a link ending in /v1. */
    @Test
    void withoutStructuredOutputPlainJsonIsAskedForAndALinkEndingInV1IsKept() throws Exception {
        CopyOnWriteArrayList<String> requestBodies = new CopyOnWriteArrayList<>();
        startServer(exchange -> {
            requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            send(exchange, 200, envelope("{\"findings\":[]}"));
        });

        new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                "http://localhost:" + server.getAddress().getPort() + "/v1/", "text-model", "", Duration.ofSeconds(30),
                1, 1, Duration.ZERO, false, 0, 1, 14_000)
                .analyze(List.of(new PageContent(1, "A page")));

        assertEquals(List.of("/v1/chat/completions"), paths);
        assertEquals(List.of(""), authorizations);
        String request = requestBodies.getFirst();
        assertTrue(request.contains("\"response_format\":{\"type\":\"json_object\"}"), request);
        assertFalse(request.contains("json_schema"));
        assertFalse(request.contains("max_tokens"), "zero output tokens: the server's default");
    }

    private void startServer(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        serverExecutor = Executors.newCachedThreadPool();
        server.setExecutor(serverExecutor);
        server.createContext("/v1/chat/completions", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            authorizations.add(authorization == null ? "" : authorization);
            handler.handle(exchange);
        });
        server.start();
    }

    private String envelope(String content) {
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"id\":\"chat-1\",\"object\":\"chat.completion\",\"choices\":[{\"index\":0,\"message\":"
                + "{\"role\":\"assistant\",\"content\":\"" + escaped + "\"},\"finish_reason\":\"stop\"}],"
                + "\"usage\":{\"prompt_tokens\":100,\"completion_tokens\":20,\"total_tokens\":120}}";
    }

    private void send(HttpExchange exchange, int status, String response) throws IOException {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
