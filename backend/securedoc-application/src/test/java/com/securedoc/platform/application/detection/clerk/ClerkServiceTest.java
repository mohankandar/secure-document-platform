package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.detection.clerk.ClerkRules.Answer;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Decision;
import com.securedoc.platform.application.detection.clerk.ClerkService.Counts;
import com.securedoc.platform.application.detection.clerk.ClerkService.Item;
import com.securedoc.platform.application.detection.clerk.ClerkService.PageQuestion;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.ClerkPort.Reply;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0336: the clerk for one document, apart from jobs: what is asked, the questions, the decisions applied. */
class ClerkServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 12);
    private static final String TEXT = "Social Security No. 412-55-7531\nReference No. 1111-2222";
    private static final Set<EntityType> ON = EnumSet.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER);

    /** A finding at {@code value}'s offsets on page 1 of {@link #TEXT}, with a box, held for a person or not. */
    private static Finding finding(EntityType kind, String value, String personReason) {
        int at = TEXT.indexOf(value);
        Finding f = Finding.create(TenantId.generate(), DocumentId.generate(), kind,
                FindingLocation.withBounds(1, at, at + value.length(), FindingLocation.BoundingBox.of(0.1, 0.1, 0.2, 0.02)),
                Confidence.of(0.7), DetectorSource.of("pattern", "1"));
        f.applyPlacement(personReason == null
                ? FindingPlacement.automatic(FindingPlacement.Reader.PDF_TEXT, FindingPlacement.Method.PATTERN,
                        FindingPlacement.How.READER_WORDS)
                : FindingPlacement.forPerson(FindingPlacement.Reader.PDF_TEXT, FindingPlacement.Method.PATTERN,
                        FindingPlacement.How.READER_WORDS, personReason));
        return f;
    }

    @Test
    @DisplayName("Only DETECTED findings with a box and a reason for a person are asked; pages to check never")
    void whatIsAsked() {
        assertTrue(ClerkService.asked(finding(EntityType.SSN, "412-55-7531", "NO_LABEL")));
        assertFalse(ClerkService.asked(finding(EntityType.SSN, "412-55-7531", null)), "no reason for a person");
        Finding confirmed = finding(EntityType.SSN, "412-55-7531", "NO_LABEL");
        confirmed.confirmAutomatically("X", "x");
        assertFalse(ClerkService.asked(confirmed), "already covered");
        Finding unread = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.UNREAD_PAGE,
                FindingLocation.withBounds(1, 0, 0, FindingLocation.BoundingBox.of(0, 0, 1, 1)), Confidence.of(0.5),
                DetectorSource.of("ai-page-check", "1"));
        unread.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.OCR, FindingPlacement.Method.CHECK,
                FindingPlacement.How.READER_WORDS, "AI_ANSWER_NOT_USABLE"));
        assertFalse(ClerkService.asked(unread), "a page to check is never the clerk's");
        Finding noBox = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.SSN,
                FindingLocation.textOnly(1, 20, 31), Confidence.of(0.7), DetectorSource.of("pattern", "1"));
        noBox.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.PDF_TEXT, FindingPlacement.Method.PATTERN,
                FindingPlacement.How.READER_WORDS, "NO_LABEL"));
        assertFalse(ClerkService.asked(noBox), "an unplaced item stays with a person");
        for (String net : List.of("final-check", "final-check-wide", "second-check")) {
            Finding f = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.SSN,
                    FindingLocation.withBounds(1, 20, 31, FindingLocation.BoundingBox.of(0.1, 0.1, 0.2, 0.02)),
                    Confidence.of(0.7), DetectorSource.of(net, "1"));
            f.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.PDF_TEXT, FindingPlacement.Method.CHECK,
                    FindingPlacement.How.READER_WORDS, "SHAPE_NEAR_KIND_WORD"));
            assertFalse(ClerkService.asked(f), "the net's finding is never the clerk's: " + net);
        }
    }

    @Test
    @DisplayName("One question a page: its suspects, the asked items' ids marked; decisions applied with the proof as rule")
    void questionsDecideApply() {
        Finding ssn = finding(EntityType.SSN, "412-55-7531", "NO_LABEL");
        Finding ref = finding(EntityType.BANK_ACCOUNT_NUMBER, "1111-2222", "NO_BANK_CONTEXT");
        List<Finding> findings = List.of(ssn, ref);
        List<Item> items = findings.stream().map(ClerkService::item).toList();
        Map<Integer, PageWords> pages = Map.of(1, PageWords.fromText(TEXT));
        Map<Integer, PageQuestion> q = ClerkService.questions(items, pages, true);
        assertEquals(Set.of(1), q.keySet());
        assertEquals(Set.of(1, 2), q.get(1).asked());
        Reply reply = Reply.of(Map.of(1, new Answer(1, "SSN", "Social Security No."),
                2, new Answer(2, "reference number", "Reference No.")));
        Map<String, Decision> decisions = ClerkService.decide(items, pages, q, Map.of(1, reply), ON, TODAY);
        Counts counts = ClerkService.apply(findings, decisions);
        assertEquals(new Counts(2, 1, 1, 0), counts);
        assertEquals(FindingStatus.CONFIRMED, ssn.status());
        assertEquals("AUTO:CLERK_OWN_LABEL", ssn.decision().decidedBy());
        assertEquals(FindingStatus.DISMISSED, ref.status());
        assertEquals("AUTO:CLERK_OTHER_LABEL", ref.decision().decidedBy());
    }

    @Test
    @DisplayName("Not answered: every item stays with a person, unchanged")
    void notAnswered() {
        Finding ssn = finding(EntityType.SSN, "412-55-7531", "NO_LABEL");
        List<Item> items = List.of(ClerkService.item(ssn));
        Map<Integer, PageWords> pages = Map.of(1, PageWords.fromText(TEXT));
        Map<Integer, PageQuestion> q = ClerkService.questions(items, pages, true);
        Map<String, Decision> decisions = ClerkService.decide(items, pages, q,
                Map.of(1, Reply.notAnswered("TIMEOUT")), ON, TODAY);
        assertEquals(new Counts(1, 0, 0, 1), ClerkService.apply(List.of(ssn), decisions));
        assertEquals(FindingStatus.DETECTED, ssn.status());
        assertNull(ssn.decision());
    }

    @Test
    @DisplayName("A finding decided in the meantime is left as it is")
    void decidedMeanwhile() {
        Finding ssn = finding(EntityType.SSN, "412-55-7531", "NO_LABEL");
        List<Item> items = List.of(ClerkService.item(ssn));
        Map<Integer, PageWords> pages = Map.of(1, PageWords.fromText(TEXT));
        Map<Integer, PageQuestion> q = ClerkService.questions(items, pages, true);
        Map<String, Decision> decisions = ClerkService.decide(items, pages, q,
                Map.of(1, Reply.of(Map.of(1, new Answer(1, "SSN", "Social Security No.")))), ON, TODAY);
        ssn.dismiss(com.securedoc.platform.domain.identity.ActorId.of(java.util.UUID.randomUUID()), "a person");
        assertEquals(new Counts(1, 0, 0, 1), ClerkService.apply(List.of(ssn), decisions));
        assertEquals(FindingStatus.DISMISSED, ssn.status());
    }
}
