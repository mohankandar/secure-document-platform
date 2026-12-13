package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Answer;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Decision;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Outcome;
import com.securedoc.platform.application.detection.clerk.ClerkService.Item;
import com.securedoc.platform.application.detection.clerk.ClerkService.PageQuestion;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.suspects.SuspectList.Source;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import com.securedoc.platform.application.port.out.ClerkPort.Reply;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0336: the clerk's question, reply and decisions go to the development debug trace (off: nothing). */
class ClerkStepTraceTest {

    private final List<DebugTrace.Entry> entries = new ArrayList<>();
    private final List<DebugTrace.Box> boxes = new ArrayList<>();

    @AfterEach
    void off() {
        DebugTrace.uninstall();
    }

    private static PageQuestion question() {
        ValuePlace box = new ValuePlace(0, 11, 0.1, 0.2, 0.3, 0.02, true);
        return new PageQuestion(1, List.of(new Suspect(1, box, "123-45-6789", Source.FINDING, EntityType.SSN)),
                Set.of(1));
    }

    private static Reply reply() {
        return Reply.of(Map.of(1, new Answer(1, "social security number", "SSN#")));
    }

    @Test
    void theQuestionTheReplyAndEachDecisionAreTraced() {
        DebugTrace.install((target, e, images, b) -> {
            entries.addAll(e);
            boxes.addAll(b);
        }, false);
        try (var scope = DebugTrace.open(new DebugTrace.Target("case-1", "file.pdf"), true)) {
            ClerkStep.traceQuestion(question(), reply());
            ClerkStep.traceDecisions(
                    List.of(new Item("f-1", EntityType.SSN, 1, question().suspects().get(0).place())),
                    Map.of("f-1", new Decision(Outcome.COVER, EntityType.SSN, "own label")));
        }
        assertEquals(List.of("clerk.question", "clerk.reply", "clerk.decision"),
                entries.stream().map(DebugTrace.Entry::step).toList());
        assertTrue(entries.get(0).data().keySet().containsAll(List.of("suspects", "asked", "profile")));
        assertEquals(true, entries.get(1).data().get("answered"));
        String answers = entries.get(1).data().get("answers").toString();
        assertTrue(answers.contains("social security number") && answers.contains("SSN#"), answers);
        assertEquals("COVER", entries.get(2).data().get("outcome"));
        assertEquals("f-1", entries.get(2).data().get("finding"));
        assertEquals(1, boxes.size());
        assertEquals("clerk", boxes.get(0).layer());
    }

    @Test
    void withTheTraceOffNothingIsGathered() {
        ClerkStep.traceQuestion(question(), reply());
        ClerkStep.traceDecisions(List.of(new Item("f-1", EntityType.SSN, 1, question().suspects().get(0).place())),
                Map.of());
        assertFalse(DebugTrace.on());
        assertTrue(entries.isEmpty());
    }

    @Test
    void aFailureWhileDecidingLeavesEveryItemWithAPersonAndNamesWhereItWasThrown() {
        // Proof round 20261212-231457, ts1w-37: an unexpected error while deciding stopped the case (LV-SYS-001).
        Map<String, Decision> decided = ClerkStep.decidedOrNone(
                com.securedoc.platform.domain.identity.DocumentId.generate(), () -> {
                    throw new StringIndexOutOfBoundsException("begin 40, end 51, length 15");
                });
        assertTrue(decided.isEmpty(), "no decision: nothing is saved, every item stays with a person");
        String at = ClerkStep.thrownAt(new IllegalStateException());
        assertTrue(at.startsWith("ClerkStepTraceTest."), at);
    }
}
