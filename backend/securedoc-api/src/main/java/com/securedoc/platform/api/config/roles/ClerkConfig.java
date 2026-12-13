package com.securedoc.platform.api.config.roles;

import com.securedoc.platform.api.config.AiRuntimeProperties;
import java.time.Duration;
import org.springframework.context.annotation.Bean;

/**
 * Task C3 (design chat 11 Dec 19:48): the clerk's wiring (the vision model, tasks 0064 and 0139), moved from
 * ApplicationServiceConfig unchanged. The final check and the AI outage check use the same link (visionLink).
 *
 * <p>Business name (owner 12 Dec 15:44): part of <b>the first check: the clerk and assistants</b>.
 */
@org.springframework.context.annotation.Configuration
public class ClerkConfig {

    /**
     * Task 0064, task 0139: the vision model, through the one connector's format. Its link is the AI link unless it has
     * its own. No link or no vision model: the routed pages go to a person. Local only when the pin option is on.
     */
    @Bean
    public com.securedoc.platform.application.port.out.VisionModelPort visionModelPort(
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.base-url:}") String baseUrl,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.model:}") String model,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.timeout-seconds:180}") int timeoutSeconds,
            @org.springframework.beans.factory.annotation.Value("${securedoc.ai.vision.max-output-tokens:4096}") int maxOutputTokens,
            AiRuntimeProperties ai) {
        // Task 0351 step 4: one connector per picture model; a case's engine profile chooses (the install's: as before).
        java.util.function.Function<String, com.securedoc.platform.application.port.out.VisionModelPort> forModel =
                m -> new com.securedoc.platform.ai.analysis.VisionModelAdapter(visionLink(baseUrl, ai), m, ai.getApiKey(),
                        Duration.ofSeconds(Math.max(1, timeoutSeconds)), ai.isPinEnabled())
                        .withReasoningEffort(ai.getReasoningEffort()).withMaxOutputTokens(maxOutputTokens);
        return com.securedoc.platform.application.settings.engine.CaseModelRouting.picture(forModel.apply(model), model,
                forModel);
    }

    /** Task 0139: the vision model's link: its own when set, else the AI link. */
    public static String visionLink(String visionBaseUrl, AiRuntimeProperties ai) {
        return visionBaseUrl == null || visionBaseUrl.isBlank() ? ai.getBaseUrl() : visionBaseUrl.trim();
    }
}
