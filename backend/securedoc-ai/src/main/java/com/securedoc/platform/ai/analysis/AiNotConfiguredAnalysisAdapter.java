package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;

/**
 * Task 0139 (owner): no AI link or text model is set. The app starts; every question to the AI is answered with
 * {@link TechnicalFailureCode#AI_NOT_CONFIGURED}, never retried, and the detection service sends the pages that need
 * the AI to a person.
 */
public final class AiNotConfiguredAnalysisAdapter implements SensitiveContentAnalysisPort {

    @Override
    public AnalysisOutput analyze(AnalysisRequest request) {
        if (request.pages().stream().allMatch(page -> page.text().isBlank())) return new AnalysisOutput(java.util.List.of());
        throw new TechnicalDependencyException(TechnicalDependency.AI, TechnicalFailureCode.AI_NOT_CONFIGURED, false,
                "No AI server is set up", null);
    }
}
