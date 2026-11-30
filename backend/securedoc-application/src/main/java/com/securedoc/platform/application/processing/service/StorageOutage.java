package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Task 0142 (owner Q6): a storage outage makes the work wait, like an AI server outage ({@link AiServerOutage}); it never
 * stops a case.
 *
 * <p>When a staged step fails because the document storage refused it in a way that can pass (its folder is missing or
 * not writable, or a server stopped a moment ago and still counts: LV-SYS-016), the storage is out: the step's work is not
 * kept, its job waits without using a try, and no staged job is taken until a probe finds the storage usable again. Then
 * everything goes on by itself. A storage refusal that can't pass (a setting that is wrong) is not an outage: it fails as
 * before. Codes and times only.
 *
 * <p>Held in memory by each server, as its workers are.
 */
public final class StorageOutage {
    private static final Logger log = LoggerFactory.getLogger(StorageOutage.class);

    /** The job's detail while it waits for the storage. */
    public static final String WAITING_FOR_STORAGE = "WAITING_FOR_STORAGE";

    /** No outage is ever found: a storage refusal fails the step as before (tests and set-ups that want that). */
    public static StorageOutage never() {
        return new StorageOutage(tenant -> true, Clock.systemUTC(), Duration.ofSeconds(30), false);
    }

    private final Predicate<TenantId> usable;
    private final Clock clock;
    private final Duration probeEvery;
    private final boolean enabled;
    private volatile Instant since;
    private volatile String code;
    private TenantId probeAs;
    private Instant lastProbe;

    /**
     * @param usable the storage's own check for an entity: true when its storage can be used (no file is written)
     */
    public StorageOutage(Predicate<TenantId> usable, Clock clock, Duration probeEvery) {
        this(usable, clock, probeEvery, true);
    }

    private StorageOutage(Predicate<TenantId> usable, Clock clock, Duration probeEvery, boolean enabled) {
        this.usable = Objects.requireNonNull(usable);
        this.clock = Objects.requireNonNull(clock);
        this.probeEvery = Objects.requireNonNull(probeEvery);
        if (probeEvery.isNegative() || probeEvery.isZero()) throw new IllegalArgumentException("probeEvery");
        this.enabled = enabled;
    }

    /** Since when the work waits for the storage; empty while it works. */
    public Optional<Instant> pausedSince() {
        return Optional.ofNullable(since);
    }

    public boolean paused() {
        return since != null;
    }

    /** The code of the outage (LV-SYS-002, or LV-SYS-016 in the seconds after a restart); null while none. */
    public String code() {
        return since == null ? null : code;
    }

    /** How long a waiting job waits before it is due again (the probe brings the work back sooner). */
    public Duration probeEvery() {
        return probeEvery;
    }

    /** Whether this failure is a storage refusal that can pass (an outage), not a wrong setting. */
    public static boolean outageKind(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof TechnicalDependencyException technical) {
                return technical.dependency() == TechnicalDependency.STORAGE
                        && (technical.retryable() || technical.failureCode() == TechnicalFailureCode.STORAGE_NODES_SETTLING);
            }
        }
        return false;
    }

    /** The code a storage outage of this failure shows: LV-SYS-016 in the restart window, else LV-SYS-002. */
    static String codeOf(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof TechnicalDependencyException technical
                    && technical.failureCode() == TechnicalFailureCode.STORAGE_NODES_SETTLING) {
                return LvErrorCode.SYS_016.code();
            }
        }
        return LvErrorCode.SYS_002.code();
    }

    /**
     * A staged step of this entity failed as a storage outage does: true when the work must wait (the outage starts now,
     * or goes on). Always true when enabled: a storage refusal that can pass is never the document's.
     */
    public synchronized boolean confirms(TenantId tenant, Throwable failure) {
        if (!enabled) return false;
        if (since != null) return true;
        since = clock.instant();
        lastProbe = since;
        probeAs = Objects.requireNonNull(tenant);
        code = codeOf(failure);
        log.warn("STORAGE_OUTAGE_STARTED reasonCode=STORAGE_UNAVAILABLE lvCode={}", code);
        return true;
    }

    /** During an outage, at most once per {@code probeEvery}: when the storage can be used again, the outage ends. */
    public synchronized void probe() {
        if (since == null) return;
        Instant now = clock.instant();
        if (lastProbe != null && now.isBefore(lastProbe.plus(probeEvery))) return;
        lastProbe = now;
        boolean back;
        try {
            back = usable.test(probeAs);
        } catch (RuntimeException e) {
            back = false;
        }
        if (!back) return;
        log.info("STORAGE_OUTAGE_ENDED durationSeconds={} lvCode={}", Duration.between(since, now).toSeconds(), code);
        since = null;
        code = null;
    }
}
