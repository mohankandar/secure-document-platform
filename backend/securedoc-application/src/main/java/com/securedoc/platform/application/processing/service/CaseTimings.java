package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.pipeline.PipelineStage;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Task 0152: per case, how long its steps waited in the queue and how long they worked, on this server, for the
 * {@code CASE_FINISHED} line. A step's wait is from its job's creation to the moment this server started it (a retried
 * job counts its earlier tries as waiting); its work is from that start to its end. Kept in memory only: a case whose
 * steps ran on several servers shows on each server the part that server ran (the job rows keep no start time).
 * Bounded: at most {@value #MAX_CASES} cases; the oldest is dropped first.
 */
final class CaseTimings {

    static final int MAX_CASES = 2_000;

    /** Milliseconds waiting and working of one stage. */
    record Spent(long waitingMs, long workingMs) {
        Spent plus(long waiting, long working) {
            return new Spent(waitingMs + waiting, workingMs + working);
        }
    }

    private final Map<PackageId, Map<PipelineStage, Spent>> byCase = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<PackageId, Map<PipelineStage, Spent>> eldest) {
            return size() > MAX_CASES;
        }
    };

    /** One step of the case ran: queued at {@code queuedAt}, started at {@code startedAt}, ended at {@code endedAt}. */
    synchronized void record(PackageId packageId, PipelineStage stage, Instant queuedAt, Instant startedAt, Instant endedAt) {
        if (packageId == null || stage == null || startedAt == null || endedAt == null) return;
        long waiting = queuedAt == null ? 0 : Math.max(0, Duration.between(queuedAt, startedAt).toMillis());
        long working = Math.max(0, Duration.between(startedAt, endedAt).toMillis());
        byCase.computeIfAbsent(packageId, id -> new EnumMap<>(PipelineStage.class))
                .merge(stage, new Spent(waiting, working), (a, b) -> a.plus(b.waitingMs(), b.workingMs()));
    }

    /** The case's times so far, removed: the case has left processing. Empty when this server ran none of its steps. */
    synchronized Map<PipelineStage, Spent> take(PackageId packageId) {
        Map<PipelineStage, Spent> spent = byCase.remove(packageId);
        return spent == null ? Map.of() : spent;
    }
}
