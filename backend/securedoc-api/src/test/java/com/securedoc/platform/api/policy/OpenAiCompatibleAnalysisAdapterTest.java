package com.securedoc.platform.api.policy;

import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisPolicy;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisRequest;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisOutput;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.PageContent;
import com.securedoc.platform.application.resilience.ResilientSensitiveContentAnalysisPort;
import com.securedoc.platform.application.resilience.SelectiveRetryExecutor;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.TenantId;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenAiCompatibleAnalysisAdapterTest {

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
    private ExecutorService executor;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        if (executor != null) executor.shutdownNow();
    }

    /**
     * Task 0139: the one connector. The request goes to {@code /v1/chat/completions} with the answer's JSON schema
     * ({@code response_format} json_schema) and the deployment key as a bearer token; the findings are parsed and named
     * after the connector, never a product or a model family; the chat format states no model digest.
     */
    @Test
    void callsOpenAiCompatibleEndpointWithTenantPolicyAndDeploymentBearerToken() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        startServer(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            send(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"{\\\"findings\\\":[{\\\"entityType\\\":\\\"CREDIT_SCORE\\\",\\\"matchedText\\\":\\\"718\\\",\\\"contextText\\\":\\\"Your credit score 718\\\",\\\"confidence\\\":0.98}]}\"}}]}");
        });

        OpenAiCompatibleSensitiveContentAnalysisAdapter adapter =
                new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                        "http://localhost:" + server.getAddress().getPort(),
                        "text-model",
                        "deployment-secret",
                        Duration.ofSeconds(30), 1, 1, Duration.ZERO);

        AnalysisOutput output = adapter.analyze(new AnalysisRequest(
                TenantId.of(UUID.fromString("00000000-0000-0000-0000-000000000001")),
                List.of(new PageContent(1, "Your credit score 718")),
                new AnalysisPolicy(Set.of(EntityType.CREDIT_SCORE), true)));

        assertEquals(1, output.findings().size());
        assertEquals("CREDIT_SCORE", output.findings().get(0).entityType());
        assertEquals(1, output.findings().get(0).pageNumber());
        assertEquals("718", output.findings().get(0).matchedText());
        assertEquals("ai:text-model", output.findings().get(0).analyzerName());
        assertEquals(List.of(new AiModel("text-model", "text-1.5.0", AiModel.NO_DIGEST)), output.models());
        assertEquals("/v1/chat/completions", path.get());
        assertEquals("Bearer deployment-secret", authorization.get());
        assertTrue(requestBody.get().contains("\"response_format\":{\"type\":\"json_schema\",\"json_schema\":"
                + "{\"name\":\"answer\",\"strict\":true,\"schema\":{"), requestBody.get());
        assertTrue(requestBody.get().contains("\"temperature\":0"));
        assertTrue(requestBody.get().contains("\"stream\":false"));
        assertTrue(requestBody.get().contains("text-model"));
        // The tenant's kinds are in the instructions; the answer schema (task 0091, fixed bytes) lists every kind.
        String instructions = tools.jackson.databind.json.JsonMapper.builderWithJackson2Defaults().build()
                .readTree(requestBody.get()).path("messages").path(0).path("content").asString();
        assertTrue(instructions.contains("CREDIT_SCORE"));
        assertFalse(instructions.contains("DATE_OF_BIRTH"));
        assertFalse(instructions.contains("CREDIT_CARD_NUMBER"));
    }


    @Test
    void retriesMalformedProviderContentAtPageScope() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        startServer(exchange -> {
            int requestNumber = requests.incrementAndGet();
            String content = requestNumber == 1 ? "not-json" : "{\"findings\":[]}";
            send(exchange, 200, openAiEnvelope(content));
        });

        OpenAiCompatibleSensitiveContentAnalysisAdapter adapter =
                new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                        "http://localhost:" + server.getAddress().getPort(),
                        "text-model",
                        "",
                        Duration.ofSeconds(30), 1, 2, Duration.ZERO);

        adapter.analyze(List.of(new PageContent(1, "PAGE_ONE")));

        assertEquals(2, requests.get(), "invalid structured content should be retried at page scope");
    }

    @Test
    void exhaustedMalformedProviderContentDoesNotReplayWholeDocument() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        startServer(exchange -> {
            requests.incrementAndGet();
            send(exchange, 200, openAiEnvelope("not-json"));
        });

        OpenAiCompatibleSensitiveContentAnalysisAdapter adapter =
                new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                        "http://localhost:" + server.getAddress().getPort(),
                        "text-model",
                        "",
                        Duration.ofSeconds(30), 1, 2, Duration.ZERO);
        ResilientSensitiveContentAnalysisPort resilient = new ResilientSensitiveContentAnalysisPort(
                adapter, null, new SelectiveRetryExecutor(2, Duration.ZERO));

        TechnicalDependencyException failure = assertThrows(
                TechnicalDependencyException.class,
                () -> resilient.analyze(List.of(new PageContent(1, "PAGE_ONE"))));

        assertEquals(2, requests.get());
        assertEquals(TechnicalFailureCode.AI_INVALID_RESPONSE, failure.failureCode());
        assertEquals(2, failure.attempts());
        assertFalse(failure.retryable());
    }

    /** Task 0149: {@code reasoning_effort} is sent when set, and not at all when empty. */
    @Test
    void reasoningEffortIsSentWhenSetAndNotWhenEmpty() throws Exception {
        List<String> bodies = new java.util.concurrent.CopyOnWriteArrayList<>();
        startServer(exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            send(exchange, 200, openAiEnvelope("{\"findings\":[]}"));
        });
        String link = "http://localhost:" + server.getAddress().getPort();
        new OpenAiCompatibleSensitiveContentAnalysisAdapter(link, "text-model", "", Duration.ofSeconds(30), 1, 1, Duration.ZERO)
                .withReasoningEffort("none").analyze(List.of(new PageContent(1, "PAGE_ONE")));
        new OpenAiCompatibleSensitiveContentAnalysisAdapter(link, "text-model", "", Duration.ofSeconds(30), 1, 1, Duration.ZERO)
                .analyze(List.of(new PageContent(1, "PAGE_ONE")));
        new OpenAiCompatibleSensitiveContentAnalysisAdapter(link, "text-model", "", Duration.ofSeconds(30), 1, 1, Duration.ZERO)
                .withReasoningEffort("  ").analyze(List.of(new PageContent(1, "PAGE_ONE")));
        assertEquals(3, bodies.size());
        assertEquals("none", tools.jackson.databind.json.JsonMapper.builderWithJackson2Defaults().build().readTree(bodies.get(0)).path("reasoning_effort").asString());
        assertFalse(bodies.get(1).contains("reasoning_effort"), "empty: nothing sent");
        assertFalse(bodies.get(2).contains("reasoning_effort"), "blank counts as empty");
    }

    /**
     * Task 0149: an AI server that thinks uses up the answer room: the answer is empty and cut short. One clear line says
     * so and names the two settings; never the page's text.
     */
    @Test
    void aThinkingServerGivesOneClearLineNamingTheSettings() throws Exception {
        startServer(exchange -> {
            exchange.getRequestBody().readAllBytes();
            send(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"\",\"reasoning\":\"Let me think...\"},"
                    + "\"finish_reason\":\"length\"}]}");
        });
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
                OpenAiCompatibleSensitiveContentAnalysisAdapter.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> lines =
                new ch.qos.logback.core.read.ListAppender<>();
        lines.start();
        logger.addAppender(lines);
        try {
            OpenAiCompatibleSensitiveContentAnalysisAdapter adapter = new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                    "http://localhost:" + server.getAddress().getPort(), "text-model", "", Duration.ofSeconds(30), 1, 1,
                    Duration.ZERO);
            try {
                adapter.analyze(List.of(new PageContent(1, "SECRET PAGE TEXT 123-45-6789")));
            } catch (RuntimeException expected) {
                // the page can't be read: it goes to a person; the line is what this test is about
            }
        } finally {
            logger.detachAppender(lines);
        }
        List<String> cut = lines.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .filter(m -> m.startsWith("AI_ANSWER_CUT_SHORT")).toList();
        assertFalse(cut.isEmpty(), "the clear line");
        assertTrue(cut.get(0).contains("securedoc.ai.reasoning-effort") && cut.get(0).contains("securedoc.ai.max-output-tokens"),
                cut.get(0));
        assertTrue(cut.get(0).contains("reasoningEffort=not set") && cut.get(0).contains("hasContent=false"), cut.get(0));
        assertTrue(lines.list.stream().noneMatch(e -> e.getFormattedMessage().contains("SECRET")
                || e.getFormattedMessage().contains("123-45-6789")), "never the page's text");
    }

    private String openAiEnvelope(String content) {
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"choices\":[{\"message\":{\"content\":\"" + escaped + "\"}}]}";
    }

    private void startServer(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext("/v1/chat/completions", exchange -> handler.handle(exchange));
        server.start();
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
