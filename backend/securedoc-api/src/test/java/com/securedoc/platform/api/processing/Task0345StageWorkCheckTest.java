package com.securedoc.platform.api.processing;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.documentplatform.monitoring.CheckState;
import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.port.out.PipelineJobRepository.StageWait;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0345 (design chat 12 Dec 18:01, approved 19:12): no case waits silently at a stage gate. The rule, its settings,
 * its log lines and its verdict; a worker that dies is seen at once.
 */
class Task0345StageWorkCheckTest {

    private static final Instant NOW = Instant.parse("2026-12-12T20:00:00Z");
    private static final Predicate<PipelineStage> NONE_PAUSED = stage -> false;
    private static final Map<PipelineStage, Duration> DEFAULTS = StageWorkCheck.limits(new MockEnvironment());

    private ListAppender<ILoggingEvent> lines;
    private Logger logger;

    @BeforeEach
    void listen() {
        logger = (Logger) LoggerFactory.getLogger(StageWorkCheck.class);
        lines = new ListAppender<>();
        lines.start();
        logger.addAppender(lines);
    }

    @AfterEach
    void stopListening() {
        logger.detachAppender(lines);
    }

    private static StageWait waitingFor(int minutes, int running) {
        return new StageWait(1, NOW.minus(Duration.ofMinutes(minutes)), running);
    }

    @Test
    void workWaitingPastItsMinutesWithNothingRunningIsNotTaken() {
        var found = StageWorkCheck.findings(NOW, Map.of(PipelineStage.FIND, waitingFor(12, 0)), Map.of(), NONE_PAUSED,
                DEFAULTS);
        assertEquals(1, found.size());
        assertEquals(PipelineStage.FIND, found.get(0).stage());
        assertEquals(StageWorkCheck.Reason.NOBODY_TAKING, found.get(0).reason());
        assertEquals(12L, found.get(0).oldestWaitMinutes());
        assertEquals(1, StageWorkCheck.findings(NOW, Map.of(PipelineStage.FIND, waitingFor(10, 0)), Map.of(),
                NONE_PAUSED, DEFAULTS).size(), "at exactly the minutes");
    }

    @Test
    void aBusyStageOrAShortWaitOrAnOutageIsNotThis() {
        assertEquals(List.of(), StageWorkCheck.findings(NOW, Map.of(PipelineStage.FIND, waitingFor(90, 1)), Map.of(),
                NONE_PAUSED, DEFAULTS), "a job runs: a long queue is worked on (LV-SYS-004, not this)");
        assertEquals(List.of(), StageWorkCheck.findings(NOW, Map.of(PipelineStage.FIND, waitingFor(9, 0)), Map.of(),
                NONE_PAUSED, DEFAULTS), "under the minutes");
        assertEquals(List.of(), StageWorkCheck.findings(NOW, Map.of(PipelineStage.FIND, waitingFor(60, 0)), Map.of(),
                stage -> stage == PipelineStage.FIND, DEFAULTS), "this server waits on an outage, which says so itself");
        assertEquals(List.of(), StageWorkCheck.findings(NOW, Map.of(PipelineStage.FIND, new StageWait(0, null, 0)),
                Map.of(), NONE_PAUSED, DEFAULTS), "nothing waiting");
    }

    @Test
    void exportsHaveTheirOwnMinutes() {
        assertEquals(List.of(), StageWorkCheck.findings(NOW, Map.of(PipelineStage.SPLIT_EXPORT, waitingFor(14, 0)),
                Map.of(), NONE_PAUSED, DEFAULTS));
        var found = StageWorkCheck.findings(NOW, Map.of(PipelineStage.SPLIT_EXPORT, waitingFor(15, 0)),
                Map.of(PipelineStage.EXPORT, new StageWorkCount(3, 3)), NONE_PAUSED, DEFAULTS);
        assertEquals(PipelineStage.SPLIT_EXPORT, found.get(0).stage());
        assertEquals("3/3", found.get(0).here().toString(), "an export stage's workers are the export pool's");
    }

    @Test
    void aWorkerThatDiedIsToldAtOnceEvenWithNothingWaiting() {
        var found = StageWorkCheck.findings(NOW, Map.of(), Map.of(PipelineStage.REDACT, new StageWorkCount(2, 0),
                PipelineStage.EXPORT, new StageWorkCount(3, 2), PipelineStage.FIND, new StageWorkCount(4, 4)),
                NONE_PAUSED, DEFAULTS);
        assertEquals(List.of(PipelineStage.REDACT, PipelineStage.EXPORT), found.stream().map(StageWorkCheck.Finding::stage)
                .toList(), "the export pool is told once, under EXPORT; FIND's workers all run");
        assertTrue(found.stream().allMatch(f -> f.reason() == StageWorkCheck.Reason.WORKER_DIED));
        assertEquals(List.of(), StageWorkCheck.findings(NOW, Map.of(), Map.of(PipelineStage.TEXT, new StageWorkCount(0, 0)),
                NONE_PAUSED, DEFAULTS), "no workers set on this server is not a death");
    }

    @Test
    void theMinutesAreSetPerStageOrForAllAndCannotBeSwitchedOff() {
        assertEquals(Duration.ofMinutes(10), DEFAULTS.get(PipelineStage.FIND));
        assertEquals(Duration.ofMinutes(10), DEFAULTS.get(PipelineStage.VISION));
        assertEquals(Duration.ofMinutes(15), DEFAULTS.get(PipelineStage.EXPORT));
        assertEquals(Duration.ofMinutes(15), DEFAULTS.get(PipelineStage.SPLIT_STORE_EXPORT));
        assertEquals("10/15", StageWorkCheck.describe(DEFAULTS));

        var set = StageWorkCheck.limits(new MockEnvironment().withProperty(StageWorkCheck.MINUTES, "20")
                .withProperty(StageWorkCheck.MINUTES + ".split-export", "30"));
        assertEquals(Duration.ofMinutes(20), set.get(PipelineStage.TEXT));
        assertEquals(Duration.ofMinutes(20), set.get(PipelineStage.EXPORT));
        assertEquals(Duration.ofMinutes(30), set.get(PipelineStage.SPLIT_EXPORT));
        assertTrue(StageWorkCheck.describe(set).contains("SPLIT_EXPORT:30"), StageWorkCheck.describe(set));

        for (String wrong : List.of("0", "-5", "ten", "1.5")) {
            assertThrows(IllegalStateException.class, () -> StageWorkCheck.limits(new MockEnvironment()
                    .withProperty(StageWorkCheck.MINUTES + ".find", wrong)), wrong);
        }
    }

    @Test
    void theLineIsWrittenWhenItStartsEveryTenMinutesWhileItLastsAndOnceWhenItEnds() {
        StageWorkCheck check = new StageWorkCheck(null, null, null, null, null, DEFAULTS, Clock.fixed(NOW, ZoneOffset.UTC));
        lines.list.clear();
        var finding = new StageWorkCheck.Finding(PipelineStage.FIND, StageWorkCheck.Reason.NOBODY_TAKING, 1, 12L, 0,
                new StageWorkCount(2, 2));
        check.tell(List.of(finding), NOW);
        check.tell(List.of(finding), NOW.plus(Duration.ofMinutes(5)));
        check.tell(List.of(finding), NOW.plus(Duration.ofMinutes(10)));
        check.tell(List.of(), NOW.plus(Duration.ofMinutes(14)));
        List<String> said = lines.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertEquals(3, said.size(), said.toString());
        assertEquals("STAGE_NOT_TAKING_WORK stage=FIND waiting=1 oldestWaitMinutes=12 running=0 workersHere=2/2"
                + " reason=NOBODY_TAKING lvCode=LV-SYS-018", said.get(0));
        assertEquals(said.get(0), said.get(1), "again after 10 minutes");
        assertEquals("STAGE_TAKING_WORK_AGAIN stage=FIND waitedMinutes=14", said.get(2));
        assertEquals("WARN", lines.list.get(0).getLevel().toString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void supportStatusShowsTheStageDownWithLvSys018FromTheLastLook() {
        PipelineJobRepository jobs = mock(PipelineJobRepository.class);
        when(jobs.stageWaits(any())).thenReturn(Map.of(PipelineStage.REDACT, waitingFor(11, 0)));
        ObjectProvider<StageJobWorkers> none = mock(ObjectProvider.class);
        ObjectProvider<ExportJobWorkers> noExports = mock(ObjectProvider.class);
        ObjectProvider<com.securedoc.platform.application.processing.service.StagedProcessingService> noService =
                mock(ObjectProvider.class);
        ObjectProvider<com.securedoc.platform.application.intake.BulkSourceService> noBulk = mock(ObjectProvider.class);
        StageWorkCheck check = new StageWorkCheck(jobs, none, noExports, noService, noBulk, DEFAULTS,
                Clock.fixed(NOW, ZoneOffset.UTC));
        assertEquals(CheckState.WORKING, check.check().state(), "before the first look");
        assertEquals("stage-work", check.name());

        check.look();
        var verdict = check.check();
        assertEquals(CheckState.DOWN, verdict.state());
        assertEquals("LV-SYS-018", verdict.code().code());
        assertTrue(verdict.code().cause().contains("stage=REDACT waiting=1 oldestWaitMinutes=11"), verdict.code().cause());

        when(jobs.stageWaits(any())).thenReturn(Map.of(PipelineStage.REDACT, waitingFor(11, 1)));
        check.look();
        assertEquals(CheckState.WORKING, check.check().state(), "taken again");
        var health = com.securedoc.platform.api.platform.PlatformHealthService.stageHealth(check);
        assertEquals("HEALTHY", health.status());
    }

    @Test
    void aWorkerWhoseThreadDiesIsNotCountedAlive() throws Exception {
        ElasticWorkers pool = new ElasticWorkers("t0345", "node/test", "i", 10, (owner, started) -> {
            throw new AssertionError("a failure outside any try, as in task 0336");
        });
        pool.set(1);
        long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (pool.alive() > 0 && System.nanoTime() < until) Thread.sleep(10);
        assertEquals(0, pool.alive());
        assertEquals(1, pool.number());
        assertTrue(new StageWorkCount(pool.number(), pool.alive()).workerDied());
        pool.stop();
    }
}
