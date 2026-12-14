package com.securedoc.platform.api.config;

import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import tools.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Warms the deployment-default text model at start without sending customer content: one one-word chat request per
 * AI server, through the one connector's format (task 0139; it was a model preload on one server type before).
 *
 * <p>For a configured server pool, each node is warmed independently. Startup fail-closed means at least one pool node
 * must answer for the exact configured model; a single failed pool member does not take the whole application down
 * when another member is ready. Tenant-specific profiles remain lazy. With no AI set up nothing is warmed.</p>
 */
@Component
@ConditionalOnProperty(prefix = "securedoc.ai", name = "warmup-enabled", havingValue = "true")
public final class AiModelWarmup {

    private static final Logger log = LoggerFactory.getLogger(AiModelWarmup.class);
    /** Task 0026 (#133, #329): loading the AI model at start failed, LV-AI-007. */
    static final String LV_CODE = com.securedoc.platform.domain.error.LvErrorCode.AI_007.code();

    private final AiRuntimeProperties properties;
    private final ObjectMapper objectMapper;

    public AiModelWarmup(AiRuntimeProperties properties, ObjectMapper objectMapper) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @PostConstruct
    void warmUp() {
        if (!properties.isConfigured()) {
            log.info("AI_MODEL_WARMUP_SKIPPED reason=AI_NOT_CONFIGURED");
            return;
        }
        String model = properties.getModel().trim();
        int timeoutSeconds = properties.getWarmupTimeoutSeconds();
        if (timeoutSeconds < 1 || timeoutSeconds > 1800) {
            throw new IllegalArgumentException("AI warm-up timeout must be between 1 and 1800 seconds");
        }

        List<AiServerPoolConfiguration.NodeTarget> targets = resolveTargets();
        int succeeded = 0;
        int failed = 0;
        Exception lastFailure = null;

        for (AiServerPoolConfiguration.NodeTarget target : targets) {
            try {
                warmUpTarget(target, model, timeoutSeconds);
                succeeded++;
            } catch (Exception e) {
                failed++;
                lastFailure = e;
                log.warn("AI_MODEL_WARMUP_NODE_FAILED provider=ai model={} inferenceNodeId={} reason={} code={}",
                        model, target.id(), safeReason(e), LV_CODE);
            }
        }

        if (succeeded == 0 && properties.isWarmupFailOnError()) {
            String reason = lastFailure == null ? "NO_READY_NODE" : safeReason(lastFailure);
            log.error("AI_MODEL_WARMUP_FAILED provider=ai model={} configuredNodes={} readyNodes=0 reason={} failClosed=true code={}",
                    model, targets.size(), reason, LV_CODE);
            throw new IllegalStateException("AI model warm-up failed on every AI server: " + reason, lastFailure);
        }

        if (succeeded == 0) {
            log.warn("AI_MODEL_WARMUP_FAILED provider=ai model={} configuredNodes={} readyNodes=0 failClosed=false code={}",
                    model, targets.size(), LV_CODE);
        } else {
            log.info("AI_MODEL_WARMUP_POOL_READY provider=ai model={} configuredNodes={} readyNodes={} failedNodes={}",
                    model, targets.size(), succeeded, failed);
        }
    }

    private List<AiServerPoolConfiguration.NodeTarget> resolveTargets() {
        if (properties.isPoolEnabled()) {
            return AiServerPoolConfiguration.parse(properties.getPoolNodeUrls());
        }
        return List.of(new AiServerPoolConfiguration.NodeTarget("default", properties.getBaseUrl()));
    }

    private void warmUpTarget(AiServerPoolConfiguration.NodeTarget target, String model, int timeoutSeconds)
            throws Exception {
        long startedNanos = System.nanoTime();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("stream", false);
        payload.put("temperature", 0);
        payload.put("max_tokens", 1);
        // Task 0149: as every request, when set.
        if (!properties.getReasoningEffort().isEmpty()) payload.put("reasoning_effort", properties.getReasoningEffort());
        payload.put("messages", List.of(Map.of("role", "user", "content", "ok")));

        String body = objectMapper.writeValueAsString(payload);
        Duration timeout = Duration.ofSeconds(timeoutSeconds);
        HttpClient client = HttpClient.newBuilder().connectTimeout(timeout).build();
        HttpRequest.Builder request = HttpRequest.newBuilder(
                        OpenAiCompatibleSensitiveContentAnalysisAdapter.chatEndpoint(target.baseUrl()))
                .timeout(timeout)
                .header("Content-Type", "application/json");
        String apiKey = properties.getApiKey();
        if (apiKey != null && !apiKey.isBlank()) request.header("Authorization", "Bearer " + apiKey.trim());

        log.info("AI_MODEL_WARMUP_STARTED provider=ai model={} inferenceNodeId={} timeoutSeconds={}",
                model, target.id(), timeoutSeconds);

        HttpResponse<String> response = client.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new WarmupException("HTTP_" + response.statusCode());
        }

        long durationMs = Duration.ofNanos(System.nanoTime() - startedNanos).toMillis();
        log.info("AI_MODEL_WARMUP_SUCCEEDED provider=ai model={} inferenceNodeId={} durationMs={}",
                model, target.id(), durationMs);
    }

    private static String safeReason(Exception e) {
        if (e instanceof WarmupException warmupException) {
            return warmupException.safeCode;
        }
        return e.getClass().getSimpleName();
    }

    private static final class WarmupException extends RuntimeException {
        private final String safeCode;

        private WarmupException(String safeCode) {
            super(safeCode);
            this.safeCode = safeCode;
        }
    }
}
