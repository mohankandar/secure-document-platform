package com.securedoc.platform.application.integration;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * Task 0309b: what LexaVault read from the certificate a sender presented to the proxy. Public facts only: its SHA-256
 * fingerprint (lower-case hex) and its validity dates.
 */
public record PresentedCertificate(String sha256, Instant notBefore, Instant notAfter) {
    public PresentedCertificate {
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(notBefore, "notBefore");
        Objects.requireNonNull(notAfter, "notAfter");
        sha256 = sha256.toLowerCase(Locale.ROOT);
        if (!sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("not a SHA-256 fingerprint");
    }
}
