package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.roles.AssistantConfig;
import com.securedoc.platform.api.config.roles.ClerkConfig;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.PageContent;
import com.securedoc.platform.application.resilience.SelectiveRetryExecutor;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0139 (owner): with no AI link or no text model the app's wiring builds the "not configured" AI: every question
 * is answered with AI_NOT_CONFIGURED (never retried, never sent anywhere), and no AI outage is ever found, so those
 * pages go to a person instead of waiting. The bean methods are called directly; no AI server is called.
 */
class AiNotConfiguredWiringTest {

    @Test
    void theDefaultsAreTheOneConnectorWithNothingSetUp() {
        AiRuntimeProperties defaults = new AiRuntimeProperties();
        assertEquals("openai-compatible", defaults.getProvider());
        assertEquals("", defaults.getBaseUrl());
        assertEquals("", defaults.getModel());
        assertFalse(defaults.isConfigured());
        assertFalse(defaults.isHeuristic());
    }

    @Test
    void aBlankLinkOrModelBuildsTheNotConfiguredAi() {
        List<Consumer<AiRuntimeProperties>> setUps = List.of(
                p -> { },
                p -> p.setModel("text-model"),
                p -> p.setBaseUrl("http://127.0.0.1:1"),
                p -> {
                    p.setBaseUrl("  ");
                    p.setModel("text-model");
                },
                p -> {
                    p.setPoolEnabled(true);
                    p.setPoolNodeUrls("a=http://127.0.0.1:1");
                });
        for (Consumer<AiRuntimeProperties> setUp : setUps) {
            AiRuntimeProperties properties = new AiRuntimeProperties();
            setUp.accept(properties);
            assertFalse(properties.isConfigured());
            TechnicalDependencyException failure = assertThrows(TechnicalDependencyException.class,
                    () -> port(properties).analyze(List.of(new PageContent(1, "Borrower SSN: 412-55-7531"))));
            assertEquals(TechnicalFailureCode.AI_NOT_CONFIGURED, failure.failureCode());
            assertFalse(failure.retryable(), "never retried");
        }
    }

    @Test
    void theNotConfiguredAiHasNothingToSayAboutBlankPages() {
        assertTrue(port(new AiRuntimeProperties()).analyze(List.of(new PageContent(1, " "))).findings().isEmpty());
    }

    @Test
    void noAiSetUpIsNeverAnOutage() {
        AiRuntimeProperties none = new AiRuntimeProperties();
        assertFalse(ApplicationServiceConfig.aiOutage(none, "", "", 60).confirms(), "nothing waits for an AI not set up");

        AiRuntimeProperties heuristic = new AiRuntimeProperties();
        heuristic.setProvider("heuristic");
        assertFalse(ApplicationServiceConfig.aiOutage(heuristic, "", "", 60).confirms());

        // Set up but unreachable (nothing listens on port 1 of this machine): that is an outage.
        AiRuntimeProperties unreachable = new AiRuntimeProperties();
        unreachable.setBaseUrl("http://127.0.0.1:1");
        unreachable.setModel("text-model");
        assertTrue(unreachable.isConfigured());
        assertTrue(ApplicationServiceConfig.aiOutage(unreachable, "", "", 60).confirms());
    }

    @Test
    void theVisionModelUsesTheAiLinkUnlessItHasItsOwn() {
        AiRuntimeProperties ai = new AiRuntimeProperties();
        ai.setBaseUrl("http://ai:8000");
        assertEquals("http://ai:8000", ClerkConfig.visionLink("", ai));
        assertEquals("http://ai:8000", ClerkConfig.visionLink(null, ai));
        assertEquals("http://vision:8001", ClerkConfig.visionLink(" http://vision:8001 ", ai));
    }

    @Test
    void anUnknownProviderIsRefused() {
        AiRuntimeProperties other = new AiRuntimeProperties();
        other.setProvider("another-provider");
        other.setBaseUrl("http://127.0.0.1:1");
        other.setModel("text-model");
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> port(other));
        assertTrue(refused.getMessage().contains("openai-compatible"), refused.getMessage());
    }

    private static SensitiveContentAnalysisPort port(AiRuntimeProperties properties) {
        return new AssistantConfig().sensitiveContentAnalysisPort(properties,
                new SelectiveRetryExecutor(1, Duration.ZERO));
    }
}
