package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.detection.clerk.ClerkRules.Answer;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.suspects.SuspectList;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import com.securedoc.platform.application.port.out.ClerkPort;
import com.securedoc.platform.application.port.out.ClerkPort.Reply;
import com.securedoc.platform.application.port.out.PageImagePort.PageImage;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0336: the clerk on the vision server: the question asked, the answer read strictly, every failure not answered. */
class ClerkModelAdapterTest {
    private static final PageImage IMAGE = new PageImage(new byte[]{1, 2, 3}, 10, 14);
    private static final Duration ENOUGH = Duration.ofSeconds(30);

    private HttpServer server;
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private volatile String content = "{\"answers\": []}";
    private volatile String finish = "stop";
    private volatile int status = 200;

    @BeforeEach
    void start() throws Exception {
        AiServerRequestLimit.set(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (InputStream in = exchange.getRequestBody()) {
                asked.add(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
            String body = JsonMapper.builderWithJackson2Defaults().build().writeValueAsString(Map.of("choices",
                    List.of(Map.of("message", Map.of("content", content), "finish_reason", finish))));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private ClerkModelAdapter adapter() {
        return new ClerkModelAdapter("http://127.0.0.1:" + server.getAddress().getPort(), "vision-model", "", ENOUGH, true);
    }

    private static List<Suspect> suspects() {
        return SuspectList.of(PageWords.fromText("Reference No. 1111-2222\nSSN 412-55-7531"), true, List.of());
    }

    @Test
    @DisplayName("The question is the profile with the marked suspect list and the asked ids; the image comes first")
    void question() {
        content = "{\"answers\":[{\"id\":2,\"kind\":\"SSN\",\"reason\":\"SSN\"}]}";
        Reply reply = adapter().ask(IMAGE, 1, suspects(), Set.of(2));
        assertTrue(reply.answered());
        assertEquals(Map.of(2, new Answer(2, "SSN", "SSN")), reply.answers());
        String body = asked.get(0);
        assertTrue(body.indexOf("image_url") < body.indexOf("expert document clerk"), "image before text");
        assertTrue(body.contains("Answer only for ids 2."), body);
        assertTrue(body.contains("*2 ["), "the asked id is marked");
        assertTrue(body.contains(" 1 ["), "the other suspect is listed, not marked");
        assertFalse(body.contains("{SUSPECTS}") || body.contains("{IDS}"));
    }

    @Test
    @DisplayName("Only asked ids with a kind are kept; the first answer for an id wins; a fenced answer is read")
    void strictAnswers() {
        var json = JsonMapper.builderWithJackson2Defaults().build();
        Map<Integer, Answer> a = ClerkModelAdapter.answers(json, "```json\n{\"answers\":[{\"id\":2,\"kind\":\"not_sensitive\","
                + "\"reason\":\"Reference No.\"},{\"id\":2,\"kind\":\"SSN\"},{\"id\":9,\"kind\":\"SSN\"},{\"id\":1,\"kind\":\"\"},"
                + "{\"id\":\"x\",\"kind\":\"SSN\"}]}\n```", Set.of(1, 2));
        assertEquals(Map.of(2, new Answer(2, "not_sensitive", "Reference No.")), a);
        assertNull(ClerkModelAdapter.answers(json, "no json here", Set.of(1)));
        assertNull(ClerkModelAdapter.answers(json, "{\"items\": []}", Set.of(1)));
        assertNull(ClerkModelAdapter.answers(json, "{\"answers\": [", Set.of(1)));
        String longReason = "x".repeat(500);
        assertEquals(ClerkModelAdapter.REASON_MAX, ClerkModelAdapter.answers(json,
                "{\"answers\":[{\"id\":1,\"kind\":\"SSN\",\"reason\":\"" + longReason + "\"}]}", Set.of(1)).get(1).reason().length());
    }

    @Test
    @DisplayName("Every failure is 'not answered' with a code: cut short, unreadable, HTTP error, not set up")
    void notAnswered() {
        finish = "length";
        assertEquals(Reply.notAnswered("ANSWER_CUT_SHORT"), adapter().ask(IMAGE, 1, suspects(), Set.of(1)));
        finish = "stop";
        content = "I think it is an SSN";
        assertEquals(Reply.notAnswered("ANSWER_NOT_READABLE"), adapter().ask(IMAGE, 1, suspects(), Set.of(1)));
        status = 400;
        assertEquals(Reply.notAnswered("HTTP_400"), adapter().ask(IMAGE, 1, suspects(), Set.of(1)));
        assertEquals(Reply.notAnswered("AI_NOT_CONFIGURED"),
                new ClerkModelAdapter("", "", "", ENOUGH, true).ask(IMAGE, 1, suspects(), Set.of(1)));
    }

    @Test
    @DisplayName("Nothing asked: no request, an empty answer")
    void nothingAsked() {
        assertEquals(Reply.of(Map.of()), adapter().ask(IMAGE, 1, suspects(), Set.of()));
        assertTrue(asked.isEmpty());
    }

    @Test
    @DisplayName("The profile is versioned and a reply's toString holds no reason")
    void profileAndToString() {
        assertEquals("clerk-profile-1", ClerkPort.PROFILE);
        assertFalse(Reply.of(Map.of(1, new Answer(1, "SSN", "412-55-7531"))).toString().contains("412"));
    }
}
