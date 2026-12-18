package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisPolicy;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisRequest;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.PageContent;
import com.securedoc.platform.domain.finding.EntityType;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0091: the same page gives the same request, byte for byte, also after a restart. The texts below are written out
 * because an order that changes at every start of Java is the same twice within one. Any change of them is an AI change
 * (the model change gate). Task 0139: the schema is sent as the chat format's {@code response_format} json_schema.
 */
class AiAnswerSchemaTest {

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
    private static final String FIND = "{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"findings\":{\"type\":\"array\","
            + "\"items\":{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"pageNumber\":{\"type\":\"integer\",\"minimum\":1},"
            + "\"entityType\":{\"type\":\"string\",\"enum\":[\"SSN\",\"DATE_OF_BIRTH\",\"CREDIT_CARD_NUMBER\",\"CREDIT_SCORE\","
            // Task 0103: every kind found in text.
            + "\"BANK_ROUTING_NUMBER\",\"BANK_ACCOUNT_NUMBER\",\"ITIN\",\"EIN\",\"DRIVERS_LICENSE_NUMBER\",\"PASSPORT_NUMBER\",\"CVV\",\"PIN\"]},"
            + "\"matchedText\":{\"type\":\"string\"},\"contextText\":{\"type\":\"string\"},"
            + "\"confidence\":{\"type\":\"number\",\"minimum\":0,\"maximum\":1}},"
            + "\"required\":[\"pageNumber\",\"entityType\",\"matchedText\",\"contextText\",\"confidence\"]}}},\"required\":[\"findings\"]}";
    private static final String NAMES = "{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"findings\":{\"type\":\"array\","
            + "\"items\":{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"pageNumber\":{\"type\":\"integer\",\"minimum\":1},"
            + "\"entityType\":{\"type\":\"string\",\"enum\":[\"PERSON_NAME\"]},\"matchedText\":{\"type\":\"string\"},"
            + "\"confidence\":{\"type\":\"number\",\"minimum\":0,\"maximum\":1}},"
            + "\"required\":[\"pageNumber\",\"entityType\",\"matchedText\",\"confidence\"]}}},\"required\":[\"findings\"]}";

    private static final String SHAPE =
            "\"response_format\":{\"type\":\"json_schema\",\"json_schema\":{\"name\":\"answer\",\"strict\":true,\"schema\":";

    @Test
    void twoAdaptersSendTheSameBytes() throws Exception {
        List<String> bodies = Collections.synchronizedList(new ArrayList<>());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = "{\"choices\":[{\"message\":{\"content\":\"{\\\"findings\\\":[]}\"},\"finish_reason\":\"stop\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            for (int i = 0; i < 2; i++) {
                new OpenAiCompatibleSensitiveContentAnalysisAdapter("http://127.0.0.1:" + server.getAddress().getPort(), "m",
                        "", Duration.ofSeconds(30), 1, 1, Duration.ZERO, true, 2048, 2, 14_000)
                        .analyze(new AnalysisRequest(null, List.of(new PageContent(1, "page")),
                                new AnalysisPolicy(Set.of(EntityType.SSN), true)));
            }
        } finally {
            server.stop(0);
        }
        // R25-A3: person name is no longer a kind, so no names request is sent (was 4 bodies, the names one second).
        assertEquals(2, bodies.size());
        assertEquals(bodies.get(0), bodies.get(1));
        assertTrue(bodies.get(0).contains(SHAPE + FIND + "}}"), bodies.get(0));
        assertFalse(bodies.get(0).contains(NAMES), bodies.get(0));
        assertTrue(bodies.get(0).contains("\"messages\":[{\"role\":\"system\",\"content\":"), bodies.get(0));
    }
}
