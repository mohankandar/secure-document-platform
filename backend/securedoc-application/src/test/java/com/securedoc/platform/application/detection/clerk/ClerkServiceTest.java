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
    @DisplayName("One question a page: its suspects, the asked items' ids marked; a cover applied with the proof as rule, a keep left with a person")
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
        // Design chat 12 Dec 20:55: the clerk may cover, never keep. Its keep is a hint; the item stays asked.
        assertEquals(FindingStatus.DETECTED, ref.status(), "a clerk keep leaves the item with a person");
        assertNull(ref.decision());
        assertTrue(ClerkService.asked(ref), "still asked");
    }

    @Test
    @DisplayName("ts1w-43 (proof round 20261212-231457): a co-owner's SSN the clerk calls another label's ends covered or asked, never kept")
    void coOwnersSsnIsNeverKept() {
        // As the product read the page: OCR lost the co-owner's "SSN#", the row's other labels stood beside the value.
        String text = "Owner Allison Whitlock Social Security No. 412-55-7531\n"
                + "Co-Owner Rajesh Whitlock 412-55-7532 Relationship Spouse";
        int at = text.indexOf("412-55-7532");
        Finding coOwner = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.SSN,
                FindingLocation.withBounds(1, at, at + 11, FindingLocation.BoundingBox.of(0.3, 0.2, 0.12, 0.015)),
                Confidence.of(0.7), DetectorSource.of("pattern", "1"));
        coOwner.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.OCR, FindingPlacement.Method.PATTERN,
                FindingPlacement.How.READER_WORDS, "OTHER_LABEL_CLAIMS"));
        List<Item> items = List.of(ClerkService.item(coOwner));
        Map<Integer, PageWords> pages = Map.of(1, PageWords.fromText(text));
        Map<Integer, PageQuestion> q = ClerkService.questions(items, pages, true);
        for (Answer answer : List.of(new Answer(1, "relationship", "Relationship"),
                new Answer(1, "reference number", "Reference No."), new Answer(1, "SSN", "SSN#"))) {
            Map<String, Decision> decisions = ClerkService.decide(items, pages, q, Map.of(1, Reply.of(Map.of(1, answer))),
                    ON, TODAY);
            ClerkService.apply(List.of(coOwner), decisions);
            assertTrue(coOwner.status() == FindingStatus.CONFIRMED || ClerkService.asked(coOwner),
                    "covered or still asked, never kept: " + answer.reason());
        }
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

    @Test
    @DisplayName("An item whose text place is past the clerk's own reading of the page stays with a person")
    void anItemPastThePageTextStaysWithAPerson() {
        // A guard written while looking for ts1w-37's cause (round 20261212-231457): the search's offsets can be past
        // the clerk's own, shorter reading of the page. The rules already handle it; it stays a guard.
        PageWords page = PageWords.fromText("SSN 412-55-7531");
        Item item = new Item("f-1", EntityType.SSN, 1,
                new com.securedoc.platform.application.detection.ownlabel.ValuePlace(40, 51, 0.1, 0.1, 0.2, 0.02, false));
        Map<Integer, PageQuestion> questions = ClerkService.questions(List.of(item), Map.of(1, page), true);
        Map<Integer, Answer> answers = new java.util.HashMap<>();
        for (int id : questions.get(1).asked()) answers.put(id, new Answer(id, "social security number", "SSN"));
        assertFalse(answers.isEmpty(), "the item is asked");
        Map<Integer, Reply> replies = Map.of(1, Reply.of(answers));
        Map<String, Decision> decided = ClerkService.decide(List.of(item), Map.of(1, page), questions, replies, ON, TODAY);
        assertEquals(ClerkRules.Outcome.PERSON, decided.get("f-1").outcome());
    }

    /** A page with word boxes: line n at top 0.05 + n x 0.03, character i at left 0.05 + i x 0.01. */
    private static PageWords boxedPage(String... lines) {
        String text = String.join("\n", lines);
        List<com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan> spans = new java.util.ArrayList<>();
        int lineStart = 0;
        for (int row = 0; row < lines.length; row++) {
            String line = lines[row];
            int i = 0;
            while (i < line.length()) {
                if (line.charAt(i) == ' ') { i++; continue; }
                int j = i;
                while (j < line.length() && line.charAt(j) != ' ') j++;
                spans.add(new com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan(lineStart + i,
                        lineStart + j, 0.05 + i * 0.01, 0.05 + row * 0.03, (j - i) * 0.01, 0.02, 0.9));
                i = j;
            }
            lineStart += line.length() + 1;
        }
        return PageWords.fromPageText(new com.securedoc.platform.application.port.out.TextExtractionPort.PageText(
                1, 1000, 1000, text, spans));
    }

    @Test
    @DisplayName("On a page with word boxes, an item is asked by its box, never by offsets from another reading (ts1w-43)")
    void anItemIsAskedByItsBoxOnAPageWithBoxes() {
        // Replay 20261213-143055 of ts1w-43: the search read the page with one reader and the clerk with another; the
        // finding's offsets fell on "you sign this" in the clerk's text, so the clerk was asked about those words, said
        // not sensitive, and in round 20261212-231457 that keep let the co-owner's SSN through.
        PageWords page = boxedPage("Co-owner SSN# 036-24-2186", "Before you sign this read it");
        String text = String.join("\n", "Co-owner SSN# 036-24-2186", "Before you sign this read it");
        int wrongStart = text.indexOf("you sign this");
        // The SSN's box: line 0, characters 14-25.
        Finding f = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.SSN,
                FindingLocation.withBounds(1, wrongStart, wrongStart + "you sign this".length(),
                        FindingLocation.BoundingBox.of(0.05 + 14 * 0.01, 0.05, 11 * 0.01, 0.02)),
                Confidence.of(0.7), DetectorSource.of("pattern", "1"));
        f.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.OCR, FindingPlacement.Method.PATTERN,
                FindingPlacement.How.READER_WORDS, "STRONG_SHAPE_NO_LABEL"));
        Item item = ClerkService.item(f);
        Map<Integer, PageQuestion> questions = ClerkService.questions(List.of(item), Map.of(1, page), true);
        PageQuestion q = questions.get(1);
        List<String> askedTexts = q.suspects().stream().filter(x -> q.asked().contains(x.id()))
                .map(x -> x.text()).toList();
        assertEquals(List.of("036-24-2186"), askedTexts);
    }
}
