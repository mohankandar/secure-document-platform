package com.securedoc.platform.api.observability;

import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/** Task 0152: STARTUP_SETTINGS and PIPELINE_STATUS: their shape, and nothing secret or idle. */
class OperationsLogLinesTest {

    /** Task 0276: the start check of the app tables, in both positions. */
    @Test
    void theSettingsLineNamesTheAppSchemaCheck() {
        String on = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(on.contains(" appSchemaCheck=on "), on);
        String off = new OperationsLogLines(new MockEnvironment().withProperty("securedoc.schema.app-check", "false"),
                mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(off.contains(" appSchemaCheck=off "), off);
    }

    /** Task 0284: whether a release starts before its contract step, in both positions. */
    @Test
    void theSettingsLineNamesTheContractPendingSwitch() {
        String on = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(on.contains(" contractPending=on "), on);
        String off = new OperationsLogLines(new MockEnvironment().withProperty("securedoc.schema.contract-pending", "false"),
                mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(off.contains(" contractPending=off "), off);
    }

    @Test
    void anIdleServerWritesNoStatusLine() {
        assertNull(OperationsLogLines.pipelineStatusLine(Map.of(), 0, OptionalLong.empty(), OptionalLong.empty()));
    }

    @Test
    void theStatusLineCountsEveryStageAndTheAi() {
        String line = OperationsLogLines.pipelineStatusLine(Map.of(
                        PipelineStage.FIND, Map.of(PipelineJobStatus.READY, 3, PipelineJobStatus.RUNNING, 2,
                                PipelineJobStatus.WAITING_RETRY, 1),
                        PipelineStage.EXPORT, Map.of(PipelineJobStatus.PAUSED, 4)),
                2, OptionalLong.of(41000), OptionalLong.empty());
        assertEquals("PIPELINE_STATUS TEXT=waiting:0/running:0 FIND=waiting:4/running:2 VISION=waiting:0/running:0"
                + " REDACT=waiting:0/running:0 EXPORT=waiting:4/running:0 aiInFlight=2 aiTextAvgMs=41000"
                + " aiVisionAvgMs=none windowMinutes=2", line);
        assertTrue(OperationsLogLines.pipelineStatusLine(Map.of(), 1, OptionalLong.empty(), OptionalLong.empty())
                .contains("aiInFlight=1"), "AI work in flight is work");
    }

    /** Task 0273: the server's name and the two cluster switches, in both positions. */
    @Test
    void theSettingsLineNamesTheServerAndTheClusterSwitches() {
        String on = new OperationsLogLines(new MockEnvironment().withProperty("securedoc.logging.node-id", "myhost-8081"),
                mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(on.contains(" nodeId=myhost-8081 watchedFolderCoordination=on runOnce=on "), on);
        String off = new OperationsLogLines(new MockEnvironment().withProperty("securedoc.logging.node-id", "api-2")
                .withProperty("securedoc.platform-admin.watched-folder-coordination-enabled", "false")
                .withProperty("securedoc.cluster.run-once", "false"), mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(off.contains(" nodeId=api-2 watchedFolderCoordination=off runOnce=off "), off);
    }

    /** Task 0275: how this server stops, in both positions. */
    @Test
    void theSettingsLineNamesHowTheServerStops() {
        String graceful = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(graceful.contains(" stop=graceful/30s "), graceful);
        String immediate = new OperationsLogLines(new MockEnvironment().withProperty("server.shutdown", "immediate")
                .withProperty("spring.lifecycle.timeout-per-shutdown-phase", "10s"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(immediate.contains(" stop=immediate/10s "), immediate);
    }

    @Test
    void task0279_theSettingsLineNamesTheSpacedLicenceSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" spacedLicence=on"), byDefault);
        String off = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.own-label.spaced-licence", "false"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(off.contains(" spacedLicence=off"), off);
    }

    @Test
    void task0298_theSettingsLineNamesTheSameValueSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" sameValue=off"), byDefault);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.same-value.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" sameValue=on"), on);
    }

    @Test
    void task0291_theSettingsLineNamesTheMrzCheckSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        // Task 0327 (the owner's word, 10 Dec): on by default; off only when set to false.
        assertTrue(byDefault.contains(" mrzCheck=on"), byDefault);
        String off = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.mrz-check.enabled", "false"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(off.contains(" mrzCheck=off"), off);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.mrz-check.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" mrzCheck=on"), on);
    }

    @Test
    void task0313_theSettingsLineNamesTheOtherLabelAndDateRoleSwitches() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" otherLabelBeatsShape=off dateRole=off"), byDefault);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.other-label-beats-shape.enabled", "true")
                .withProperty("securedoc.detection.date-role.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" otherLabelBeatsShape=on dateRole=on"), on);
    }

    @Test
    void task0325_theSettingsLineNamesTheDateOfBirthPlaceSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" dateRole=off dateOfBirthPlace=off"), byDefault);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.date-of-birth-place.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" dateOfBirthPlace=on"), on);
    }

    @Test
    void task0344_theSettingsLineNamesTheChecksumRunSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" dateOfBirthPlace=off checksumRun=off"), byDefault);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.checksum-run.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" checksumRun=on"), on);
    }

    @Test
    void task0316_theSettingsLineNamesTheBeforeReviewReadingSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" beforeReviewReading=off"), byDefault);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.redaction.before-review-reading.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" beforeReviewReading=on"), on);
    }

    @Test
    void task0338_theSettingsLineNamesTheTestOnlyFinalCheckVisionSetting() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" finalCheckVision=on"), byDefault);
        String off = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.test.final-check-vision.enabled", "false"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(off.contains(" finalCheckVision=off-for-tests"), off);
    }

    @Test
    void task0328_theSettingsLineNamesTheTurnedLineCopiesSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" beforeReviewReading=off turnedLineCopies=off"), byDefault);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.redaction.turned-line-copies.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" turnedLineCopies=on"), on);
    }

    @Test
    void task0295_theSettingsLineNamesTheContextLayerSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" contextLayer=off"), byDefault);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.context-layer.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" contextLayer=on"), on);
        assertTrue(byDefault.contains(" contextRegions=READER_LINES"), byDefault);
        String docling = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.context-layer.regions", "docling"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(docling.contains(" contextRegions=DOCLING"), docling);
    }

    @Test
    void task0302_theSettingsLineNamesTheMrzOcrTolerantSwitch() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        // Task 0327 (the owner's word, 10 Dec): on by default; off only when set to false.
        assertTrue(byDefault.contains(" mrzOcrTolerant=on"), byDefault);
        String off = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.mrz-check.ocr-tolerant.enabled", "false"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(off.contains(" mrzOcrTolerant=off"), off);
        String on = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.mrz-check.ocr-tolerant.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(on.contains(" mrzOcrTolerant=on"), on);
    }

    @Test
    void task0317_theSettingsLineNamesTheKindsListSwitchAndTheListVersion() {
        String version = com.securedoc.platform.domain.kinds.KindsList.builtIn().version();
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        // Task 0334: on unless an install sets it off.
        assertTrue(byDefault.contains(" kindsList=on/" + version), byDefault);
        String off = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.kinds-list.enabled", "false"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(off.contains(" kindsList=off/" + version), off);
    }

    @Test
    void task0318_theSettingsLineNamesTheEvidenceRecordSwitch() {
        assertTrue(new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine()
                .contains(" evidenceRecord=off"));
        assertTrue(new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.detection.evidence-record.enabled", "true"), mock(PipelineJobRepository.class))
                .startupSettingsLine().contains(" evidenceRecord=on"));
    }

    @Test
    void theSettingsLineNamesTheHostButNeverAPathAUserOrAKey() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("securedoc.ai.provider", "openai-compatible")
                .withProperty("securedoc.ai.base-url", "https://user:secret@ai.internal:8443/v1/private-path?token=abc")
                .withProperty("securedoc.ai.api-key", "sk-should-never-show")
                .withProperty("securedoc.ai.model", "text-model:9b")
                .withProperty("securedoc.ai.vision.model", "vision model with spaces")
                .withProperty("securedoc.ai.reasoning-effort", "none")
                .withProperty("securedoc.ai.parallelism", "2")
                .withProperty("securedoc.ai.page-batch-size", "1")
                .withProperty("securedoc.ai.page-batch-max-characters", "14000")
                .withProperty("securedoc.work-folder.path", "work");
        String line = new OperationsLogLines(env, mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(line.startsWith("STARTUP_SETTINGS aiProvider=openai-compatible aiHost=ai.internal:8443 textModel=text-model:9b"
                + " visionHost=ai.internal:8443 visionModel=set reasoningEffort=none parallelism=2 requestsAtOnce=learned"
                + " pageBatch=1/14000 readingCleanUp=off workFolder="), line);
        assertTrue(line.contains(" logFile=") && line.contains(" logLevel="), line);
        assertTrue(line.contains(" nameComparison=false "), "task 0268 part 6: the switch, off unless set: " + line);
        assertTrue(new OperationsLogLines(env.withProperty("securedoc.casefields.name-comparison", "true"),
                mock(PipelineJobRepository.class)).startupSettingsLine().contains(" nameComparison=true "));
        for (String secret : new String[]{"secret", "sk-should", "private-path", "token", "user:"}) {
            assertFalse(line.contains(secret), secret + " in " + line);
        }
    }

    /** Owner's standing rule 6 Dec 19:17: each technique switch is named in the settings line, in both positions. */
    @Test
    void theSettingsLineNamesTheTechniqueSwitches() {
        OperationsLogLines unset = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class));
        assertTrue(unset.startupSettingsLine().endsWith(" reading=STANDARD readingServiceEngine=doctr labeller=OFF eitherReader=true turnedText=on"),
                unset.startupSettingsLine());
        OperationsLogLines set = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.reading.engine", "python")
                .withProperty("securedoc.reading.python.engine", "tesseract-passthrough")
                .withProperty("securedoc.labeller.engine", " shadow ")
                .withProperty("securedoc.casefields.either-reader", "false")
                .withProperty("securedoc.reading.turned-text.enabled", "false"), mock(PipelineJobRepository.class));
        assertTrue(set.startupSettingsLine().endsWith(" reading=PYTHON readingServiceEngine=tesseract-passthrough labeller=SHADOW eitherReader=false turnedText=off"),
                set.startupSettingsLine());
    }

    @Test
    void theReadingCleanUpSwitchIsNamedInBothPositions() {
        assertTrue(new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine()
                .contains(" readingCleanUp=off "));
        assertTrue(new OperationsLogLines(new MockEnvironment().withProperty("securedoc.reading.python.clean-up", "true"),
                mock(PipelineJobRepository.class)).startupSettingsLine().contains(" readingCleanUp=on "));
        assertTrue(new OperationsLogLines(new MockEnvironment().withProperty("securedoc.reading.python.clean-up", "false"),
                mock(PipelineJobRepository.class)).startupSettingsLine().contains(" readingCleanUp=off "));
    }

    @Test
    void task0270_theRemovedReadingFallbackSwitchIsNotNamed() {
        // Owner 7 Dec 07:13: the standard fallback is removed; the line names no switch for it.
        assertFalse(new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine()
                .contains("readingStandardFallback"));
    }

    @Test
    void hostsAndWords() {
        assertEquals("none", OperationsLogLines.host(""));
        assertEquals("not-a-link", OperationsLogLines.host("not a link"));
        assertEquals("127.0.0.1:11434", OperationsLogLines.host("http://127.0.0.1:11434/v1"));
        assertEquals("not-set", OperationsLogLines.word(" ", "not-set"));
        assertEquals("set", OperationsLogLines.word("a b", "x"));
    }

    @Test
    void task0274_theStartUpLineNamesThePerEntityFolderSwitch() {
        String off = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(off.contains(" watchedFolderPerEntity=off "), off);
        String on = new OperationsLogLines(new MockEnvironment().withProperty("securedoc.intake.watched-folder.per-entity", "true"),
                mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(on.contains(" watchedFolderPerEntity=on "), on);
    }

    /** Task 0345: the minutes a stage's work may wait with nobody taking it, processing/export, or each stage's. */
    @Test
    void task0345_theSettingsLineNamesTheStageGateMinutes() {
        String byDefault = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(byDefault.contains(" stageGateMinutes=10/15"), byDefault);
        String set = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.processing.stage-gate.not-taken-minutes.find", "5"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(set.contains(" stageGateMinutes=TEXT:10,"), set);
        String wrong = new OperationsLogLines(new MockEnvironment()
                .withProperty("securedoc.processing.stage-gate.not-taken-minutes", "0"), mock(PipelineJobRepository.class))
                .startupSettingsLine();
        assertTrue(wrong.contains(" stageGateMinutes=refused"), wrong);
    }
}
