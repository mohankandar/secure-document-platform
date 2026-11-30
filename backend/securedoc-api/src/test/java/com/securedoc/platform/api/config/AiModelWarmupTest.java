package com.securedoc.platform.api.config;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0139: the start warm-up is one one-word chat request per AI server ({@code /v1/chat/completions},
 * {@code max_tokens} 1), without customer content. (Before task 0139 it was a model preload with server tuning.)
 */
class AiModelWarmupTest {

    private static final String CHAT = "/v1/chat/completions";
    private static final String ANSWER = "{\"choices\":[{\"message\":{\"content\":\"ok\"},\"finish_reason\":\"length\"}],"
            + "\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1}}";

    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    @Test
    void warmupAsksTheSelectedModelForOneWordWithoutCustomerContent() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(CHAT, exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] response = ANSWER.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            AiRuntimeProperties properties = properties(server.getAddress().getPort());
            properties.setApiKey("test-key");
            new AiModelWarmup(properties, objectMapper).warmUp();

            JsonNode body = objectMapper.readTree(requestBody.get());
            assertEquals("text-model", body.path("model").asString());
            assertFalse(body.path("stream").asBoolean(true));
            assertEquals(0, body.path("temperature").asInt(-1));
            assertEquals(1, body.path("max_tokens").asInt());
            assertEquals(1, body.path("messages").size());
            assertEquals("user", body.path("messages").path(0).path("role").asString());
            assertEquals("ok", body.path("messages").path(0).path("content").asString());
            assertEquals(5, body.size(), "the warm-up request holds only the model and a one-word question");
            assertFalse(requestBody.get().contains("keep_alive") || requestBody.get().contains("num_ctx"),
                    "no server tuning in the request");
            assertEquals("Bearer test-key", authorization.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void warmupFailsClosedWithoutSwitchingModelWhenTheServerRejectsTheSelectedModel() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(CHAT, exchange -> {
            byte[] response = "{\"error\":{\"message\":\"model unavailable\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            AiRuntimeProperties properties = properties(server.getAddress().getPort());
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> new AiModelWarmup(properties, objectMapper).warmUp());
            assertTrue(failure.getMessage().contains("HTTP_404"));
            assertEquals("text-model", properties.getModel(), "a warm-up failure must not mutate/switch the configured model");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void poolWarmupRequiresAtLeastOneReadyNodeInsteadOfEveryNode() throws Exception {
        HttpServer failed = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        failed.createContext(CHAT, exchange -> {
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        failed.start();

        AtomicInteger readyAsked = new AtomicInteger();
        HttpServer healthy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        healthy.createContext(CHAT, exchange -> {
            readyAsked.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] response = ANSWER.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        healthy.start();

        try {
            AiRuntimeProperties properties = properties(healthy.getAddress().getPort());
            properties.setPoolEnabled(true);
            properties.setPoolNodeUrls("ai-failed=http://127.0.0.1:" + failed.getAddress().getPort()
                    + ",ai-ready=http://127.0.0.1:" + healthy.getAddress().getPort());

            new AiModelWarmup(properties, objectMapper).warmUp();
            assertEquals(1, readyAsked.get());
        } finally {
            failed.stop(0);
            healthy.stop(0);
        }
    }

    @Test
    void withNoAiSetUpNothingIsWarmed() {
        AiRuntimeProperties properties = new AiRuntimeProperties();
        properties.setWarmupEnabled(true);
        properties.setWarmupFailOnError(true);
        assertFalse(properties.isConfigured());
        assertDoesNotThrow(() -> new AiModelWarmup(properties, objectMapper).warmUp());
        properties.setProvider("heuristic");
        properties.setBaseUrl("http://127.0.0.1:1");
        properties.setModel("text-model");
        assertDoesNotThrow(() -> new AiModelWarmup(properties, objectMapper).warmUp());
    }

    private AiRuntimeProperties properties(int port) {
        AiRuntimeProperties properties = new AiRuntimeProperties();
        properties.setBaseUrl("http://127.0.0.1:" + port);
        properties.setModel("text-model");
        properties.setWarmupEnabled(true);
        properties.setWarmupFailOnError(true);
        properties.setWarmupTimeoutSeconds(5);
        return properties;
    }
}
