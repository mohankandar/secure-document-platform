package com.securedoc.platform.api.config;

import com.securedoc.platform.ai.analysis.AiServerPin;
import com.securedoc.platform.domain.error.LvErrorCode;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Task 0110, made an install option by task 0139 (owner Q15; {@code securedoc.ai.pin-enabled}, off by default). On, the
 * start is refused when an AI server is not local (LV-AI-006) or does not offer the named model (LV-AI-008): the text
 * server (or every pool node) and the vision server. A server that does not answer at start is logged; the start goes
 * on and the AI health check reports it. Off, or with no AI link set, nothing is checked.
 */
@Component
public final class AiPinStartCheck {

    private static final Logger log = LoggerFactory.getLogger(AiPinStartCheck.class);

    private final AiRuntimeProperties properties;
    private final String visionBaseUrl;
    private final String visionModel;

    public AiPinStartCheck(AiRuntimeProperties properties,
                           @Value("${securedoc.ai.vision.base-url:}") String visionBaseUrl,
                           @Value("${securedoc.ai.vision.model:}") String visionModel) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.visionBaseUrl = visionBaseUrl == null ? "" : visionBaseUrl.trim();
        this.visionModel = visionModel == null ? "" : visionModel.trim();
    }

    @PostConstruct
    void check() {
        if (!properties.isPinEnabled() || !properties.isConfigured()) return;
        String model = properties.getModel().trim();
        List<String[]> servers = new ArrayList<>();
        for (String server : textServers()) servers.add(new String[]{server, model});
        if (!visionModel.isEmpty()) {
            servers.add(new String[]{visionBaseUrl.isEmpty() ? properties.getBaseUrl() : visionBaseUrl, visionModel});
        }
        for (String[] server : servers) {
            AiServerPin.Result result = AiServerPin.check(server[0], server[1], properties.getApiKey());
            switch (result) {
                case APPROVED -> log.info("AI_MODEL_APPROVED model={}", server[1]);
                case NOT_REACHABLE -> log.warn("AI_MODEL_NOT_CHECKED code={} reasonCode=NOT_REACHABLE model={}",
                        LvErrorCode.AI_001.code(), server[1]);
                case NOT_LOCAL -> throw new IllegalStateException(LvErrorCode.AI_006.code()
                        + ": the AI server is not on this machine or a private network: " + server[0]);
                case NOT_INSTALLED -> throw new IllegalStateException(LvErrorCode.AI_008.code()
                        + ": the model " + server[1] + " is not offered by " + server[0]
                        + ". Install it on the AI server, or name the model it offers, and start again.");
            }
        }
    }

    private List<String> textServers() {
        if (!properties.isPoolEnabled()) return List.of(properties.getBaseUrl());
        return AiServerPoolConfiguration.parse(properties.getPoolNodeUrls()).stream()
                .map(AiServerPoolConfiguration.NodeTarget::baseUrl).toList();
    }
}
