package com.securedoc.platform.application.port.in;

import com.securedoc.platform.application.manual.command.ManualFallbackCommand;
import com.securedoc.platform.application.manual.result.ManualFallbackDetail;

public interface StartManualFallbackUseCase {
    ManualFallbackDetail execute(ManualFallbackCommand command);

    /** Read-only eligibility check; the start command revalidates before changing state. */
    void validateEligibility(ManualFallbackCommand command);

    /** Task 0151: the reference IT was given for the stopped case (its latest incident), if any. */
    default java.util.Optional<String> itReference(ManualFallbackCommand command) {
        return java.util.Optional.empty();
    }
}
