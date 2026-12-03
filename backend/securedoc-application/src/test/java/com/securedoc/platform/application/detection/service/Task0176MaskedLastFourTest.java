package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.LastFour;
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
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingPlacement;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0176 (owner 3 Dec 09:10; DET-04, the v6d-26 leak): with "Treat labeled last-four SSNs as sensitive" on, a masked
 * SSN the AI or the vision model proposes ("XXX-XX-5130") is the labelled last four: covered under its own SSN label,
 * a person otherwise, never dropped for the mask. The final check holds one still readable under its SSN label. Masked
 * cards and accounts ("****1234") stay must-not; with the setting off nothing changes. Made-up values.
 */
class Task0176MaskedLastFourTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v2", "d".repeat(64));

    // ------------------------------------------------------------------------------------------- vision, detection

    @Test
    void aVisionMaskedSsnUnderItsSsnLabelIsCoveredAsTheLabelledLastFour() {
        PageText page = paystub("SSN");
        List<Candidate> found = vision(page, Kind.SSN, valueBox(), true);
        assertEquals(1, found.size(), "never dropped");
        assertNull(found.get(0).placement().reason(), "covered without a person");
        assertTrue(found.get(0).location().hasBoundingBox());
    }

    @Test
    void withTheSettingOffAVisionMaskedSsnIsDroppedAsBefore() {
        assertTrue(vision(paystub("SSN"), Kind.SSN, valueBox(), false).isEmpty());
    }

    @Test
    void aVisionMaskedSsnUnderTheLabelOfSomethingElseGoesToAPersonNotDropped() {
        // The v6d-26 cause (C's replay 09:53): the row walk took "Employee" as the value's label.
        List<Candidate> found = vision(paystub("Employee"), Kind.SSN, valueBox(), true);
        assertEquals(1, found.size(), "never dropped");
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS.name(), found.get(0).placement().reason());
    }

    @Test
    void aVisionMaskedSsnWithNoLabelGoesToAPerson() {
        List<Candidate> found = vision(paystub("Tamika"), Kind.SSN, valueBox(), true);
        assertEquals(1, found.size(), "never dropped");
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, found.get(0).placement().reason());
    }

    @Test
    void aMaskedAccountTheModelCallsAnSsnStaysMustNot() {
        PageText page = row(new String[] {"Checking", "****1234"}, new double[] {0.10, 0.30}, 0.30);
        BoundingBox box = BoundingBox.of(0.30, 0.30, 0.06, 0.012);
        assertTrue(vision(page, Kind.SSN, box, true).isEmpty(), "no SSN mask: dropped as before");
        PageText card = row(new String[] {"Card", "XXXX-XXXX-XXXX-1005"}, new double[] {0.10, 0.30}, 0.30);
        assertTrue(vision(card, Kind.SSN, BoundingBox.of(0.30, 0.30, 0.14, 0.012), true).isEmpty());
        assertTrue(vision(card, Kind.CREDIT_CARD_NUMBER, BoundingBox.of(0.30, 0.30, 0.14, 0.012), true).isEmpty(),
                "a masked card is still no card");
    }

    // ------------------------------------------------------------------------------------------------- AI path

    @Test
    void anAiLastFourCutToItsDigitsAfterTheMaskIsCoveredUnderItsSsnLabel() {
        String text = "Employee Tamika Sample\nSSN XXX-XX-5130 Pay Date 03/14/2026";
        PageText page = new PageText(1, 612, 792, text, List.of(), ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        int at = text.indexOf("5130");
        DetectedEntity kept = SensitiveDataDetectionService.byRule(EntityType.SSN, page, new HashMap<>(), TODAY, true,
                new DetectedEntity("SSN", 1, at, at + 4, 0.9, "ai", "1"));
        assertNotNull(kept);
        assertNull(kept.reasonCode(), "covered without a person");
        assertEquals(at, kept.startOffset(), "the visible four are covered");
        assertEquals(at + 4, kept.endOffset());
    }

    @Test
    void theRuleKnowsAnSsnMaskedToItsLastFour() {
        assertTrue(OwnLabelRule.ssnMaskedLastFour("XXX-XX-5130"));
        assertTrue(OwnLabelRule.ssnMaskedLastFour("***-**-5130"));
        assertTrue(OwnLabelRule.ssnMaskedLastFour("xxx xx 5130"));
        assertFalse(OwnLabelRule.ssnMaskedLastFour("****5130"));
        assertFalse(OwnLabelRule.ssnMaskedLastFour("XXXX-XXXX-XXXX-5130"));
        assertFalse(OwnLabelRule.ssnMaskedLastFour("123-45-6789"));
    }

    @Test
    void aTextProposalOfTheWholeMaskIsReadTheSameWay() {
        String text = "SSN: XXX-XX-5130";
        int at = text.indexOf("XXX");
        Outcome on = OwnLabelRule.evaluateProposal(EntityType.SSN, PageWords.fromText(text),
                ValuePlace.ofText(at, text.length()), TODAY, LastFour.DETECT);
        assertTrue(on.covers());
        Outcome off = OwnLabelRule.evaluateProposal(EntityType.SSN, PageWords.fromText(text),
                ValuePlace.ofText(at, text.length()), TODAY, LastFour.OFF);
        assertTrue(off.dropped(), "setting off: as before");
    }

    // -------------------------------------------------------------------------------------------- the final check

    @Test
    void theFinalCheckHoldsALabelledLastFourStillReadable() {
        VisionFindings.Decision held = VisionFindings.decideModelBox(EntityType.SSN, valueBox(), paystub("SSN"), false,
                TODAY, true);
        assertNotNull(held, "a value left readable");
        assertNull(held.reason());
    }

    @Test
    void theFinalCheckIgnoresACoveredLastFourAnUnlabelledOneAndTheSettingOff() {
        // Covered: the finished page's words have no digits left after the mask.
        PageText covered = row(new String[] {"SSN", "XXX-XX-"}, new double[] {0.10, 0.20}, 0.30);
        assertNull(VisionFindings.decideModelBox(EntityType.SSN, valueBox(), covered, false, TODAY, true));
        assertNull(VisionFindings.decideModelBox(EntityType.SSN, valueBox(), paystub("Tamika"), false, TODAY, true),
                "no SSN label: no hit");
        assertNull(VisionFindings.decideModelBox(EntityType.SSN, valueBox(), paystub("Employee"), false, TODAY, true),
                "the label of something else: no hit");
        assertNull(VisionFindings.decideModelBox(EntityType.SSN, valueBox(), paystub("SSN"), false, TODAY, false),
                "setting off: no hit");
    }

    // ---------------------------------------------------------------------------------------------------- helpers

    private static List<Candidate> vision(PageText page, Kind kind, BoundingBox box, boolean lastFour) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(kind, box)), false),
                policy(lastFour), page, false, TODAY);
    }

    private static BoundingBox valueBox() {
        return BoundingBox.of(0.20, 0.30, 0.0825, 0.012);
    }

    /** "<label> XXX-XX-5130 Pay Date 03/14/2026" on one row, a title row above. */
    private static PageText paystub(String label) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        add(text, spans, new String[] {"Northwind", "Bakery"}, new double[] {0.10, 0.20}, 0.10);
        text.append('\n');
        add(text, spans, new String[] {label, "XXX-XX-5130", "Pay", "Date", "03/14/2026"},
                new double[] {0.10, 0.20, 0.45, 0.48, 0.52}, 0.30);
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static PageText row(String[] words, double[] lefts, double top) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        add(text, spans, words, lefts, top);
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

    private static TenantRedactionPolicy policy(boolean lastFour) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ACCOUNT_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, lastFour,
                Instant.now());
    }
}
