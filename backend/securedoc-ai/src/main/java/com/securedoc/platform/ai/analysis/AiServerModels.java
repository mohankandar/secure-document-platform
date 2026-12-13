package com.securedoc.platform.ai.analysis;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Task 0351 (design note (d)): the models an AI server offers ({@code GET /v1/models}, as {@link AiServerPin} asks), so
 * Platform Operations can choose only a model the server has. Empty when the server does not answer: then no model can be
 * chosen (the change is refused, never guessed).
 */
public final class AiServerModels {

    private AiServerModels() {
    }

    public static Optional<List<String>> offered(String baseUrl, String apiKey) {
        String root = OpenAiCompatibleSensitiveContentAnalysisAdapter.serverRoot(baseUrl == null ? "" : baseUrl);
        if (root.isBlank()) return Optional.empty();
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(root + "/v1/models"))
                    .timeout(Duration.ofSeconds(10)).GET();
            if (apiKey != null && !apiKey.isBlank()) request.header("Authorization", "Bearer " + apiKey.trim());
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return Optional.empty();
            return Optional.of(names(response.body()));
        } catch (IOException | RuntimeException notAnswered) {
            return Optional.empty();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    /** The model ids of a {@code /v1/models} answer, in its order. */
    static List<String> names(String body) {
        List<String> out = new ArrayList<>();
        JsonNode models = JsonMapper.builderWithJackson2Defaults().build().readTree(body).path("data");
        for (JsonNode model : models) {
            String id = model.path("id").asString("").strip();
            if (!id.isEmpty() && !out.contains(id)) out.add(id);
        }
        return out;
    }
}
