package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.domain.pipeline.PipelineJob;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0297 (design chat 9 Dec 01:10): a page the reading service did not read while the service still answers its
 * health check (busy, not down: B's ts1w round, three connect timeouts under a full CPU) makes the job wait, without using
 * a try, for growing delays; only after the last wait does the document fail, closed, as
 * {@link TechnicalFailureCode#READING_SERVICE_BUSY} (LV-PRC-012). A service that is down is {@link ReadingOutage}'s.
 *
 * <p>The number of waits so far is kept in the job's own last detail ({@code WAITING_FOR_BUSY_READING wait=2 of=5}), so
 * nothing is stored elsewhere; a new job (the next stage) starts again at none. Switched off
 * ({@code securedoc.reading.busy-wait.enabled=false}) a page not read fails the document at once, as before 0297.
 */
public final class ReadingBusyWait {

    public static final String WAITING_FOR_BUSY_READING = "WAITING_FOR_BUSY_READING";
    /** The default delays: about 15.5 minutes in all. */
    public static final String DEFAULT_DELAYS = "30s,60s,120s,240s,480s";

    private static final Pattern DETAIL = Pattern.compile("^" + WAITING_FOR_BUSY_READING + " wait=(\\d{1,3}) of=\\d{1,3}$");
    private static final Pattern DELAY = Pattern.compile("(\\d{1,5})(s|m)");
    private static final int MOST_WAITS = 20;

    private final boolean enabled;
    private final List<Duration> delays;

    /** As before 0297: a page not read while the service answers fails the document at once. */
    public static ReadingBusyWait off() {
        return new ReadingBusyWait(false, List.of());
    }

    public ReadingBusyWait(boolean enabled, List<Duration> delays) {
        this.delays = List.copyOf(delays);
        if (enabled) {
            if (this.delays.isEmpty() || this.delays.size() > MOST_WAITS) {
                throw new IllegalArgumentException("busy-wait delays: 1 to " + MOST_WAITS + " needed");
            }
            for (Duration d : this.delays) {
                if (d.isNegative() || d.isZero() || d.compareTo(Duration.ofHours(1)) > 0) {
                    throw new IllegalArgumentException("busy-wait delays: each above 0 and at most 1 hour");
                }
            }
        }
        this.enabled = enabled;
    }

    /**
     * The setting's delays ({@code 30s,60s,2m}). Anything else is refused, so a wrong setting stops the start (fail
     * closed) rather than waiting for a time nobody meant.
     */
    public static ReadingBusyWait of(boolean enabled, String delays) {
        if (!enabled) return off();
        if (delays == null || delays.isBlank()) throw new IllegalArgumentException("busy-wait delays: empty");
        List<Duration> parsed = new ArrayList<>();
        for (String part : delays.split(",")) {
            Matcher m = DELAY.matcher(part.trim().toLowerCase(Locale.ROOT));
            if (!m.matches()) throw new IllegalArgumentException("busy-wait delays: not a delay like 30s or 2m");
            long n = Long.parseLong(m.group(1));
            parsed.add(m.group(2).equals("s") ? Duration.ofSeconds(n) : Duration.ofMinutes(n));
        }
        return new ReadingBusyWait(true, parsed);
    }

    public boolean enabled() {
        return enabled;
    }

    public List<Duration> delays() {
        return delays;
    }

    /** How many times this job has already waited for a busy reading service (0 for any other last detail). */
    public static int waitsSoFar(PipelineJob job) {
        String detail = job.lastDetail();
        if (detail == null) return 0;
        Matcher m = DETAIL.matcher(detail);
        return m.matches() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** The next wait for this job, or empty when it has waited every time (or the switch is off): then it fails. */
    public Optional<Duration> next(PipelineJob job) {
        if (!enabled) return Optional.empty();
        int done = waitsSoFar(job);
        return done < delays.size() ? Optional.of(delays.get(done)) : Optional.empty();
    }

    /** The job's detail for its {@code wait}-th wait (counted from 1). */
    public String detail(int wait) {
        return WAITING_FOR_BUSY_READING + " wait=" + wait + " of=" + delays.size();
    }

    /** The failure after the last wait: the document fails closed, told apart from a reader that is not set up or down. */
    public static TechnicalDependencyException gaveUp(Throwable notRead) {
        return new TechnicalDependencyException(TechnicalDependency.OCR, TechnicalFailureCode.READING_SERVICE_BUSY, true,
                "The reading service did not read a page in time, even after waiting", notRead);
    }

    /** The start-up line's value. */
    public String describe() {
        if (!enabled) return "enabled=false";
        StringBuilder text = new StringBuilder("enabled=true delays=");
        for (int i = 0; i < delays.size(); i++) text.append(i == 0 ? "" : ",").append(delays.get(i).toSeconds()).append('s');
        return text.toString();
    }
}
