package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0168 part 3 (owner 2 Dec 07:51-08:10; design chat 12:28): an AI or vision proposal is never dropped for want of a
 * label the rules know. It goes to a person as {@code LABEL_NOT_RECOGNISED}, boxed, with the label words before it (never
 * a value); 3 or more on a page are one page item; the spelling is normalised for the recurrence count. Made-up values.
 */
class Task0168ProposalsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v2", "d".repeat(64));

    // ------------------------------------------------------------------------------------------ the rule (3.1)

    @Test
    void aProposalWithALabelTheListDoesNotKnowGoesToAPersonWithThatLabel() {
        String page = "Applicant J. Sample\nGeburtsdatum: 04/05/1961\nPage 1 of 1";
        int at = page.indexOf("04/05/1961");
        Outcome rules = OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromText(page),
                ValuePlace.ofText(at, at + 10), TODAY);
        assertTrue(rules.dropped(), "the rules alone still drop it (D3)");
        Outcome proposal = OwnLabelRule.evaluateProposal(EntityType.DATE_OF_BIRTH, PageWords.fromText(page),
                ValuePlace.ofText(at, at + 10), TODAY);
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, proposal.reason());
        assertEquals("Geburtsdatum:", proposal.labelWords());
    }

    @Test
    void wordsBeforeAValueThatAreNoLabelAreNeverKeptAsLabelWords() {
        // A name before a date is a value: no label's end (colon, "#", "No."), so nothing is kept.
        assertNull(labelWordsOf("Co-applicant Maria Sample 04/05/1961", "04/05/1961"));
        // Words with a digit are not taken; the label stops there.
        assertEquals("Cust. No.", labelWordsOf("Ref 77 Cust. No. 004417733", "004417733"));
        assertEquals("Kto #", labelWordsOf("Kto # 004417733", "004417733"));
    }

    @Test
    void aMaskedValueAndALabelOfSomethingElseStillDropAProposal() {
        String masked = "Card XXXXXXXXXXXX1005";
        int m = masked.indexOf("XXXX");
        assertTrue(OwnLabelRule.evaluateProposal(EntityType.CREDIT_CARD_NUMBER, PageWords.fromText(masked),
                ValuePlace.ofText(m, masked.length()), TODAY).dropped());
        String loan = "Applicant J. Sample\nLoan # 004417733\nPage 1 of 1";
        int l = loan.indexOf("004417733");
        assertTrue(OwnLabelRule.evaluateProposal(EntityType.BANK_ACCOUNT_NUMBER, PageWords.fromText(loan),
                ValuePlace.ofText(l, l + 9), TODAY).dropped(), "labels of something else still win");
    }

    // ------------------------------------------------------------------------------------- vision and AI paths

    /** v6's photo IDs: OCR reads the dates but none of the card's small labels; the model boxes the date of birth. */
    @Test
    void aVisionDateOfBirthOnAnIdCardWhoseLabelOcrDidNotReadGoesToAPerson() {
        PageText card = page(new String[] {"FL", "DRIVER", "LICENSE"}, new double[] {0.10, 0.15, 0.25}, 0.10,
                new String[] {"04/05/1961"}, new double[] {0.40}, 0.30);
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(
                new VisionPageResult.Item(Kind.DATE_OF_BIRTH, FindingLocation.BoundingBox.of(0.40, 0.30, 0.08, 0.012))),
                false), policy(), card, false, TODAY);
        assertEquals(1, found.size(), "never dropped");
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, found.get(0).placement().reason());
        assertTrue(found.get(0).location().hasBoundingBox(), "boxed");
        // Task 0365 (fail closed; was "no value" since 0165): the final check holds it for a person too.
        assertEquals("LABEL_NOT_RECOGNISED", VisionFindings.decideModelBox(EntityType.DATE_OF_BIRTH,
                FindingLocation.BoundingBox.of(0.40, 0.30, 0.08, 0.012), card, false, TODAY).reason());
    }

    @Test
    void anAiValueWithALabelTheListDoesNotKnowIsKeptForAPerson() {
        String text = "Applicant J. Sample\nGeburtsdatum: 04/05/1961";
        PageText page = new PageText(1, 612, 792, text, List.of(), ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        int at = text.indexOf("04/05/1961");
        DetectedEntity kept = SensitiveDataDetectionService.byRule(EntityType.DATE_OF_BIRTH, page, new HashMap<>(), TODAY,
                new DetectedEntity("DATE_OF_BIRTH", 1, at, at + 10, 0.9, "ai", "1"));
        assertEquals("LABEL_NOT_RECOGNISED", kept.reasonCode());
        assertEquals("Geburtsdatum:", kept.labelWords());
    }

    // ----------------------------------------------------------------------------------------- one page item (3.2)

    @Test
    void threeOrMoreOnOnePageAreOnePageItemAndTwoAreNot() {
        List<Finding> findings = new ArrayList<>();
        for (int i = 0; i < 3; i++) findings.add(proposal(1, "DOB:"));
        findings.add(proposal(2, "Score:"));
        findings.add(proposal(2, null));
        assertEquals(1, LabelsNotRecognised.markAndLog(findings, "t"));
        for (int i = 0; i < 3; i++) {
            assertEquals(FindingPlacement.LABELS_NOT_RECOGNISED_ON_PAGE, findings.get(i).placement().reason());
            assertEquals("DOB:", findings.get(i).placement().labelWords(), "every box keeps its label words");
        }
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, findings.get(3).placement().reason());
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, findings.get(4).placement().reason());
    }

    // ------------------------------------------------------------------------------------------- the spelling (3a)

    @Test
    void oneSpellingWhateverItsCaseDotsColonsAndSpaces() {
        assertEquals("driver lic no", LabelSpelling.normalise("Driver Lic. No."));
        assertEquals("driver lic no", LabelSpelling.normalise("DRIVER LIC NO"));
        assertEquals("driver lic no", LabelSpelling.normalise("Driver  Lic No:"));
        assertNull(LabelSpelling.normalise(null));
        assertNull(LabelSpelling.normalise(" .: "));
    }

    // ---------------------------------------------------------------------------------------------------- helpers

    private static String labelWordsOf(String text, String value) {
        int at = text.indexOf(value);
        Outcome o = OwnLabelRule.evaluateProposal(EntityType.BANK_ACCOUNT_NUMBER, PageWords.fromText(text),
                ValuePlace.ofText(at, at + value.length()), TODAY);
        return o.labelWords();
    }

    private static Finding proposal(int page, String labelWords) {
        Finding f = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.DATE_OF_BIRTH,
                FindingLocation.withBounds(page, 0, 0, FindingLocation.BoundingBox.of(0.4, 0.3, 0.08, 0.012)),
                Confidence.of(0.75), new DetectorSource("vision", "1"), FindingOrigin.of(DetectionPath.VISION, List.of()));
        f.applyPlacement(new FindingPlacement(FindingPlacement.Reader.VISION, FindingPlacement.Method.AI_MODEL,
                FindingPlacement.How.MODEL_BOX, FindingPlacement.LABEL_NOT_RECOGNISED, null, null, labelWords));
        return f;
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.CREDIT_SCORE, EntityType.DRIVERS_LICENSE_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }

    /** Two rows of words, each word 0.0075 wide per character. */
    private static PageText page(String[] row1, double[] left1, double top1, String[] row2, double[] left2, double top2) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        add(text, spans, row1, left1, top1);
        text.append('\n');
        add(text, spans, row2, left2, top2);
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static void add(StringBuilder text, List<TextSpan> spans, String[] words, double[] lefts, double top) {
        for (int i = 0; i < words.length; i++) {
            if (i > 0) text.append(' ');
            int start = text.length();
            text.append(words[i]);
            spans.add(new TextSpan(start, text.length(), lefts[i], top, 0.0075 * words[i].length(), 0.012, 0.95));
        }
    }
}
