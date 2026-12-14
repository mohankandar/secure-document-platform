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

    // ------------------------------------------------------------------------------------- step 3: the row walk

    /**
     * v6d-26's scanned paystub p1, the words as the rules saw them (C's replay with 0181's tool, 3 Dec 10:15; full
     * precision): the row above's "Employee" boxed two lines tall came before the value's own label "SSN" in the walk.
     */
    private static PageText v6d26() {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        Object[][] words = {
                {"|", 0.06507821618772323, 0.1754986241667712, 0.007584980368395666, 0.018815071660294225},
                {"Employee", 0.07682887662703426, 0.17333873765101473, 0.05298525933846081, 0.02053086935972695},
                {"Tamika", 0.21203984029375597, 0.16995436621664653, 0.03953940812386772, 0.010140893421177577},
                {"Lindgren", 0.25423539368946363, 0.1681376392407766, 0.04554535270126536, 0.012426586873433398},
                {"Employee", 0.48978272340474294, 0.15883195995326513, 0.05622777128245737, 0.012830303979182306},
                {"ID", 0.5490701465303576, 0.1582869418605042, 0.011204876012160914, 0.008658313282124297},
                {"E585123", 0.6286541649602365, 0.15392679711841634, 0.04699097825915344, 0.010010765586383141},
                {"\n", 0, 0, 0, 0},
                {"SSN", 0.07508703185939028, 0.19764257240682528, 0.02402377830959107, 0.009142773809023091},
                {"XXX-XX-5130", 0.2139323505433353, 0.19012442153682646, 0.07318902665462193, 0.01141260230428659},
                {"Pay", 0.49167523365432236, 0.18160599060552524, 0.0209496670929758, 0.011085307721392268},
                {"Date", 0.5157106754620039, 0.1805159544200033, 0.02562614109676986, 0.009203331374885326},
                {"03/14/2026", 0.6299864314092077, 0.17451174269656264, 0.059301882499072534, 0.01088777006681313},
                {"\n", 0, 0, 0, 0},
                {"Advice", 0.0763931754368131, 0.21771385889971562, 0.039005287194808086, 0.01012070756589023},
                {"#", 0.11810685364655805, 0.21817597312217918, 0.006879662836587294, 0.007671366822187248},
                {"274744439", 0.2151862483776612, 0.21048047045288854, 0.05913348177169131, 0.016645801534988486},
                {"11/01/2026", 0.6318789416587872, 0.1959938786104264, 0.058233640640953155, 0.010847398356238214}};
        for (Object[] w : words) {
            String word = (String) w[0];
            if (word.equals("\n")) {
                text.append('\n');
                continue;
            }
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], (double) w[3], (double) w[4], 0.95));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.89);
    }

    @Test
    void theV6d26PaystubRowReadsItsOwnSsnLabelNotTheTallBoxOfTheRowAbove() {
        PageText page = v6d26();
        int at = page.text().indexOf("5130");
        // As OwnLabelRuleReader.lastFours decides the four digits after the mask (a valid shape for a last four).
        Outcome rules = OwnLabelRule.decide(OwnLabelRule.evidence(EntityType.SSN,
                com.securedoc.platform.application.detection.ownlabel.ValueShape.VALID, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + 4), false));
        assertTrue(rules.covers(), "the rule reader's labelled last four: covered under \"SSN\"");
        assertEquals("SSN", rules.labelWords());
        // The vision model's box on the same value: the labelled last four too.
        List<Candidate> found = vision(page, Kind.SSN, BoundingBox.of(0.2139, 0.1901, 0.0732, 0.0114), true);
        assertEquals(1, found.size());
        assertNull(found.get(0).placement().reason());
    }

    @Test
    void wordsOnOneRowWhoseBoxesOverlapAreNoStack() {
        // LV-268: OCR stretched "Passport" over "No." on the same row; both stay on the row and "Passport No." labels it.
        StringBuilder text = new StringBuilder("Passport No. A72556121");
        List<TextSpan> spans = List.of(new TextSpan(0, 8, 0.10, 0.30, 0.09, 0.012, 0.95),
                new TextSpan(9, 12, 0.16, 0.301, 0.03, 0.012, 0.95), new TextSpan(13, 22, 0.20, 0.30, 0.08, 0.012, 0.95));
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        Outcome passport = OwnLabelRule.evaluate(EntityType.PASSPORT_NUMBER, PageWords.fromPageText(page),
                ValuePlace.ofText(13, 22), TODAY);
        assertTrue(passport.covers());
        assertTrue(passport.labelWords().startsWith("Passport No"), passport.labelWords());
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
