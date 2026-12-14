package com.securedoc.platform.application.intake.polling;

import java.time.Duration;

/**
 * Task 0308: the source answered 429 or 503: it is busy, not failing. The caller waits ({@link #retryAfter()}, from the
 * source's Retry-After when it sent one) and asks for less at once; the try is not counted as a failure.
 */
public class PollingSourceBusyException extends PollingSourceException {
    public static final String CATEGORY = "POLL_SOURCE_BUSY";
    /** Waited when the source sends no Retry-After. */
    public static final Duration DEFAULT_WAIT = Duration.ofSeconds(60);
    /** A Retry-After longer than this is cut to it. */
    public static final Duration MAX_WAIT = Duration.ofHours(1);
    private final Duration retryAfter;

    public PollingSourceBusyException(Duration retryAfter) {
        super(CATEGORY, "Polling source is busy");
        Duration wait = retryAfter == null || retryAfter.isNegative() || retryAfter.isZero() ? DEFAULT_WAIT : retryAfter;
        this.retryAfter = wait.compareTo(MAX_WAIT) > 0 ? MAX_WAIT : wait;
    }

    public Duration retryAfter() { return retryAfter; }
}
