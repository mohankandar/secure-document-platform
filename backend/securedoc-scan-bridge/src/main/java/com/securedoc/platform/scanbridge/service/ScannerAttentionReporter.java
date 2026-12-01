package com.securedoc.platform.scanbridge.service;

import com.securedoc.platform.scanbridge.config.ScanBridgeProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Task 0154 (design chat 1 Dec 2026): LexaVault can't call the bridge (it listens on its own machine only), so the
 * bridge tells LexaVault how many scans wait for IT. It reports when the count changes, and every 15 minutes in any
 * case so that LexaVault knows the count is current: a report older than an hour is read there as "not known".
 * A failed report is tried again at the next check; it never touches the scans themselves.
 */
@Service
public class ScannerAttentionReporter {
    private static final Logger log = LoggerFactory.getLogger(ScannerAttentionReporter.class);
    static final Duration REPEAT_EVERY = Duration.ofMinutes(15);

    private final ScanBridgeProperties properties;
    private final ScanSessionService sessions;
    private final LexaVaultScannerDeliveryClient client;
    private final Clock clock;
    private ScanSessionService.AttentionSummary lastSent;
    private Instant lastSentAt;
    private String lastFailure;

    @Autowired
    public ScannerAttentionReporter(ScanBridgeProperties properties, ScanSessionService sessions,
                                    LexaVaultScannerDeliveryClient client) {
        this(properties, sessions, client, Clock.systemUTC());
    }

    ScannerAttentionReporter(ScanBridgeProperties properties, ScanSessionService sessions,
                             LexaVaultScannerDeliveryClient client, Clock clock) {
        this.properties = properties;
        this.sessions = sessions;
        this.client = client;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${securedoc.scan-bridge.attention-report.initial-delay-ms:10000}",
            fixedDelayString = "${securedoc.scan-bridge.attention-report.check-interval-ms:60000}")
    public synchronized void reportIfDue() {
        if (!properties.isEnabled()) return;
        Instant now = clock.instant();
        ScanSessionService.AttentionSummary current = sessions.attentionSummary();
        boolean changed = lastSent == null || !Objects.equals(lastSent, current);
        boolean due = lastSentAt == null || !now.isBefore(lastSentAt.plus(REPEAT_EVERY));
        if (!changed && !due) return;
        try {
            client.reportAttention(current.count(), current.oldestSince());
            lastSent = current;
            lastSentAt = now;
            if (lastFailure != null) log.info("SCAN_BRIDGE_ATTENTION_REPORT_RESTORED");
            lastFailure = null;
        } catch (LexaVaultScannerDeliveryClient.DeliveryException ex) {
            // Told once per code, not every minute; the next check tries again.
            if (!ex.safeCode().equals(lastFailure)) log.warn("SCAN_BRIDGE_ATTENTION_REPORT_FAILED code={}", ex.safeCode());
            lastFailure = ex.safeCode();
        }
    }
}
