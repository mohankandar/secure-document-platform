package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.detection.clerk.ClerkQuestion;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Answer;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import com.securedoc.platform.application.port.out.ClerkPort;
import com.securedoc.platform.application.port.out.PageImagePort.PageImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Task 0336: the clerk on the vision server (the customer's OpenAI-compatible link, as {@link VisionModelAdapter}),
 * with its own versioned question ({@link ClerkPort#PROFILE}, the prompt of PoC 0329c/0329d, variant C1). The page
 * image first, then the question, as the vision model is asked. Every failure is "not answered" with a code; nothing
 * the model wrote is logged.
 */
public final class ClerkModelAdapter implements ClerkPort {
    private static final Logger log = LoggerFactory.getLogger(ClerkModelAdapter.class);

    /** A reason longer than this is cut; it is a quote of printed words, never kept or logged. */
    static final int REASON_MAX = 200;
    static final int ANSWER_TOKENS = 4096;
    private static final int ATTEMPTS = 2;

    private final String prompt;
    private final String model;
    private final String apiKey;
    private final Duration timeout;
    private final boolean localOnly;
    private final URI chat;
    private final HttpClient http;
    private final ObjectMapper json;
    private volatile String reasoningEffort = "";

    /** A blank link or model is allowed: the clerk is then not set up and every page is not answered. */
    public ClerkModelAdapter(String baseUrl, String model, String apiKey, Duration timeout, boolean localOnly) {
        this.prompt = prompt(PROFILE);
        boolean configured = baseUrl != null && !baseUrl.isBlank() && model != null && !model.isBlank();
        this.model = model == null ? "" : model.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.localOnly = localOnly;
        this.chat = configured ? OpenAiCompatibleSensitiveContentAnalysisAdapter.resolveChatEndpoint(baseUrl) : null;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        this.json = JsonMapper.builderWithJackson2Defaults().build();
    }

    public ClerkModelAdapter withReasoningEffort(String effort) {
        this.reasoningEffort = effort == null ? "" : effort.trim();
        return this;
    }

    public boolean configured() {
        return chat != null;
    }

    @Override
    public Reply ask(PageImage image, int page, List<Suspect> suspects, Set<Integer> asked) {
        if (asked.isEmpty()) return Reply.of(Map.of());
        try {
            if (chat == null) return notAnswered(page, "AI_NOT_CONFIGURED");
            if (localOnly && !LocalModelServer.isLocal(chat.getHost())) return notAnswered(page, "SERVER_NOT_LOCAL");
            String text = question(suspects, asked);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("stream", false);
            body.put("temperature", 0);
            body.put("max_tokens", ANSWER_TOKENS);
            if (!reasoningEffort.isEmpty()) body.put("reasoning_effort", reasoningEffort);
            body.put("messages", List.of(Map.of("role", "user", "content", List.of(
                    Map.of("type", "image_url", "image_url", Map.of("url",
                            "data:image/png;base64," + Base64.getEncoder().encodeToString(image.png()))),
                    Map.of("type", "text", "text", text)))));
            HttpRequest.Builder builder = HttpRequest.newBuilder(chat).timeout(timeout)
                    .header("Content-Type", "application/json");
            if (!apiKey.isBlank()) builder.header("Authorization", "Bearer " + apiKey);
            HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
            for (int attempt = 1; ; attempt++) {
                long started = System.nanoTime();
                AiRequestLog.started();
                HttpResponse<byte[]> response;
                try {
                    response = AiServerRequestLimit.send(chat,
                            () -> http.send(request, HttpResponse.BodyHandlers.ofByteArray()));
                } catch (HttpTimeoutException timedOut) {
                    AiRequestLog.done(AiRequestLog.Kind.VISION, AiRequestLog.millisSince(started), 0, 0, "TIMEOUT", false);
                    return notAnswered(page, "TIMEOUT");
                } catch (IOException failed) {
                    AiRequestLog.done(AiRequestLog.Kind.VISION, AiRequestLog.millisSince(started), 0, 0, "IO_FAILED", false);
                    if (attempt < ATTEMPTS) continue;
                    return notAnswered(page, "NOT_AVAILABLE");
                } finally {
                    AiRequestLog.ended();
                }
                long millis = AiRequestLog.millisSince(started);
                int status = response.statusCode();
                if (status == 200) return reply(response.body(), page, asked, millis);
                AiRequestLog.done(AiRequestLog.Kind.VISION, millis, 0, 0, "HTTP_" + status, false);
                if ((status == 429 || status >= 500) && attempt < ATTEMPTS) continue;
                return notAnswered(page, "HTTP_" + status);
            }
        } catch (IOException e) {
            return notAnswered(page, "NOT_AVAILABLE");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The clerk's question was interrupted");
        }
    }

    /** The question for one page: the profile with the marked suspect list and the asked ids. */
    String question(List<Suspect> suspects, Set<Integer> asked) {
        return prompt.replace("{SUSPECTS}", ClerkQuestion.suspectList(suspects, asked))
                .replace("{IDS}", ClerkQuestion.ids(asked));
    }

    private Reply reply(byte[] body, int page, Set<Integer> asked, long millis) {
        try {
            JsonNode envelope = json.readTree(body);
            JsonNode choice = envelope.path("choices").path(0);
            String finish = choice.path("finish_reason").asString("none");
            AiRequestLog.done(AiRequestLog.Kind.VISION, millis, envelope.path("usage").path("prompt_tokens").asLong(0),
                    envelope.path("usage").path("completion_tokens").asLong(0), finish, true);
            if (choice.isMissingNode() || "length".equals(finish)) return notAnswered(page, "ANSWER_CUT_SHORT");
            Map<Integer, Answer> answers = answers(json, choice.path("message").path("content").asString(""), asked);
            return answers == null ? notAnswered(page, "ANSWER_NOT_READABLE") : Reply.of(answers);
        } catch (JacksonException notAnAnswer) {
            return notAnswered(page, "ANSWER_NOT_READABLE");
        }
    }

    /**
     * The answers for the asked ids, read leniently (a fenced or prefixed JSON object is fine) and strictly (only asked
     * ids, a kind word and a reason; the first answer for an id kept; anything else dropped). Null when the content
     * holds no JSON object with an "answers" list.
     */
    static Map<Integer, Answer> answers(ObjectMapper json, String content, Set<Integer> asked) {
        if (content == null) return null;
        int open = content.indexOf('{'), close = content.lastIndexOf('}');
        if (open < 0 || close <= open) return null;
        JsonNode root;
        try {
            root = json.readTree(content.substring(open, close + 1));
        } catch (JacksonException notJson) {
            return null;
        }
        JsonNode list = root.path("answers");
        if (!list.isArray()) return null;
        Map<Integer, Answer> out = new LinkedHashMap<>();
        for (JsonNode a : list) {
            if (!a.path("id").isIntegralNumber() && !a.path("id").asString("").matches("\\d{1,6}")) continue;
            int id = a.path("id").asInt();
            String kind = a.path("kind").asString("").trim();
            if (!asked.contains(id) || kind.isEmpty() || out.containsKey(id)) continue;
            String reason = a.path("reason").asString("");
            out.put(id, new Answer(id, kind, reason.length() > REASON_MAX ? reason.substring(0, REASON_MAX) : reason));
        }
        return out;
    }

    private static Reply notAnswered(int page, String code) {
        // Codes only: no value and no answer text.
        log.warn("CLERK_PAGE_NOT_ANSWERED page={} reasonCode={} profile={}", page, code, PROFILE);
        return Reply.notAnswered(code);
    }

    static String prompt(String profile) {
        try (InputStream in = ClerkModelAdapter.class.getResourceAsStream("/" + profile + ".txt")) {
            if (in == null) throw new IllegalStateException(profile + " is missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
        } catch (IOException e) {
            throw new IllegalStateException(profile + " could not be read");
        }
    }
}
