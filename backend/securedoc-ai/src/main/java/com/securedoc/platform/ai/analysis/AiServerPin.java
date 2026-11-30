package com.securedoc.platform.ai.analysis;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Task 0139 (owner Q15): the install option "local and pinned", off by default. On, an AI server must be on this
 * machine or a private network, and must offer the named model ({@code GET /v1/models}). The chat format states no
 * model digest, so the pin is the model's name on a local server.
 */
public final class AiServerPin {

    public enum Result { APPROVED, NOT_LOCAL, NOT_INSTALLED, NOT_REACHABLE }

    private AiServerPin() {
    }

    public static Result check(String baseUrl, String model, String apiKey) {
        String root = OpenAiCompatibleSensitiveContentAnalysisAdapter.serverRoot(baseUrl == null ? "" : baseUrl);
        try {
            if (!LocalModelServer.isLocal(URI.create(root + "/").getHost())) return Result.NOT_LOCAL;
        } catch (IOException | IllegalArgumentException unknown) {
            return Result.NOT_LOCAL;
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(root + "/v1/models"))
                .timeout(Duration.ofSeconds(10)).GET();
        if (apiKey != null && !apiKey.isBlank()) request.header("Authorization", "Bearer " + apiKey.trim());
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return Result.NOT_REACHABLE;
            JsonNode models = JsonMapper.builderWithJackson2Defaults().build().readTree(response.body()).path("data");
            for (JsonNode candidate : models) {
                if (model.trim().equals(candidate.path("id").asString(""))) return Result.APPROVED;
            }
            return Result.NOT_INSTALLED;
        } catch (IOException | RuntimeException e) {
            return Result.NOT_REACHABLE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.NOT_REACHABLE;
        }
    }
}
