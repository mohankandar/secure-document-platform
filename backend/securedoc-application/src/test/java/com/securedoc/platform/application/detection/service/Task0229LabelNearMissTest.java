package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0229 (design chat 5 Dec 19:04, the owner's v6e-16 leak): a fax read the caption "Date of Birth" over a date as
 * "Dare of Hirth", and the date was dropped under "VIN", the caption below it. (a) A valid value whose own label's place
 * holds a near miss of its kind's own label goes to a person, never dropped; a real label of something else still drops
 * it. (b) The vision model's own label words, the kind's own label, over the page's label of something else: a person
 * (TWO_LABELS_CLAIM). Word places from the 0229 replay of v6e-16 page 1; made-up values.
 */
class Task0229LabelNearMissTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    private static final String DOB = "04/17/1986";

    private record W(String text, double left, double top, double width, double height) {
    }

    /** v6e-16 p1's two columns: the caption over the date as {@code caption}, "VIN" under it. */
    private static PageText contract(String... caption) {
        List<W> words = new ArrayList<>(List.of(
                new W("Buyer", 0.0952, 0.1992, 0.0267, 0.0070),
                new W("Driver's", 0.5529, 0.1992, 0.0353, 0.0054),
                new W("Lic.", 0.5914, 0.1992, 0.0139, 0.0058),
                new W("#", 0.6091, 0.2000, 0.0048, 0.0045),
                new W("Ann", 0.0957, 0.2182, 0.0262, 0.0091),
                new W("Example", 0.1267, 0.2182, 0.0400, 0.0074),
                new W("WX123456Z", 0.5529, 0.2182, 0.0561, 0.0074),
                new W("Address", 0.0952, 0.2376, 0.0358, 0.0062)));
        double left = 0.5529;
        for (String word : caption) {
            double width = 0.0046 * word.length();
            words.add(new W(word, left, 0.2376, width, 0.0058));
            left += width + 0.0030;
        }
        words.addAll(List.of(
                new W("4410", 0.0952, 0.2570, 0.0235, 0.0066),
                new W("Example", 0.1230, 0.2570, 0.0476, 0.0083),
                new W("Ave,", 0.1754, 0.2570, 0.0203, 0.0079),
                new W("Boise,", 0.2005, 0.2570, 0.0289, 0.0074),
                new W("ID-83702", 0.2342, 0.2570, 0.0444, 0.0070),
                new W(DOB, 0.5524, 0.2562, 0.0604, 0.0087),
                new W("Vehicle", 0.0952, 0.2764, 0.0326, 0.0054),
                new W("VIN", 0.5524, 0.2764, 0.0160, 0.0054)));
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (W w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    private static final PageText MISREAD = contract("Dare", "of", "Hirth", "(mm/dd/yyyy)");
    /** The model's box on the date. */
    private static final BoundingBox BOX = BoundingBox.of(0.5520, 0.2555, 0.0612, 0.0100);

    private static ValuePlace at(PageText page) {
        int start = page.text().indexOf(DOB);
        return ValuePlace.ofText(start, start + DOB.length());
    }

    private static Outcome proposal(PageText page) {
        return OwnLabelRule.evaluateProposal(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page), at(page), TODAY);
    }

    private static Outcome rules(PageText page) {
        return OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page), at(page), TODAY);
    }

    // ------------------------------------------------------------------------------------------------ (a) near miss

    @Test
    void v6e16TheDateUnderAMisreadDateOfBirthGoesToAPersonNotDropped() {
        Outcome outcome = proposal(MISREAD);
        assertTrue(outcome.forAPerson(), "never dropped: " + outcome);
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, outcome.reason());
        assertEquals("Dare of Hirth", outcome.labelWords(), "the words as read, for the person");
        Outcome rule = rules(MISREAD);
        assertTrue(rule.forAPerson(), "the rules (detection and the final check) too: " + rule);
    }

    @Test
    void theSameDateUnderARealLabelOfSomethingElseIsStillDropped() {
        // The red side of the rule: a caption that is no misreading of the kind's own label.
        for (String[] caption : List.of(new String[] {"Contract", "Date"}, new String[] {"Date", "of", "Hire"},
                new String[] {"Date", "of", "Death"}, new String[] {"Delivery", "date"})) {
            PageText page = contract(caption);
            assertTrue(proposal(page).dropped(), String.join(" ", caption) + ": " + proposal(page));
            assertTrue(rules(page).dropped(), String.join(" ", caption) + ": " + rules(page));
        }
    }

    @Test
    void withNoNearMissTheOldDropStands() {
        // As the owner's run had it before 0229, with the caption read as nothing like a label.
        assertTrue(proposal(contract("Xqzv", "wp", "Ttrrk")).dropped());
    }

    @Test
    void theRealLabelIsStillCoveredWithNoPerson() {
        Outcome outcome = proposal(contract("Date", "of", "Birth", "(mm/dd/yyyy)"));
        assertTrue(outcome.covers(), String.valueOf(outcome));
    }

    @Test
    void nearMissesAreOneEditForShortWordsAndShortLabelsAreNeverGuessed() {
        assertEquals("Dote of Birth", nearMiss(contract("Dote", "of", "Birth")));
        assertEquals("Date of Hirth", nearMiss(contract("Date", "of", "Hirth")), "\"Date\" alone labels something else");
        assertNull(nearMiss(contract("Date", "of", "Birht")), "a swapped pair is two edits in a five-letter word");
        assertNull(nearMiss(contract("Dare", "of", "Hirht")), "two edits in a five-letter word: not near");
        assertNull(nearMiss(contract("Job")), "\"dob\" is never guessed from a three-letter word");
        assertNull(nearMiss(contract("Bom")), "nor \"born\" from \"Bom\"");
        assertEquals("Birthdaj", nearMiss(contract("Birthdaj")), "a one-word label of six letters or more");
        assertNull(nearMiss(contract("Date", "of", "Birth")), "the label as printed is no near miss: the rule decides it");
    }

    @Test
    void aCaptionAboveDoesNotLabelAValueLabelledOnItsOwnRow() {
        // OptInPatternDetectorTest's ordinary business text: "accounts;" above, "Loan number" before the value.
        String text = "Customer since 2019; 3 accounts; 120 days\nScore 721. Loan number 7700123456. Policy number 88120034.";
        for (String value : List.of("7700123456", "88120034")) {
            int at = text.indexOf(value);
            ValuePlace place = ValuePlace.ofText(at, at + value.length());
            assertNull(OwnLabelRule.nearMissOwnLabel(EntityType.BANK_ACCOUNT_NUMBER, PageWords.fromText(text), place),
                    value);
        }
    }

    @Test
    void aLabelWordInsideALongerLabelOfSomethingElseIsNoNearMiss() {
        // "Account Owner" (a rule-out) holds "account", an account's own label: no near miss, still dropped.
        String text = "Account Owner\n8765550123";
        int at = text.indexOf("8765550123");
        ValuePlace place = ValuePlace.ofText(at, at + 10);
        assertNull(OwnLabelRule.nearMissOwnLabel(EntityType.BANK_ACCOUNT_NUMBER, PageWords.fromText(text), place));
        assertNull(OwnLabelRule.nearMissOwnLabel(EntityType.BANK_ACCOUNT_NUMBER,
                PageWords.fromText("Accoumt Owner\n8765550123"), place), "nor its misreading");
    }

    private static String nearMiss(PageText page) {
        return OwnLabelRule.nearMissOwnLabel(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page), at(page));
    }

    @Test
    void theNearMissBeforeTheValueOnItsRowCountsToo() {
        PageText page = new PageText(1, 612, 792, "Dare of Hirth: " + DOB + " Ref", List.of(
                new TextSpan(0, 4, 0.10, 0.30, 0.020, 0.010, 0.9), new TextSpan(5, 7, 0.123, 0.30, 0.010, 0.010, 0.9),
                new TextSpan(8, 14, 0.136, 0.30, 0.028, 0.010, 0.9), new TextSpan(15, 25, 0.170, 0.30, 0.060, 0.010, 0.9),
                new TextSpan(26, 29, 0.24, 0.30, 0.015, 0.010, 0.9)), ExtractionSource.OCR, 0.85);
        assertEquals("Dare of Hirth:", nearMiss(page));
    }

    // ------------------------------------------------------------------------- (b) the model's own label, detection

    private static VisionPageResult.Item item(String labelWords) {
        return new VisionPageResult.Item(Kind.DATE_OF_BIRTH, BOX, false, DOB, labelWords);
    }

    @Test
    void theModelsOwnLabelOverThePagesOtherLabelGoesToAPerson() {
        // A caption OCR read as nothing like a label: (a) can't help; the model read "Date of Birth".
        PageText page = contract("Xqzv", "wp", "Ttrrk");
        VisionFindings.Decision d = VisionFindings.decide(EntityType.DATE_OF_BIRTH, BOX, page, false, TODAY,
                OwnLabelRule.LastFour.OFF, item("Date of Birth (mm/dd/yyyy)"));
        assertNotNull(d, "never dropped");
        assertEquals(ReasonCode.TWO_LABELS_CLAIM.name(), d.reason());
        assertEquals("VIN", d.labelWords(), "the page's label, beside the model's kind");
    }

    @Test
    void withoutTheModelsOwnLabelThePagesOtherLabelStillDropsIt() {
        PageText page = contract("Xqzv", "wp", "Ttrrk");
        assertNull(VisionFindings.decide(EntityType.DATE_OF_BIRTH, BOX, page, false, TODAY, OwnLabelRule.LastFour.OFF,
                item(null)));
        assertNull(VisionFindings.decide(EntityType.DATE_OF_BIRTH, BOX, page, false, TODAY, OwnLabelRule.LastFour.OFF,
                item("Contract Date")), "the model's label of something else");
    }

    @Test
    void theModelsLabelOverOtherCharactersIsNotEnough() {
        PageText page = contract("Xqzv", "wp", "Ttrrk");
        VisionPageResult.Item other = new VisionPageResult.Item(Kind.DATE_OF_BIRTH, BOX, false, "09/30/1971",
                "Date of Birth");
        assertNull(VisionFindings.decide(EntityType.DATE_OF_BIRTH, BOX, page, false, TODAY, OwnLabelRule.LastFour.OFF,
                other), "the page's characters in the box are another value");
    }

    @Test
    void v6e16TheVisionItemIsNoLongerDropped() {
        VisionFindings.Decision d = VisionFindings.decide(EntityType.DATE_OF_BIRTH, BOX, MISREAD, false, TODAY,
                OwnLabelRule.LastFour.OFF, item("Date of Birth (mm/dd/yyyy)"));
        assertNotNull(d, "covered or a person, never dropped");
    }

    // ---------------------------------------------------------------------------- (b) the model's own label, final check

    @Test
    void inTheFinalCheckTheModelsOwnLabelOverAnotherLabelIsHeld() {
        PageText page = contract("Xqzv", "wp", "Ttrrk");
        VisionFindings.Decision d = VisionFindings.decideModelBox(EntityType.DATE_OF_BIRTH, BOX, page, false, TODAY,
                false, item("Date of Birth"));
        assertNotNull(d, "a value left readable: held");
        assertEquals(ReasonCode.TWO_LABELS_CLAIM.name(), d.reason());
        assertNull(VisionFindings.decideModelBox(EntityType.DATE_OF_BIRTH, BOX, page, false, TODAY, false, item(null)),
                "without the model's label: no hit, as before");
    }
}
