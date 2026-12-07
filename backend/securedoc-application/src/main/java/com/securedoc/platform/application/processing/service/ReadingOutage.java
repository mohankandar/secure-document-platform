package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Task 0270 (owner 6 Dec 23:43, "Python reader only"): a reading service outage makes the work wait, like an AI server
 * outage ({@link AiServerOutage}) or a storage outage ({@link StorageOutage}); it never stops a case, and no page is read
 * the standard way instead (unless {@code securedoc.reading.standard-fallback} is on: then this failure never comes).
 *
 * <p>When a step fails because the Python reading did not read a page ({@code READING_SERVICE_UNAVAILABLE}), the
 * service's own check is asked. Down (no answer, or not its contract): the outage starts, the step's work is not kept, its
 * job waits without using a try, and no job of a stage that reads pages (TEXT, FIND, VISION, REDACT) is taken until a
 * probe finds the service back. Then everything goes on by itself. Up: one page was not read (a timeout, an answer cut
 * short): it is this document's failure, handled as before (its tries, then an incident). While it is down the
 * {@code restart} hook is asked at each probe (it decides itself whether to start the service: a bounded number of tries,
 * only on this machine). The IT alert is the existing reading service check. Codes and times only.
 *
 * <p>Held in memory by each server, as its workers are.
 */
public final class ReadingOutage {
    private static final Logger log = LoggerFactory.getLogger(ReadingOutage.class);

    /** The job's detail while it waits for the reading service. */
    public static final String WAITING_FOR_READING = "WAITING_FOR_READING";

    /** No outage is ever found: nothing waits (the standard reading, or set-ups without the service). */
    public static ReadingOutage never() {
        return new ReadingOutage(() -> false, Clock.systemUTC(), Duration.ofSeconds(30));
    }

    private final BooleanSupplier serviceDown;
    private final Clock clock;
    private final Duration probeEvery;
    private Restart restart = Restart.NONE;
    private volatile Instant since;
    private Instant lastProbe;

    /**
     * @param serviceDown the reading service's own check: true when it does not answer as it should (asked only after a
     *                    failure and at most once per {@code probeEvery} during an outage)
     */
    public ReadingOutage(BooleanSupplier serviceDown, Clock clock, Duration probeEvery) {
        this.serviceDown = Objects.requireNonNull(serviceDown);
        this.clock = Objects.requireNonNull(clock);
        this.probeEvery = Objects.requireNonNull(probeEvery);
        if (probeEvery.isNegative() || probeEvery.isZero()) throw new IllegalArgumentException("probeEvery");
    }

    /**
     * Task 0270: starts the reading service again. {@link #whileDown} is asked when an outage starts and at each probe while
     * it lasts (it decides itself whether to try: a bounded number of tries, at least some time apart); {@link #back} once
     * when the outage ends.
     */
    public interface Restart {
        Restart NONE = () -> { };

        void whileDown();

        default void back() {
        }
    }

    public ReadingOutage withRestart(Restart restart) {
        this.restart = Objects.requireNonNull(restart);
        return this;
    }

    /** Since when the reading work waits; empty while the service works. */
    public Optional<Instant> pausedSince() {
        return Optional.ofNullable(since);
    }

    public boolean paused() {
        return since != null;
    }

    /** How long a waiting job waits before it is due again (the probe brings the work back sooner). */
    public Duration probeEvery() {
        return probeEvery;
    }

    /** Whether this failure is the Python reading not reading a page (it may still be this document's: {@link #confirms}). */
    public static boolean outageKind(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof TechnicalDependencyException technical) {
                return technical.dependency() == TechnicalDependency.OCR
                        && technical.failureCode() == TechnicalFailureCode.READING_SERVICE_UNAVAILABLE;
            }
        }
        return false;
    }

    /**
     * A step failed because a page was not read: true when the service is down (the outage starts now, or goes on) and
     * the work must wait; false when it works (the failure is this document's).
     */
    public synchronized boolean confirms() {
        if (since != null) return true;
        if (!serviceDown.getAsBoolean()) return false;
        since = clock.instant();
        lastProbe = since;
        log.warn("READING_OUTAGE_STARTED reasonCode=READING_SERVICE_UNAVAILABLE: cases wait until the reading service answers");
        askRestart();
        return true;
    }

    /** During an outage, at most once per {@code probeEvery}: when the service works again, the outage ends. */
    public synchronized void probe() {
        if (since == null) return;
        Instant now = clock.instant();
        if (lastProbe != null && now.isBefore(lastProbe.plus(probeEvery))) return;
        lastProbe = now;
        if (serviceDown.getAsBoolean()) {
            askRestart();
            return;
        }
        log.info("READING_OUTAGE_ENDED durationSeconds={}", Duration.between(since, now).toSeconds());
        since = null;
        try {
            restart.back();
        } catch (RuntimeException ignored) {
            // nothing to undo
        }
    }

    private void askRestart() {
        try {
            restart.whileDown();
        } catch (RuntimeException notStarted) {
            log.warn("READING_SERVICE_RESTART result=FAILED reason={}", notStarted.getClass().getSimpleName());
        }
    }
}
