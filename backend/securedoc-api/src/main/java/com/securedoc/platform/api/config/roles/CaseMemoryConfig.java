package com.securedoc.platform.api.config.roles;

import com.securedoc.platform.api.config.CaseFieldConfig;

/**
 * Task C3 (design chat 11 Dec 19:48): case memory, moved from ApplicationServiceConfig unchanged: the keyed fingerprint of
 * a value (task 0313) that the case gate, other-label-beats-shape and the evidence record use to recognise the same value
 * across a case's documents. The own case values themselves are read in the detection wiring (AssistantConfig).
 */
@org.springframework.context.annotation.Configuration
public class CaseMemoryConfig {

    /**
     * Task 0313 (a): a keyed fingerprint of an SSN's or ITIN's digits, for the case gate only; null without keys (a local
     * development start), and then the business holds are let go within their document. A fingerprint that cannot be
     * made is null, which keeps the hold.
     */
    public static com.securedoc.platform.application.detection.service.CaseBusinessNumbers.Fingerprints valueFingerprints(
            CaseFieldConfig.Parts parts) {
        if (parts == null || parts.fingerprinter() == null || parts.customer() == null) return null;
        var fingerprinter = parts.fingerprinter();
        var customer = parts.customer();
        return (tenant, digits) -> {
            try {
                return fingerprinter.fingerprint(customer, "lexavault-finding-ssn:" + tenant.value(), digits).text();
            } catch (com.documentplatform.crypto.CryptoException refused) {
                return null;
            }
        };
    }
}
