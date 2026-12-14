package com.securedoc.platform.api.config;

import com.securedoc.platform.ai.analysis.AiServerPin;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Task 0110, hardening; task 0139 (owner Q15): "local and pinned" is an install option, off by default. On, every AI
 * server (text and vision) must be local (LV-AI-006) and must list the named model in {@code GET /v1/models}
 * (LV-AI-008). Off, nothing is checked. (The model digest pin of task 0110 is gone: the chat format states no digest.)
 */
class AiPinStartCheckTest {

    private HttpServer server;
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            asked.add(exchange.getRequestURI().getPath());
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            authorizations.add(authorization == null ? "" : authorization);
            byte[] body = ("{\"object\":\"list\",\"data\":[{\"id\":\"other-model\",\"object\":\"model\"},"
                    + "{\"id\":\"text-model\",\"object\":\"model\"},{\"id\":\"vision-model\",\"object\":\"model\"}]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static AiRuntimeProperties properties(String baseUrl, String model, boolean pin) {
        AiRuntimeProperties properties = new AiRuntimeProperties();
        properties.setBaseUrl(baseUrl);
        properties.setModel(model);
        properties.setPinEnabled(pin);
        return properties;
    }

    private static AiPinStartCheck check(String baseUrl, String model) {
        return new AiPinStartCheck(properties(baseUrl, model, true), "", "");
    }

    @Test
    void theOptionIsOffByDefaultAndThenNothingIsChecked() {
        assertThat(new AiRuntimeProperties().isPinEnabled()).isFalse();
        // Not local, and a model the server does not offer: with the option off the start goes on, nothing asked.
        assertThatCode(() -> new AiPinStartCheck(properties("http://203.0.113.7:8000", "text-model", false), "", "")
                .check()).doesNotThrowAnyException();
        assertThatCode(() -> new AiPinStartCheck(properties(url(), "missing-model", false), url(), "missing-vision")
                .check()).doesNotThrowAnyException();
        assertThat(asked).isEmpty();
    }

    @Test
    void aLocalServerThatListsTheModelStarts() {
        assertThatCode(() -> check(url(), "text-model").check()).doesNotThrowAnyException();
        assertThat(asked).containsExactly("/v1/models");
        assertThat(AiServerPin.check(url() + "/v1", "text-model", "")).isEqualTo(AiServerPin.Result.APPROVED);
    }

    @Test
    void aModelNotListedRefusesTheStart() {
        assertThatThrownBy(() -> check(url(), "missing-model").check())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LV-AI-008").hasMessageContaining("missing-model");
        assertThat(AiServerPin.check(url(), "missing-model", "")).isEqualTo(AiServerPin.Result.NOT_INSTALLED);
    }

    @Test
    void theVisionServerIsCheckedToo() {
        assertThatCode(() -> new AiPinStartCheck(properties(url(), "text-model", true), "", "vision-model").check())
                .doesNotThrowAnyException();
        assertThat(asked).hasSize(2);
        assertThatThrownBy(() -> new AiPinStartCheck(properties(url(), "text-model", true), url(), "missing-vision")
                .check()).hasMessageContaining("LV-AI-008").hasMessageContaining("missing-vision");
        assertThatThrownBy(() -> new AiPinStartCheck(properties(url(), "text-model", true), "http://203.0.113.7:8000",
                "vision-model").check()).hasMessageContaining("LV-AI-006");
    }

    @Test
    void aServerOnTheInternetRefusesTheStart() {
        assertThatThrownBy(() -> check("http://203.0.113.7:8000", "text-model").check())
                .hasMessageContaining("LV-AI-006");
        assertThat(AiServerPin.check("http://203.0.113.7:8000", "text-model", ""))
                .isEqualTo(AiServerPin.Result.NOT_LOCAL);
    }

    @Test
    void theKeyIsSentWhenSet() {
        assertThat(AiServerPin.check(url(), "text-model", "test-key")).isEqualTo(AiServerPin.Result.APPROVED);
        assertThat(authorizations).containsExactly("Bearer test-key");
    }

    @Test
    void aServerThatDoesNotAnswerIsLoggedAndTheStartGoesOn() {
        // Nothing listens on port 1 of this machine.
        assertThatCode(() -> check("http://127.0.0.1:1", "text-model").check()).doesNotThrowAnyException();
        assertThat(AiServerPin.check("http://127.0.0.1:1", "text-model", "")).isEqualTo(AiServerPin.Result.NOT_REACHABLE);
    }

    @Test
    void theRulesAloneOrNoAiSetUpIsNotChecked() {
        AiRuntimeProperties heuristic = properties("http://203.0.113.7:8000", "text-model", true);
        heuristic.setProvider("heuristic");
        assertThatCode(() -> new AiPinStartCheck(heuristic, "", "").check()).doesNotThrowAnyException();
        assertThatCode(() -> new AiPinStartCheck(properties("", "", true), "", "").check()).doesNotThrowAnyException();
        assertThatCode(() -> new AiPinStartCheck(properties("http://203.0.113.7:8000", "", true), "", "").check())
                .doesNotThrowAnyException();
    }
}
