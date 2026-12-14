package com.securedoc.platform.api.processing;

import com.documentplatform.monitoring.DependencyCheck;
import com.documentplatform.monitoring.Verdict;
import com.securedoc.platform.api.error.LvPlatformCode;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.intake.BulkSourceService;
import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.port.out.PipelineJobRepository.StageWait;
import com.securedoc.platform.application.port.out.WorkGate;
import com.securedoc.platform.application.processing.service.StagedProcessingService;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Task 0345 (design chat 12 Dec 18:01, approved 19:12): no case waits silently at a stage gate. A's 0336 proof found both
 * clerk workers dead and a case waiting at the clerk's gate with nothing said; this check tells IT whatever the cause.
 *
 * <p>A stage is <b>not taking work</b> when (1) it has work a worker could claim now (READY, or a retry past its time;
 * a Bulk job only while its window is open and an export only to an open destination: the claim's own rules), (2) the
 * oldest of it has waited at least the stage's minutes, and (3) no job of the stage runs under a live claim on any
 * server. A long queue that is worked on is never this (that is LV-SYS-004). Not looked at while the work gate is shut
 * (erase replay, LV-SYS-013/014) or while this server waits on an outage of the stage (AI servers, storage, the reading
 * service), which say so themselves. And at once, on this server only: a stage's pool with fewer live worker threads than
 * set (a worker died).
 *
 * <p>Then: {@code STAGE_NOT_TAKING_WORK ... lvCode=LV-SYS-018} (WARN) when it starts and every 10 minutes while it lasts,
 * {@code STAGE_TAKING_WORK_AGAIN} (INFO) when it ends; Support › Status shows this check DOWN with LV-SYS-018 and the
 * stage; the IT notification {@code system.stage-not-taking-work} follows it. Counts, stage names and minutes only: never
 * a case, a document or a value.
 *
 * <p>Settings (IT, internal; a value of 0 or less, or not a whole number, stops the start): the minutes for every stage
 * {@code securedoc.processing.stage-gate.not-taken-minutes} (default 10 for the processing stages, 15 for the exports),
 * one stage's {@code ...not-taken-minutes.<stage>} (for example {@code .clerk}, {@code .split-export}).
 */
@Component
public class StageWorkCheck implements DependencyCheck {

    public static final String NAME = "stage-work";
    public static final String MINUTES = "securedoc.processing.stage-gate.not-taken-minutes";
    static final long PROCESSING_DEFAULT_MINUTES = 10;
    static final long EXPORT_DEFAULT_MINUTES = 15;
    static final Duration REPEAT = Duration.ofMinutes(10);

    private static final Logger log = LoggerFactory.getLogger(StageWorkCheck.class);

    /** Why a stage is not taking work. */
    public enum Reason { NOBODY_TAKING, WORKER_DIED }

    /**
     * One stage not taking work.
     *
     * @param here this server's workers of the stage (an export stage: the export pool); null when it has none
     */
    public record Finding(PipelineStage stage, Reason reason, int waiting, Long oldestWaitMinutes, int running,
                          StageWorkCount here) {
        String words() {
            return "stage=" + stage + " waiting=" + waiting + " oldestWaitMinutes="
                    + (oldestWaitMinutes == null ? "none" : oldestWaitMinutes) + " running=" + running
                    + " workersHere=" + (here == null ? "none" : here) + " reason=" + reason;
        }
    }

    private final PipelineJobRepository jobs;
    private final ObjectProvider<StageJobWorkers> stageWorkers;
    private final ObjectProvider<ExportJobWorkers> exportWorkers;
    private final ObjectProvider<StagedProcessingService> staged;
    private final ObjectProvider<BulkSourceService> bulkSources;
    private final Map<PipelineStage, Duration> limits;
    private final Clock clock;
    private WorkGate workGate = WorkGate.open();

    private volatile List<Finding> lastFindings = List.of();
    private volatile Map<PipelineStage, StageWorkCount> lastWorkers = Map.of();
    /** Per stage not taking work: since when (first seen) and when its line was last written. */
    private final Map<PipelineStage, Instant[]> open = new EnumMap<>(PipelineStage.class);

    @Autowired
    public StageWorkCheck(PipelineJobRepository jobs, ObjectProvider<StageJobWorkers> stageWorkers,
                          ObjectProvider<ExportJobWorkers> exportWorkers, ObjectProvider<StagedProcessingService> staged,
                          ObjectProvider<BulkSourceService> bulkSources, Environment environment) {
        this(jobs, stageWorkers, exportWorkers, staged, bulkSources, limits(environment), Clock.systemUTC());
    }

    StageWorkCheck(PipelineJobRepository jobs, ObjectProvider<StageJobWorkers> stageWorkers,
                   ObjectProvider<ExportJobWorkers> exportWorkers, ObjectProvider<StagedProcessingService> staged,
                   ObjectProvider<BulkSourceService> bulkSources, Map<PipelineStage, Duration> limits, Clock clock) {
        this.jobs = jobs;
        this.stageWorkers = stageWorkers;
        this.exportWorkers = exportWorkers;
        this.staged = staged;
        this.bulkSources = bulkSources;
        this.limits = Map.copyOf(limits);
        this.clock = clock;
        log.info("STAGE_GATE_SETTING notTakenMinutes={}", describe(this.limits));
    }

    @Autowired(required = false)
    void workGate(WorkGate gate) {
        this.workGate = gate;
    }

    /** The minutes per stage, from the settings; a wrong value stops the start (fail closed, never "off"). */
    public static Map<PipelineStage, Duration> limits(Environment environment) {
        Map<PipelineStage, Duration> out = new EnumMap<>(PipelineStage.class);
        String all = environment.getProperty(MINUTES);
        for (PipelineStage stage : PipelineStage.values()) {
            String key = MINUTES + "." + stage.name().toLowerCase(Locale.ROOT).replace('_', '-');
            String own = environment.getProperty(key);
            String value = own != null ? own : all;
            long minutes = value == null ? (stage.isExport() ? EXPORT_DEFAULT_MINUTES : PROCESSING_DEFAULT_MINUTES)
                    : minutes(own != null ? key : MINUTES, value);
            out.put(stage, Duration.ofMinutes(minutes));
        }
        return out;
    }

    private static long minutes(String key, String value) {
        long minutes;
        try {
            minutes = Long.parseLong(value.strip());
        } catch (NumberFormatException notANumber) {
            throw new IllegalStateException(key + " must be a whole number of minutes above 0 (task 0345)");
        }
        if (minutes <= 0) {
            throw new IllegalStateException(key + " must be above 0 (task 0345: the check can't be switched off)");
        }
        return minutes;
    }

    /** "10/15" when the processing stages share one value and the exports another; else each stage's. */
    public static String describe(Map<PipelineStage, Duration> limits) {
        Set<Long> processing = limits.entrySet().stream().filter(e -> !e.getKey().isExport())
                .map(e -> e.getValue().toMinutes()).collect(Collectors.toSet());
        Set<Long> exports = limits.entrySet().stream().filter(e -> e.getKey().isExport())
                .map(e -> e.getValue().toMinutes()).collect(Collectors.toSet());
        if (processing.size() == 1 && exports.size() == 1) {
            return processing.iterator().next() + "/" + exports.iterator().next();
        }
        return limits.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue().toMinutes())
                .collect(Collectors.joining(","));
    }

    /**
     * The stages not taking work now. Pure: the caller gives what it read.
     *
     * @param waits   per stage, from {@link PipelineJobRepository#stageWaits}
     * @param here    this server's workers per stage (the export pool under {@link PipelineStage#EXPORT})
     * @param paused  stages this server takes nothing of now because of an outage
     */
    static List<Finding> findings(Instant now, Map<PipelineStage, StageWait> waits, Map<PipelineStage, StageWorkCount> here,
                                  Predicate<PipelineStage> paused, Map<PipelineStage, Duration> limits) {
        List<Finding> out = new ArrayList<>();
        for (PipelineStage stage : PipelineStage.values()) {
            StageWait wait = waits.getOrDefault(stage, new StageWait(0, null, 0));
            StageWorkCount workers = here.get(stage.isExport() ? PipelineStage.EXPORT : stage);
            Long waited = wait.oldestWaitingSince() == null ? null
                    : Math.max(0, Duration.between(wait.oldestWaitingSince(), now).toMinutes());
            // The export pool is one for every export stage: its dead worker is told once, under EXPORT.
            boolean ownPool = !stage.isExport() || stage == PipelineStage.EXPORT;
            if (ownPool && workers != null && workers.workerDied()) {
                out.add(new Finding(stage, Reason.WORKER_DIED, wait.waiting(), waited, wait.running(), workers));
                continue;
            }
            if (paused.test(stage) || wait.waiting() == 0 || wait.running() > 0 || wait.oldestWaitingSince() == null) {
                continue;
            }
            Duration limit = limits.getOrDefault(stage, Duration.ofMinutes(PROCESSING_DEFAULT_MINUTES));
            if (!wait.oldestWaitingSince().plus(limit).isAfter(now)) {
                out.add(new Finding(stage, Reason.NOBODY_TAKING, wait.waiting(), waited, wait.running(), workers));
            }
        }
        return out;
    }

    /** Once a minute on its own timer, so that dead workers can't stop it. */
    @Scheduled(initialDelayString = "${securedoc.processing.stage-gate.check-ms:60000}",
            fixedDelayString = "${securedoc.processing.stage-gate.check-ms:60000}")
    public void look() {
        if (!workGate.mayTakeWork()) return;
        try {
            Map<PipelineStage, StageWorkCount> here = workers();
            BulkSourceService bulk = bulkSources.getIfAvailable();
            Set<String> openBulk = bulk == null ? Set.of() : bulk.openWindows().now();
            StagedProcessingService service = staged.getIfAvailable();
            Predicate<PipelineStage> paused = stage -> !stage.isExport() && service != null && service.pausedByOutage(stage);
            List<Finding> found = findings(clock.instant(), jobs.stageWaits(openBulk), here, paused, limits);
            lastWorkers = here;
            lastFindings = List.copyOf(found);
            tell(found, clock.instant());
        } catch (RuntimeException failure) {
            log.warn("STAGE_WORK_CHECK_FAILED type={} code={}", failure.getClass().getSimpleName(),
                    LvErrorCodes.forPlatformFailure(failure).code());
        }
    }

    /** This server's workers per stage, alive against set; the export pool under EXPORT. */
    Map<PipelineStage, StageWorkCount> workers() {
        Map<PipelineStage, StageWorkCount> out = new EnumMap<>(PipelineStage.class);
        StageJobWorkers stages = stageWorkers.getIfAvailable();
        if (stages != null) out.putAll(stages.workerCounts());
        ExportJobWorkers exports = exportWorkers.getIfAvailable();
        if (exports != null) exports.workerCount().ifPresent(count -> out.put(PipelineStage.EXPORT, count));
        return out;
    }

    synchronized void tell(List<Finding> found, Instant now) {
        Set<PipelineStage> stages = found.stream().map(Finding::stage).collect(Collectors.toSet());
        for (Finding finding : found) {
            Instant[] times = open.get(finding.stage());
            if (times == null || !times[1].plus(REPEAT).isAfter(now)) {
                log.warn("STAGE_NOT_TAKING_WORK {} lvCode={}", finding.words(), LvErrorCode.SYS_018.code());
                open.put(finding.stage(), new Instant[] {times == null ? now : times[0], now});
            }
        }
        for (var it = open.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (!stages.contains(entry.getKey())) {
                log.info("STAGE_TAKING_WORK_AGAIN stage={} waitedMinutes={}", entry.getKey(),
                        Duration.between(entry.getValue()[0], now).toMinutes());
                it.remove();
            }
        }
    }

    /** What the last look found (empty: every stage takes its work). */
    public List<Finding> lastFindings() {
        return lastFindings;
    }

    /** This server's workers per stage at the last look. */
    public Map<PipelineStage, StageWorkCount> lastWorkers() {
        return lastWorkers;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String group() {
        return "services";
    }

    @Override
    public boolean requiredAtStartup() {
        return false;
    }

    /** The last look's verdict (the look runs on its own timer): DOWN with LV-SYS-018 and the stages, or working. */
    @Override
    public Verdict check() {
        List<Finding> found = lastFindings;
        if (found.isEmpty()) return Verdict.working();
        Map<String, Object> details = new LinkedHashMap<>();
        lastWorkers.forEach((stage, count) -> details.put("workers." + stage, count.toString()));
        details.put("stages", found.stream().map(f -> f.stage().name()).collect(Collectors.joining(",")));
        return Verdict.down(new LvPlatformCode(LvErrorCode.SYS_018,
                found.stream().map(Finding::words).collect(Collectors.joining("; "))), details);
    }
}
