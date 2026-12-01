package com.securedoc.platform.ai.analysis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Task 0152: one place that knows the AI requests: how many are in flight, a DEBUG {@code AI_REQUEST} line per request
 * (time, tokens in and out, finish reason), a WARN {@code AI_REQUEST_SLOW} when one takes more than
 * {@value #SLOW_FACTOR} times the running average of its kind, and the average answer time over a recent window for
 * {@code PIPELINE_STATUS}. Times, counts and codes only; never a prompt, an answer or a page.
 */
public final class AiRequestLog {

    /** Text (the reader's pages) or vision (one page picture). */
    public enum Kind { TEXT, VISION }

    static final int SLOW_FACTOR = 3;
    /** The running average uses the last this many answers of a kind ... */
    static final int AVERAGE_OF = 50;
    /** ... and says nothing about slowness before this many. */
    static final int MIN_SAMPLES = 5;
    /** Answers kept for the window average. */
    static final Duration KEEP = Duration.ofMinutes(10);

    private static final Logger log = LoggerFactory.getLogger(AiRequestLog.class);
    private static final AtomicInteger IN_FLIGHT = new AtomicInteger();
    private static final Map<Kind, Deque<long[]>> ANSWERS = new EnumMap<>(Kind.class);
    private static volatile Clock clock = Clock.systemUTC();

    static {
        for (Kind kind : Kind.values()) ANSWERS.put(kind, new ArrayDeque<>());
    }

    private AiRequestLog() {
    }

    /** A request is sent; pair with {@link #ended()}. */
    public static void started() {
        IN_FLIGHT.incrementAndGet();
    }

    /** The request has its answer (or failed). */
    public static void ended() {
        IN_FLIGHT.updateAndGet(n -> Math.max(0, n - 1));
    }

    /** AI requests sent and not yet answered, on this server. */
    public static int inFlight() {
        return IN_FLIGHT.get();
    }

    /**
     * One request is done: its DEBUG line, and a WARN line when it took more than {@value #SLOW_FACTOR} times the
     * running average of its kind (after {@value #MIN_SAMPLES} answers). Only answered requests (HTTP 2xx) count
     * toward the averages. {@code outcome} is the answer's finish reason or a code such as {@code HTTP_503}.
     */
    public static void done(Kind kind, long millis, long tokensIn, long tokensOut, String outcome, boolean answered) {
        String safeOutcome = outcome == null || !outcome.matches("[A-Za-z0-9_]{1,40}") ? "unknown" : outcome;
        log.debug("AI_REQUEST kind={} ms={} tokensIn={} tokensOut={} finish={}", kind, millis, tokensIn, tokensOut, safeOutcome);
        if (!answered) return;
        OptionalLong average;
        synchronized (ANSWERS) {
            Deque<long[]> answers = ANSWERS.get(kind);
            average = runningAverage(answers);
            long now = clock.millis();
            answers.addLast(new long[]{now, millis});
            while (!answers.isEmpty() && answers.peekFirst()[0] < now - KEEP.toMillis()) answers.removeFirst();
            while (answers.size() > 2_000) answers.removeFirst();
        }
        if (average.isPresent() && millis > SLOW_FACTOR * average.getAsLong()) {
            log.warn("AI_REQUEST_SLOW kind={} ms={} averageMs={} tokensIn={} tokensOut={} finish={}", kind, millis,
                    average.getAsLong(), tokensIn, tokensOut, safeOutcome);
        }
    }

    /** The average answer time of a kind over the last {@code window}; empty when there was no answer. */
    public static OptionalLong averageMillis(Kind kind, Duration window) {
        long from = clock.millis() - window.toMillis();
        synchronized (ANSWERS) {
            long sum = 0;
            int n = 0;
            for (long[] answer : ANSWERS.get(kind)) {
                if (answer[0] >= from) {
                    sum += answer[1];
                    n++;
                }
            }
            return n == 0 ? OptionalLong.empty() : OptionalLong.of(sum / n);
        }
    }

    private static OptionalLong runningAverage(Deque<long[]> answers) {
        if (answers.size() < MIN_SAMPLES) return OptionalLong.empty();
        long sum = 0;
        int n = 0;
        var it = answers.descendingIterator();
        while (it.hasNext() && n < AVERAGE_OF) {
            sum += it.next()[1];
            n++;
        }
        return OptionalLong.of(sum / n);
    }

    /** Milliseconds since {@code startedNanos} ({@link System#nanoTime()}). */
    public static long millisSince(long startedNanos) {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    /** For tests only. */
    static void reset(Clock testClock) {
        synchronized (ANSWERS) {
            ANSWERS.values().forEach(Deque::clear);
        }
        IN_FLIGHT.set(0);
        clock = testClock == null ? Clock.systemUTC() : testClock;
    }

    static Instant now() {
        return clock.instant();
    }
}
