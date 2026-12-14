package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0195: the vision Review causes of the final benchmark. The lift compares the model's characters with the value
 * read in the box (C1); a box beside the value the model read is decided at the value (C2); a box both readers say
 * holds no number is no number kind (C3). Never a leak guard loosened. Made-up values.
 */
class Task0195VisionPlacesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v4", "d".repeat(64));
    private static final double UNSURE = 0.30;

    // ------------------------------------------------------------------------------------------------ C1: the lift

    @Test
    void c1ALabelInsideTheBoxNoLongerStopsTheLift() {
        // real-13: OCR read "DL" and the number inside the model's box, the number unsurely.
        PageText page = new Page().word("DL", 0.380, 0.200, 0.9).word("7084-55-0283", 0.400, 0.200, UNSURE).build();
        BoundingBox box = BoundingBox.of(0.375, 0.195, 0.12, 0.022);
        Candidate licence = one(page, item(Kind.GOVERNMENT_ID, box, "7084-55-0283", "DL"));
        assertNull(licence.placement().reason(), "covered: its own label, and the same characters as the box's value");
        Candidate other = one(page, item(Kind.GOVERNMENT_ID, box, "7084-55-0284", "DL"));
        assertNotNull(other.placement().reason(), "one digit differs: a person, as before");
    }

    @Test
    void c1ASlopingRowIsReadLeftToRight() {
        // v6b-19: a W-2's SSN, the row rising to the right; the box holds the label and the number in two pieces.
        PageText page = new Page().word("Employee's", 0.090, 0.1640, 0.9).word("social", 0.170, 0.1620, 0.9)
                .word("security", 0.215, 0.1600, 0.9).word("number", 0.275, 0.1580, 0.9)
                .word("789-", 0.400, 0.1560, UNSURE).word("78-2563", 0.432, 0.1500, UNSURE).build();
        BoundingBox box = BoundingBox.of(0.088, 0.145, 0.42, 0.034);
        Candidate ssn = one(page, item(Kind.SSN, box, "789-78-2563", "Employee's social security number"));
        assertNull(ssn.placement().reason(), "covered: the value words, in reading order, are the model's characters");
    }

    @Test
    void c1TheSameCharactersBesideAStrayMarkAreAMisreadToo() {
        // real-05: OCR read the date with a mark glued to it; the shape is not valid, the characters are the model's.
        PageText page = new Page().word("DOB", 0.380, 0.200, 0.9).word("05/07/1973�", 0.420, 0.200, 0.9).build();
        BoundingBox box = BoundingBox.of(0.418, 0.195, 0.09, 0.022);
        Candidate dob = one(page, item(Kind.DATE_OF_BIRTH, box, "05/07/1973", "DOB"));
        assertNull(dob.placement().reason(), "covered");
        PageText other = new Page().word("DOB", 0.380, 0.200, 0.9).word("05/07/1978�", 0.420, 0.200, 0.9).build();
        assertNotNull(one(other, item(Kind.DATE_OF_BIRTH, box, "05/07/1973", "DOB")).placement().reason(),
                "another digit: never lifted");
    }

    // ------------------------------------------------------------------------------------- C2: a box beside its value

    @Test
    void c2ABoxBesideTheLastFourIsDecidedAtThem() {
        // v6d-23 / v6d-26: the box on "number ending in", the digits right of it.
        PageText page = sentence();
        BoundingBox box = BoundingBox.of(0.300, 0.195, 0.13, 0.022);
        Candidate ssn = one(page, item(Kind.SSN, box, "ending in 5130", "Social Security number"));
        BoundingBox placed = ssn.location().boundingBox();
        assertTrue(placed.left() > 0.43 && placed.left() < 0.45, "moved onto the digits: " + placed.left());
        assertTrue(ssn.placement().reason() == null || !"BOX_WORDS_NOT_KIND".equals(ssn.placement().reason()),
                "decided by the page's words at the digits");
    }

    @Test
    void c2AWrittenOutDateBesideItsBoxIsDecidedAtTheDate() {
        // v6b-26: the box on "C. Thibodeaux, born", the date after it.
        PageText page = new Page().word("Agnes", 0.080, 0.160, 0.9).word("C.", 0.120, 0.160, 0.9)
                .word("Thibodeaux,", 0.140, 0.160, 0.9).word("born", 0.230, 0.160, 0.9)
                .word("November", 0.265, 0.160, 0.9).word("25,", 0.330, 0.160, 0.9).word("1953", 0.355, 0.160, 0.9)
                .build();
        BoundingBox box = BoundingBox.of(0.115, 0.155, 0.148, 0.024);
        Candidate dob = one(page, item(Kind.DATE_OF_BIRTH, box, "November 25, 1953", "born"));
        assertTrue(dob.location().boundingBox().left() > 0.26, "moved onto the date");
        assertNull(dob.placement().reason(), "its own label \"born\" left of a valid date: covered");
    }

    @Test
    void c2NeverMovedWhenTheRowHoldsTheCharactersTwiceOrTheBoxHoldsThem() {
        PageText twice = new Page().word("number", 0.300, 0.200, 0.9).word("5130", 0.370, 0.200, 0.9)
                .word("5130", 0.405, 0.200, 0.9).build();
        BoundingBox box = BoundingBox.of(0.300, 0.195, 0.07, 0.022);
        assertNull(VisionFindings.placedByOwnCharacters(item(Kind.SSN, box, "5130", "SSN"), box, twice),
                "two places: none chosen");
        BoundingBox onIt = BoundingBox.of(0.368, 0.195, 0.034, 0.022);
        assertNull(VisionFindings.placedByOwnCharacters(item(Kind.SSN, onIt, "5130", "SSN"), onIt, twice),
                "already on the value");
        BoundingBox far = BoundingBox.of(0.100, 0.195, 0.03, 0.022);
        assertNull(VisionFindings.placedByOwnCharacters(item(Kind.SSN, far, "ending in 5130", "SSN"), far, sentence()),
                "more than one box width away: not moved");
        BoundingBox below = BoundingBox.of(0.300, 0.300, 0.13, 0.022);
        assertNull(VisionFindings.placedByOwnCharacters(item(Kind.SSN, below, "ending in 5130", "SSN"), below,
                sentence()), "another row: not moved");
    }

    // ------------------------------------------------------------------------------- C3: no number on either reading

    @Test
    void c3ANameBothReadersReadAsLettersIsNoLicence() {
        // real-21: an ID card's NAME row proposed as a licence number.
        PageText page = new Page().word("NAME", 0.400, 0.220, 0.9).word("HALVORSEN,", 0.440, 0.220, 0.9)
                .word("CHARLES", 0.540, 0.220, 0.9).build();
        BoundingBox box = BoundingBox.of(0.400, 0.215, 0.25, 0.025);
        assertTrue(vision(page, item(Kind.GOVERNMENT_ID, box, "HALVORSEN, CHARLES", "NAME")).isEmpty(), "dropped");
        assertTrue(!VisionFindings.noNumberEither(EntityType.DRIVERS_LICENSE_NUMBER, box, page, false,
                item(Kind.GOVERNMENT_ID, box, null, null)), "no characters from the model: decided as before");
        assertTrue(!VisionFindings.noNumberEither(EntityType.DATE_OF_BIRTH, box, page, false,
                item(Kind.DATE_OF_BIRTH, box, "HALVORSEN, CHARLES", "NAME")), "a date of birth can be written out");
        PageText digits = new Page().word("NAME", 0.400, 0.220, 0.9).word("D123", 0.440, 0.220, UNSURE).build();
        assertTrue(!VisionFindings.noNumberEither(EntityType.DRIVERS_LICENSE_NUMBER, box, digits, false,
                item(Kind.GOVERNMENT_ID, box, "HALVORSEN, CHARLES", "NAME")), "the page holds a digit there: not this rule");
    }

    @Test
    void c3AnIdCardsAddressRowIsNoLicenceEvenReadUnsurely() {
        // real-13 / real-05: the ADDR row proposed as a licence number, its characters read unsurely.
        PageText page = new Page().word("ADDR", 0.380, 0.250, 0.9).word("6623", 0.420, 0.250, UNSURE)
                .word("LAKEVIEW", 0.455, 0.250, UNSURE).word("BLVD", 0.525, 0.250, UNSURE)
                .word("INDIANAPOLIS,", 0.420, 0.268, UNSURE).word("IN", 0.520, 0.268, 0.9)
                .word("46270", 0.540, 0.268, UNSURE).build();
        BoundingBox box = BoundingBox.of(0.379, 0.245, 0.272, 0.054);
        assertTrue(vision(page, item(Kind.GOVERNMENT_ID, box, "6623 LAKEVIEW BLVD INDIANAPOLIS, IN 46270", "ADDR"))
                .isEmpty(), "a value under the label of something else: dropped");
        assertTrue(!VisionFindings.otherLabelEither(EntityType.DRIVERS_LICENSE_NUMBER, box, page, false, TODAY,
                OwnLabelRule.LastFour.OFF, item(Kind.GOVERNMENT_ID, box, "6623 LAKEVIEW BLVD", "DL")),
                "the model names another label than the page: decided as before");
        PageText ssn = new Page().word("ADDR", 0.380, 0.250, 0.9).word("412-56-7890", 0.420, 0.250, UNSURE).build();
        assertTrue(!VisionFindings.otherLabelEither(EntityType.SSN, box, ssn, false, TODAY, OwnLabelRule.LastFour.OFF,
                item(Kind.SSN, box, "412-56-7890", "ADDR")), "a valid SSN under another label is never dropped here");
        assertEquals(1, vision(ssn, item(Kind.SSN, box, "412-56-7890", "ADDR")).size(), "it stays for a person");
    }

    // ------------------------------------------------------------------------------------------------ C4: the CVV

    @Test
    void c4ACvvUnderItsOwnLabelIsCoveredAndAMisreadCellGoesToAPerson() {
        PageText page = new Page().word("Security", 0.300, 0.400, 0.9).word("Code", 0.365, 0.400, 0.9)
                .word("784", 0.400, 0.400, 0.9).build();
        BoundingBox box = BoundingBox.of(0.398, 0.395, 0.03, 0.022);
        TenantRedactionPolicy cvvOn = new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.CVV), 0.8,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        List<Candidate> found = VisionFindings.of(VisionPageResult.read(1, VISION,
                List.of(item(Kind.CVV, box, "784", "Security Code")), false), cvvOn, page, false, TODAY);
        assertEquals(1, found.size());
        assertEquals(EntityType.CVV, found.get(0).type());
        assertNull(found.get(0).placement().reason(), "its own label and a valid shape: covered");
        // v6d-09: OCR read the cell as "=": the page's words hold no value there, so a person draws it; never dropped.
        PageText misread = new Page().word("Security", 0.300, 0.400, 0.9).word("Code", 0.365, 0.400, 0.9)
                .word("=", 0.400, 0.400, 0.9).build();
        List<Candidate> unsure = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.CVV, box, "784",
                "Security Code")), false), policy(), misread, false, TODAY);
        assertEquals(1, unsure.size(), "CVV is a locked kind, always on");
        assertNotNull(unsure.get(0).placement().reason(), "a person");
    }

    // ------------------------------------------------------------------------------------------------- helpers

    /** "Social Security number ending in 5130" on one row. */
    private static PageText sentence() {
        return new Page().word("Social", 0.200, 0.200, 0.9).word("Security", 0.240, 0.200, 0.9)
                .word("number", 0.300, 0.200, 0.9).word("ending", 0.350, 0.200, 0.9).word("in", 0.400, 0.200, 0.9)
                .word("5130", 0.440, 0.200, 0.9).build();
    }

    private static Candidate one(PageText page, VisionPageResult.Item item) {
        List<Candidate> found = vision(page, item);
        assertEquals(1, found.size(), "one candidate");
        return found.get(0);
    }

    private static VisionPageResult.Item item(Kind kind, BoundingBox box, String text, String label) {
        return new VisionPageResult.Item(kind, box, false, text, label);
    }

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy(), page, false, TODAY);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.DRIVERS_LICENSE_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }

    /** A read page built word by word: text, left, top, confidence. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, 0.0075 * word.length(), 0.012, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
