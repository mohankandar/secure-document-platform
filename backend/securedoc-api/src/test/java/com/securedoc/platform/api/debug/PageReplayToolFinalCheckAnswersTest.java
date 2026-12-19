package com.securedoc.platform.api.debug;

import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.application.secondcheck.FinalPatternCheck;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The replay's final check gets back the vision answer the run's check got at the same moment. A run can look at a
 * finished page twice before keeping it (before a person accepted what was proposed, and after), and the two looks
 * differ: only the first may see a value the check then holds for a person. A replay that gives every check the last
 * look lets that value through, and a never-again case on it passes for the replay's reason, not the product's.
 * Made-up boxes; no values.
 */
class PageReplayToolFinalCheckAnswersTest {

    @TempDir
    Path bundle;

    /** The run's pattern: the first look before keeping sees a date and holds it; the look after a person does not. */
    private static final String RUN_PAGE = """
            {"page": 1, "steps": [
              {"step": "finalCheck.vision.decided", "data": {"read": true, "incomplete": false,
                "items": [{"kind": "SSN", "box": [0.1, 0.3, 0.1, 0.02]},
                          {"kind": "DATE_OF_BIRTH", "box": [0.5, 0.2, 0.1, 0.02]}]}},
              {"step": "finalCheck.held", "data": {"kind": "DOB", "reason": "CHARACTERS_UNSURE", "reader": "VISION",
                "moment": "BEFORE_KEEPING", "box": [0.5, 0.2, 0.1, 0.02]}},
              {"step": "finalCheck.result", "data": {"moment": "BEFORE_KEEPING", "held": 1, "checkedByAPerson": false}},
              {"step": "finalCheck.vision.decided", "data": {"read": true, "incomplete": false,
                "items": [{"kind": "SSN", "box": [0.1, 0.3, 0.4, 0.02]}]}},
              {"step": "finalCheck.result", "data": {"moment": "BEFORE_KEEPING", "held": 0, "checkedByAPerson": true}}
            ]}
            """;

    @Test
    void everyCheckTheReplayRunsGetsTheLookFromBeforeAPersonActed() throws Exception {
        page(bundle, RUN_PAGE);
        Map<Integer, List<PageReplayTool.RecordedCheckAnswer>> answers = PageReplayTool.recordedCheckAnswers(bundle);
        assertEquals(2, answers.get(1).size(), "both looks are kept, not only the last");

        for (FinalPatternCheck.Moment moment : FinalPatternCheck.Moment.values()) {
            VisionPageResult given = PageReplayTool.pick(answers.get(1), moment);
            assertTrue(given.items().stream().anyMatch(i -> i.kind() == VisionPageResult.Kind.DATE_OF_BIRTH),
                    moment + ": the replay's check must see what the run's first look saw");
        }
    }

    @Test
    void theRecordedVisionPortAnswersByTheMomentItIsSetTo() throws Exception {
        page(bundle, """
                {"page": 2, "steps": [
                  {"step": "finalCheck.vision.decided", "data": {"read": true,
                    "items": [{"kind": "SSN", "box": [0.1, 0.1, 0.1, 0.02]}]}},
                  {"step": "finalCheck.result", "data": {"moment": "BEFORE_REVIEW", "checkedByAPerson": false}},
                  {"step": "finalCheck.vision.decided", "data": {"read": true,
                    "items": [{"kind": "CVV", "box": [0.2, 0.2, 0.05, 0.02]}]}},
                  {"step": "finalCheck.result", "data": {"moment": "BEFORE_KEEPING", "checkedByAPerson": false}}
                ]}
                """);
        var port = new PageReplayTool.RecordedCheckVision(PageReplayTool.recordedCheckAnswers(bundle));
        Set<VisionPageResult.Kind> all = Set.of(VisionPageResult.Kind.values());

        port.moment(FinalPatternCheck.Moment.BEFORE_REVIEW);
        assertEquals(VisionPageResult.Kind.SSN, port.read(null, 2, all).items().getFirst().kind());
        port.moment(FinalPatternCheck.Moment.BEFORE_KEEPING);
        assertEquals(VisionPageResult.Kind.CVV, port.read(null, 2, all).items().getFirst().kind());
        assertEquals(false, port.read(null, 3, all).read(), "a page the run's check never read is not read now");
    }

    @Test
    void aBundleWithoutCheckResultsStillGivesItsAnswerToEveryCheck() throws Exception {
        page(bundle, """
                {"page": 1, "steps": [
                  {"step": "finalCheck.vision.decided", "data": {"read": true,
                    "items": [{"kind": "SSN", "box": [0.1, 0.1, 0.1, 0.02]}]}}
                ]}
                """);
        var answers = PageReplayTool.recordedCheckAnswers(bundle).get(1);
        assertEquals(VisionPageResult.Kind.SSN,
                PageReplayTool.pick(answers, FinalPatternCheck.Moment.BEFORE_KEEPING).items().getFirst().kind());
    }

    @Test
    void aRecordedHoldTheReplayDidNotMakeIsReportedMissing() throws Exception {
        page(bundle, RUN_PAGE);
        List<PageReplayTool.Hold> recorded = PageReplayTool.holds(bundle);
        assertEquals(1, recorded.size());

        assertEquals(1, PageReplayTool.missingHolds(recorded, List.of()).size(), "no hold in the replay");
        assertEquals(1, PageReplayTool.missingHolds(recorded,
                List.of(new PageReplayTool.Hold(1, "SSN", new double[] {0.5, 0.2, 0.1, 0.02}))).size(), "another kind");
        assertEquals(1, PageReplayTool.missingHolds(recorded,
                List.of(new PageReplayTool.Hold(1, "DOB", new double[] {0.1, 0.6, 0.1, 0.02}))).size(), "elsewhere");
        assertEquals(0, PageReplayTool.missingHolds(recorded,
                List.of(new PageReplayTool.Hold(1, "DOB", new double[] {0.505, 0.198, 0.1, 0.022}))).size(),
                "the same hold, at another moment or with a slightly different box, is made");
    }

    /** The passport pattern: each keeping round looks at the page the stand-in's covers left and holds something new. */
    private static final String ROUNDS_PAGE = """
            {"page": 1, "steps": [
              {"step": "finalCheck.result", "data": {"moment": "BEFORE_REVIEW", "readAgain": false, "checkedByAPerson": true}},
              {"step": "finalCheck.vision.decided", "data": {"read": true,
                "items": [{"kind": "GOVERNMENT_ID", "box": [0.3, 0.2, 0.1, 0.02]}]}},
              {"step": "finalCheck.held", "data": {"kind": "ID", "reason": "CHARACTERS_UNSURE", "box": [0.3, 0.2, 0.1, 0.02]}},
              {"step": "finalCheck.result", "data": {"moment": "BEFORE_KEEPING", "held": 1, "checkedByAPerson": true}},
              {"step": "finalCheck.vision.decided", "data": {"read": true,
                "items": [{"kind": "GOVERNMENT_ID", "box": [0.3, 0.4, 0.1, 0.02]}]}},
              {"step": "finalCheck.vision.decided", "data": {"read": true,
                "items": [{"kind": "SSN", "box": [0.3, 0.6, 0.1, 0.02]}]}},
              {"step": "finalCheck.held", "data": {"kind": "ID", "reason": "CHARACTERS_UNSURE", "box": [0.3, 0.4, 0.1, 0.02]}},
              {"step": "finalCheck.result", "data": {"moment": "BEFORE_KEEPING", "held": 1, "checkedByAPerson": true}}
            ]}
            """;

    @Test
    void eachKeepingRoundGetsTheRunsSameRoundAndEachLookItsOwnAnswer() throws Exception {
        page(bundle, ROUNDS_PAGE);
        var port = new PageReplayTool.RecordedCheckVision(PageReplayTool.recordedCheckAnswers(bundle));
        Set<VisionPageResult.Kind> all = Set.of(VisionPageResult.Kind.values());

        port.moment(FinalPatternCheck.Moment.BEFORE_KEEPING);
        assertEquals(0.2, port.read(null, 1, all).items().getFirst().box().top(), 1e-9, "round 1: the first look");
        port.moment(FinalPatternCheck.Moment.BEFORE_KEEPING);
        assertEquals(0.4, port.read(null, 1, all).items().getFirst().box().top(), 1e-9, "round 2: its first look");
        assertEquals(VisionPageResult.Kind.SSN, port.read(null, 1, all).items().getFirst().kind(), "round 2: its second look");
        port.moment(FinalPatternCheck.Moment.BEFORE_KEEPING);
        assertEquals(0.4, port.read(null, 1, all).items().getFirst().box().top(), 1e-9, "past the run's rounds: its last");
    }

    @Test
    void aHoldOfALaterKeepingRoundTheReplayDidNotMakeIsReportedMissing() throws Exception {
        page(bundle, ROUNDS_PAGE);
        List<PageReplayTool.Hold> recorded = PageReplayTool.holds(bundle);
        assertEquals(2, recorded.size(), "both rounds' holds are recorded");
        List<PageReplayTool.Hold> missing = PageReplayTool.missingHolds(recorded,
                List.of(new PageReplayTool.Hold(1, "ID", new double[] {0.3, 0.2, 0.1, 0.02})));
        assertEquals(1, missing.size(), "a replay that keeps once makes only the first round's hold");
        assertEquals(0.4, missing.getFirst().box()[1], 1e-9);
    }

    private static void page(Path bundle, String trace) throws Exception {
        Path dir = Files.createDirectories(bundle.resolve("page-1"));
        Files.writeString(dir.resolve("trace.json"), trace);
    }
}
