package com.securedoc.platform.api.processing;

import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.processing.service.StagedProcessingService;
import com.securedoc.platform.domain.pipeline.PipelineJob;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import com.securedoc.platform.application.port.out.WorkGate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Task 0048: the Text, Find, Vision and Redact workers of this server. Task 0121: staged only, so they always start;
 * a case ends in export jobs, which the export workers finish. Each worker claims the next due job of its stage
 * (claim lock, {@code SKIP LOCKED}, queue order), renews its claim every third of the lease while it works, and saves
 * its result only under its current claim number. One sweep puts jobs whose claim ran out back in the queue. Task 0067:
 * the number of workers per stage follows its queue ({@link ProcessingCapacity}); without it (tests) it is fixed.
 */
@Component
public class StageJobWorkers {
    private static final Logger log = LoggerFactory.getLogger(StageJobWorkers.class);

    private final StagedProcessingService service;
    private final String nodeId;
    /** Missed gates are looked for every this many poll intervals. */
    static final int OPEN_JOBS_CHECK_POLLS = 10;
    private volatile boolean running;
    /** Task 0064: set when the workers stop. Nothing reads it yet (CLEANUP CL-012), so it does not stop a late start. */
    private boolean stopped;
    private final ProcessingCapacity capacity;
    private final List<ElasticWorkers> workers = new ArrayList<>();
    /** Task 0345: each stage's pool, for its live and set workers. */
    private final java.util.Map<PipelineStage, ElasticWorkers> pools = new java.util.EnumMap<>(PipelineStage.class);
    private ScheduledExecutorService timers;
    /** Task 0060: nothing is claimed while no work may be taken (after a restore, before the erase replay). */
    private WorkGate workGate = WorkGate.open();

    @Autowired
    void workGate(WorkGate gate) {
        this.workGate = gate;
    }

    public StageJobWorkers(StagedProcessingService service, String nodeId) {
        this(service, nodeId, null);
    }

    @Autowired
    public StageJobWorkers(StagedProcessingService service,
                           @Value("${securedoc.logging.node-id:unknown}") String nodeId,
                           ProcessingCapacity capacity) {
        this(service, nodeId, capacity, CLERK_WORKERS);
    }

    /**
     * Task 0336: the clerk's workers while the clerk is on; the AI request limit bounds what they ask at once. With the
     * clerk off one worker still runs (C's review 13 Dec, item 1): a CLERK job queued while it was on, or by a server
     * with it on, is finished CLERK_OFF (its items stay with a person), so the case's gate never waits forever.
     */
    static final int CLERK_WORKERS = 2;
    private final int clerkWorkers;

    StageJobWorkers(StagedProcessingService service, String nodeId, ProcessingCapacity capacity, int clerkWorkers) {
        this.clerkWorkers = Math.max(1, clerkWorkers);
        this.capacity = capacity;
        this.service = service;
        this.nodeId = nodeId == null || nodeId.isBlank() ? "unknown" : nodeId.trim();
    }

    @PostConstruct
    public void start() {
        timers = Executors.newScheduledThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "stage-worker-timer");
            thread.setDaemon(true);
            return thread;
        });
        startWorkers();
    }

    private void startWorkers() {
        var settings = service.settings();
        running = true;
        String instance = UUID.randomUUID().toString();
        submit(PipelineStage.TEXT, settings.textWorkers(), instance);
        submit(PipelineStage.FIND, settings.findWorkers(), instance);
        submit(PipelineStage.VISION, settings.visionWorkers(), instance);
        submitFixed(PipelineStage.CLERK, service.clerkOn() ? clerkWorkers : 1, instance);
        submit(PipelineStage.REDACT, settings.redactWorkers(), instance);
        long every = settings.pollInterval().toMillis();
        timers.scheduleWithFixedDelay(this::sweep, every, every, TimeUnit.MILLISECONDS);
        timers.scheduleWithFixedDelay(this::missedGates, every * OPEN_JOBS_CHECK_POLLS,
                every * OPEN_JOBS_CHECK_POLLS, TimeUnit.MILLISECONDS);
        log.info("STAGE_JOB_WORKERS_STARTED claimLeaseMs={} nodeId={}", settings.claimLease().toMillis(), nodeId);
    }

    private void submit(PipelineStage stage, int count, String instance) {
        String name = stage.name().toLowerCase(java.util.Locale.ROOT);
        ElasticWorkers pool = new ElasticWorkers("stage-" + name, nodeId + "/" + name, instance,
                service.settings().pollInterval().toMillis(), (owner, started) -> turn(stage, owner, started));
        workers.add(pool);
        synchronized (pools) {
            pools.put(stage, pool);
        }
        if (capacity == null) pool.set(count);
        else capacity.drive(stage, pool);
    }

    /** Task 0345: this server's workers per stage: the number set and the threads of those still alive. */
    public java.util.Map<PipelineStage, StageWorkCount> workerCounts() {
        java.util.Map<PipelineStage, StageWorkCount> out = new java.util.EnumMap<>(PipelineStage.class);
        synchronized (pools) {
            pools.forEach((stage, pool) -> out.put(stage, new StageWorkCount(pool.number(), pool.alive())));
        }
        return out;
    }

    /**
     * Task 0336: a pool of a fixed size, not driven by the capacity (the clerk is off by default and internal). It is
     * in {@link #workerCounts} too (0345), so dead clerk workers are reported as any stage's (C's review 13 Dec, item 3).
     */
    private void submitFixed(PipelineStage stage, int count, String instance) {
        String name = stage.name().toLowerCase(java.util.Locale.ROOT);
        ElasticWorkers pool = new ElasticWorkers("stage-" + name, nodeId + "/" + name, instance,
                service.settings().pollInterval().toMillis(), (owner, started) -> turn(stage, owner, started, false));
        workers.add(pool);
        synchronized (pools) {
            pools.put(stage, pool);
        }
        pool.set(count);
    }

    @PreDestroy
    public void stop() {
        // The timers first, so an open check is interrupted; then its lock is waited for (or it saw "stopped").
        if (timers != null) timers.shutdownNow();
        synchronized (this) {
            stopped = true;
            running = false;
            workers.forEach(ElasticWorkers::stop);
        }
    }

    private boolean turn(PipelineStage stage, String owner, Runnable started) {
        return turn(stage, owner, started, true);
    }

    /**
     * One look for a job. {@code driven}: the stage's pool follows the capacity (Bulk turns included). Task 0336 fix: a
     * fixed pool (the clerk's) never asks the capacity, which has no number for it, and claims as without a capacity
     * (its jobs are never Bulk). The Bulk turn is asked inside the try, so a failure there is logged and the worker
     * looks again, never dies (it killed both clerk workers in proof round 20261212-203101).
     */
    private boolean turn(PipelineStage stage, String owner, Runnable started, boolean driven) {
        if (!workGate.mayTakeWork()) return false;
        ProcessingCapacity capacity = driven ? this.capacity : null;
        java.util.Set<String> bulk = java.util.Set.of();
        try {
            if (capacity != null) bulk = capacity.bulkTurn(stage);
            Optional<PipelineJob> job = capacity == null ? service.claimNext(stage, owner) : service.claimNext(stage, owner, bulk);
            if (job.isEmpty()) return false;
            if (job.get().priority() != PipelinePriority.BULK) {
                // Not a Bulk job: the place kept for one is free again before the job runs.
                if (capacity != null) capacity.bulkDone(stage, bulk);
                bulk = java.util.Set.of();
            }
            boolean bulkJob = capacity != null && job.get().priority() == PipelinePriority.BULK;
            if (bulkJob) capacity.bulkStarted(stage);
            started.run();
            try {
                runWithRenewal(job.get());
            } finally {
                if (bulkJob) capacity.bulkEnded(stage);
            }
            return true;
        } catch (RuntimeException failure) {
            // The job stays RUNNING until its claim runs out, then goes back to the queue (one attempt).
            log.warn("STAGE_WORKER_FAILED owner={} stage={} type={} code={}", owner, stage,
                    failure.getClass().getSimpleName(), LvErrorCodes.forPlatformFailure(failure).code());
            return false;
        } finally {
            if (capacity != null) capacity.bulkDone(stage, bulk);
        }
    }

    private void runWithRenewal(PipelineJob job) {
        long every = Math.max(1000L, service.settings().claimLease().toMillis() / 3);
        ScheduledFuture<?> renewal = timers.scheduleAtFixedRate(() -> {
            try {
                if (!service.renew(job)) {
                    log.warn("PIPELINE_JOB_CLAIM_NOT_RENEWED job={} stage={} claimToken={}", job.id(), job.stage(),
                            job.claimToken());
                }
            } catch (RuntimeException renewFailure) {
                log.warn("PIPELINE_JOB_CLAIM_RENEW_FAILED job={} type={}", job.id(),
                        renewFailure.getClass().getSimpleName());
            }
        }, every, every, TimeUnit.MILLISECONDS);
        try {
            service.run(job);
        } finally {
            renewal.cancel(false);
        }
    }

    private void sweep() {
        if (!workGate.mayTakeWork()) return;
        try {
            service.releaseExpiredClaims();
            // Task 0116: during an AI server outage, whether the servers are back (at most once per probe interval).
            service.probeAiServers();
            // Task 0142: during a storage outage, whether the storage can be used again.
            service.probeStorage();
        } catch (RuntimeException failure) {
            log.warn("STAGE_JOB_CLAIM_SWEEP_FAILED type={} code={}", failure.getClass().getSimpleName(),
                    LvErrorCodes.forPlatformFailure(failure).code());
        }
    }

    private void missedGates() {
        if (!workGate.mayTakeWork()) return;
        try {
            service.runMissedGates();
        } catch (RuntimeException failure) {
            log.warn("STAGE_JOB_MISSED_GATE_SWEEP_FAILED type={} code={}", failure.getClass().getSimpleName(),
                    LvErrorCodes.forPlatformFailure(failure).code());
        }
    }
}
