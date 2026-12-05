package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingPlacement.How;
import com.securedoc.platform.domain.finding.FindingPlacement.Method;
import com.securedoc.platform.domain.finding.FindingPlacement.Reader;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0184: the vision model also reads each item's characters and label words; an item the page's words leave to a
 * person for want of a label or for unsure characters is covered when its own label words and characters give its own
 * label and a valid shape (E1, the same own-label rule as text), and never otherwise. Made-up values.
 */
class Task0184VisionOwnWordsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v3", "d".repeat(64));
    private static final AiModel TEXT_MODEL = new AiModel("text:1", "text-1", "e".repeat(64));
    private static final BoundingBox DATE_BOX = BoundingBox.of(0.375, 0.192, 0.09, 0.022);

    /** An ID card as OCR read it: the title, the date; the field code "3 DOB" beside it not read. */
    private static PageText card(String date) {
        return new Page().row(0.118, "STATE", 0.212, "OF", 0.294, "FL", 0.333, "DRIVER", 0.380, "LICENSE", 0.472)
                .row(0.197, date, 0.380).build();
    }

    @Test
    void withNoWordsFromTheModelTheItemIsDecidedAsBefore() {
        List<Candidate> dob = vision(card("04/05/1961"), item(Kind.DATE_OF_BIRTH, DATE_BOX, null, null), all());
        assertEquals(1, dob.size());
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, dob.get(0).placement().reason());
    }

    @Test
    void itsOwnLabelAndTheSameCharactersCoverIt() {
        List<Candidate> dob = vision(card("04/05/1961"), item(Kind.DATE_OF_BIRTH, DATE_BOX, "04/05/1961", "3 DOB"), all());
        assertEquals(1, dob.size());
        assertNull(dob.get(0).placement().reason(), "covered");
        assertEquals("DOB", dob.get(0).placement().labelWords());
    }

    @Test
    void anItemThePagesWordsAlreadyCoverStaysCoveredByThem() {
        // The page's own "DOB" covers it; the model's words change nothing (found by the live replay: a covered item
        // with words made the lift check fail on its empty reason).
        PageText page = new Page().row(0.197, "DOB", 0.330, "04/05/1961", 0.380).build();
        List<Candidate> dob = vision(page, item(Kind.DATE_OF_BIRTH, DATE_BOX, "04/05/1961", "Date of birth"), all());
        assertEquals(1, dob.size());
        assertNull(dob.get(0).placement().reason(), "covered");
        assertEquals("DOB", dob.get(0).placement().labelWords());
    }

    @Test
    void aLabelTheRulesDoNotKnowLeavesItToAPerson() {
        List<Candidate> dob = vision(card("04/05/1961"), item(Kind.DATE_OF_BIRTH, DATE_BOX, "04/05/1961", "Dt 8"), all());
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, dob.get(0).placement().reason());
    }

    @Test
    void theLabelOfSomethingElseNeverCoversIt() {
        // "4a ISS" is an issue date's code: a rule-out (0174), so the model's reading can't make it a date of birth.
        // Task 0194 follow-up (design chat 4 Dec 00:35, "(b), narrowly"): where the page shows no label and its characters
        // are the model's, the model's own rule-out label drops it (was: a person, 0184's "lift only").
        List<Candidate> iss = vision(card("04/05/1961"), item(Kind.DATE_OF_BIRTH, DATE_BOX, "04/05/1961", "4a ISS"), all());
        assertTrue(iss.isEmpty(), "dropped: the model's rule-out label, the page's own characters");
    }

    @Test
    void charactersThatDisagreeWithThePagesLeaveItToAPerson() {
        List<Candidate> dob = vision(card("04/05/1961"), item(Kind.DATE_OF_BIRTH, DATE_BOX, "04/06/1961", "DOB"), all());
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, dob.get(0).placement().reason());
    }

    @Test
    void whereOcrReadNothingTheModelsOwnLabelAndShapeDecide() {
        // A handwritten date OCR did not read: today a person (unsure characters); with "Date of birth" and a valid date
        // read by the model, covered. With an invalid date, still a person (never dropped on the model's word).
        PageText empty = new Page().row(0.5, "Borrower", 0.1).build();
        BoundingBox box = BoundingBox.of(0.4, 0.3, 0.1, 0.02);
        assertEquals("CHARACTERS_UNSURE",
                vision(empty, item(Kind.DATE_OF_BIRTH, box, null, null), all()).get(0).placement().reason());
        assertNull(vision(empty, item(Kind.DATE_OF_BIRTH, box, "7/14/1972", "Date of birth"), all()).get(0)
                .placement().reason());
        assertEquals("CHARACTERS_UNSURE",
                vision(empty, item(Kind.DATE_OF_BIRTH, box, "7/14/2972", "Date of birth"), all()).get(0)
                        .placement().reason());
    }

    @Test
    void anSsnLabelAndAValidSsnCoverAnSsnOcrCouldNotRead() {
        PageText empty = new Page().row(0.5, "Applicant", 0.1).build();
        BoundingBox box = BoundingBox.of(0.4, 0.3, 0.12, 0.02);
        assertNull(vision(empty, item(Kind.SSN, box, "412-55-7531", "Soc. Sec. #"), all()).get(0).placement().reason());
        // Characters with no SSN shape (eight digits) stay with a person: never covered, never dropped on the model's word.
        assertEquals("CHARACTERS_UNSURE",
                vision(empty, item(Kind.SSN, box, "412-55-753", "SSN"), all()).get(0).placement().reason());
    }

    @Test
    void aKindTheEntityTurnedOffIsNeverCovered() {
        PageText empty = new Page().row(0.5, "Applicant", 0.1).build();
        BoundingBox box = BoundingBox.of(0.4, 0.3, 0.1, 0.02);
        TenantRedactionPolicy noDob = policy(EnumSet.of(EntityType.SSN));
        assertTrue(vision(empty, item(Kind.DATE_OF_BIRTH, box, "7/14/1972", "DOB"), noDob).isEmpty());
    }

    @Test
    void aLiftedVisionItemSettlesTheTextReadingsUnsureCharactersAtTheSamePlace() {
        // Plan step 4 (0179's readers agree, for vision): the text reader is unsure of a character; the vision model read
        // the same characters (they match OCR's in the box) under its own label with a valid shape. One covered finding.
        PageText page = card("04/05/1961");
        Candidate text = new Candidate(EntityType.DATE_OF_BIRTH, FindingLocation.withBounds(1, 27, 37, DATE_BOX), 0.6,
                new DetectorSource("rules+ai", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of(TEXT_MODEL)),
                FindingPlacement.forPerson(Reader.OCR, Method.PATTERN, How.READER_WORDS, "CHARACTERS_UNSURE"));
        List<Candidate> lifted = vision(page, item(Kind.DATE_OF_BIRTH, DATE_BOX, "04/05/1961", "3 DOB"), all());
        assertNull(lifted.get(0).placement().reason(), "the vision item is covered by its own words");
        List<Candidate> merged = VisionFindings.merge(List.of(text), lifted);
        assertEquals(1, merged.size());
        assertNull(merged.get(0).placement().reason(), "both readers agree: covered");
        // Without the model's words the vision item waits for a person too, and so does the finding.
        List<Candidate> bare = vision(page, item(Kind.DATE_OF_BIRTH, DATE_BOX, null, null), all());
        assertEquals("CHARACTERS_UNSURE", VisionFindings.merge(List.of(text), bare).get(0).placement().reason());
    }

    @Test
    void sameCharactersIgnoresSeparatorsAndTheUsualMisreads() {
        assertTrue(VisionFindings.sameCharacters("DJ663496O", "DJ6634960"));
        assertTrue(VisionFindings.sameCharacters("412 55 7531", "412-55-7531"));
        assertTrue(VisionFindings.sameCharacters("l23", "123"));
        assertFalse(VisionFindings.sameCharacters("412-55-7531", "412-55-7532"));
        assertFalse(VisionFindings.sameCharacters("", ""));
    }

    @Test
    void theVisionJobsFileKeepsTheWordsAndReadsAnOlderFileWithout() throws Exception {
        VisionPageResult result = VisionPageResult.read(2, VISION, List.of(
                item(Kind.SSN, DATE_BOX, "412-55-7531", "SSN"), item(Kind.SIGNATURE, DATE_BOX, null, null)), false);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        VisionFindings.write(new DataOutputStream(bytes), result);
        assertEquals(result, VisionFindings.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
        // A file written before task 0184 ends after the items: read as items without words.
        byte[] older = java.util.Arrays.copyOf(bytes.toByteArray(), oldLength(result));
        VisionPageResult read = VisionFindings.read(new DataInputStream(new ByteArrayInputStream(older)));
        assertEquals(2, read.items().size());
        assertEquals(Kind.SSN, read.items().get(0).kind());
        assertNull(read.items().get(0).text());
        assertNull(read.items().get(0).labelWords());
    }

    @Test
    void theItemsTextFormHoldsNoValue() {
        String shown = item(Kind.SSN, DATE_BOX, "412-55-7531", "SSN").toString();
        assertFalse(shown.contains("7531"), shown);
        assertFalse(shown.contains("SSN\""), shown);
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    /** The length of the file as task 0183's format wrote it: everything before the words section. */
    private static int oldLength(VisionPageResult result) throws Exception {
        VisionPageResult bare = VisionPageResult.read(result.page(), result.model(), result.items().stream()
                .map(i -> new VisionPageResult.Item(i.kind(), i.box(), i.checkLine())).toList(), result.incomplete());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        VisionFindings.write(new DataOutputStream(bytes), bare);
        // The bare result's words section: the marker and an empty text and label per item.
        return bytes.size() - 4 - bare.items().size() * 2 * 4;
    }

    /** Task 0190 (v6d-06): a printed form's row, "Date of Birth" and the date as OCR read it. */
    private static PageText form(String date) {
        return new Page().row(0.197, "Date", 0.240, "of", 0.272, "Birth", 0.292, date, 0.380).build();
    }

    /**
     * Task 0190 (v6d-06, owner benchmark): OCR read the printed date under "Date of Birth" as "|owo7/1970" (a letter
     * where a digit is), so the page's words hold no valid date (SHAPE_NOT_VALID) and the date went to a person. The
     * vision model read the same date clearly with the same label: covered. Made-up values.
     */
    @Test
    void task0190AnOcrMisreadUnderItsOwnLabelIsCoveredByTheModelsClearReading() {
        List<Candidate> dob = vision(form("|owo7/1970"), item(Kind.DATE_OF_BIRTH, DATE_BOX, "08/07/1970", "Date of Birth"), all());
        assertEquals(1, dob.size());
        assertNull(dob.get(0).placement().reason(), "covered: " + dob.get(0).placement().reason());
        assertEquals("SHAPE_NOT_VALID", vision(form("|owo7/1970"), item(Kind.DATE_OF_BIRTH, DATE_BOX, null, null), all())
                .get(0).placement().reason(), "without the model's words: a person, as before");
    }

    /** Task 0190: never on a page digit that disagrees, two misread places, or another length: a person, as before. */
    @Test
    void task0190AMisreadIsOneLetterWhereTheModelReadADigitAndNothingElse() {
        for (String page : List.of("08/37/1970", "|owo7/197x", "|owo7/19701", "|owo7/970")) {
            assertEquals("SHAPE_NOT_VALID", vision(form(page),
                    item(Kind.DATE_OF_BIRTH, DATE_BOX, "08/07/1970", "Date of Birth"), all()).get(0).placement().reason(), page);
        }
        // The model's own words must still give its own label and a valid shape.
        assertEquals("SHAPE_NOT_VALID", vision(form("|owo7/1970"),
                item(Kind.DATE_OF_BIRTH, DATE_BOX, "08/07/1970", "Issued"), all()).get(0).placement().reason());
        assertEquals("SHAPE_NOT_VALID", vision(form("|owo7/1970"),
                item(Kind.DATE_OF_BIRTH, DATE_BOX, "08/37/1970", "Date of Birth"), all()).get(0).placement().reason());
    }

    /**
     * Task 0190 (v6d-09 `-03`, design chat 17:22): the handwritten owner number under "Owner no. (if known):" was a card
     * to a person. An owner number is the label of something else (E2): the proposal is dropped; and the model's own
     * reading never lifts a value that does not fit a card (length, Luhn, issuer) into one. Made-up values.
     */
    @Test
    void task0190AnOwnerNumberIsNeverACard() {
        BoundingBox box = BoundingBox.of(0.4, 0.192, 0.12, 0.022);
        PageText row = new Page().row(0.197, "Owner", 0.200, "no.", 0.250, "(if", 0.280, "known):", 0.310,
                "41135945650", 0.400).build();
        TenantRedactionPolicy cards = policy(EnumSet.of(EntityType.CREDIT_CARD_NUMBER, EntityType.SSN));
        assertTrue(vision(row, item(Kind.CREDIT_CARD_NUMBER, box, null, null), cards).isEmpty(), "dropped: owner number");
        assertTrue(vision(row, item(Kind.CREDIT_CARD_NUMBER, box, "41135945650", "Owner no."), cards).isEmpty(),
                "the model's own words change nothing");
        // Where OCR read nothing, an 11-digit reading under "Card Number" is no card: a person, never covered.
        PageText empty = new Page().row(0.5, "Applicant", 0.1).build();
        assertEquals("CHARACTERS_UNSURE", vision(empty, item(Kind.CREDIT_CARD_NUMBER, box, "41135945650", "Card Number"),
                cards).get(0).placement().reason());
        assertEquals("CHARACTERS_UNSURE", vision(empty, item(Kind.CREDIT_CARD_NUMBER, box, "4111 1111 1111 1112", "Card Number"),
                cards).get(0).placement().reason(), "16 digits failing Luhn: never lifted");
        assertNull(vision(empty, item(Kind.CREDIT_CARD_NUMBER, box, "4111 1111 1111 1111", "Card Number"), cards).get(0)
                .placement().reason(), "a card that fits, under its own label: covered");
    }

    /**
     * Task 0190 item 2 (v6d-16 {@code -01}, on 0188): an ITIN with ITIN off is never covered as a licence, also
     * through 0184's lift, where the model's own characters and label words would otherwise cover it.
     */
    @Test
    void task0190AnItinWithItinOffIsNeverALicenceThroughTheLift() {
        BoundingBox box = BoundingBox.of(0.4, 0.192, 0.12, 0.022);
        TenantRedactionPolicy licences = policy(EnumSet.of(EntityType.DRIVERS_LICENSE_NUMBER, EntityType.SSN));
        PageText row = new Page().row(0.197, "Driver", 0.200, "Lic.", 0.260, "No.", 0.310, "989-94-3506", 0.400).build();
        assertTrue(vision(row, item(Kind.GOVERNMENT_ID, box, "989-94-3506", "Driver Lic. No."), licences).isEmpty(),
                "OCR and the model agree on a 9xx value: an ITIN, off");
        PageText empty = new Page().row(0.5, "Applicant", 0.1).build();
        assertTrue(vision(empty, item(Kind.GOVERNMENT_ID, box, "989-94-3506", "Driver Lic. No."), licences).isEmpty(),
                "only the model's own words: still an ITIN, never lifted as a licence");
        PageText licence = new Page().row(0.197, "Driver", 0.200, "Lic.", 0.260, "No.", 0.310, "W1258187", 0.400).build();
        assertEquals(1, vision(licence, item(Kind.GOVERNMENT_ID, box, "W1258187", "Driver Lic. No."), licences).size(),
                "the control: a licence in the same place is found");
    }

    private static VisionPageResult.Item item(Kind kind, BoundingBox box, String text, String label) {
        return new VisionPageResult.Item(kind, box, false, text, label);
    }

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item, TenantRedactionPolicy policy) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy, page, false, TODAY);
    }

    private static TenantRedactionPolicy all() {
        return policy(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.BANK_ACCOUNT_NUMBER));
    }

    private static TenantRedactionPolicy policy(Set<EntityType> kinds) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.copyOf(kinds), 0.8, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
    }

    /** A read page built row by row: word, left, word, left, … at the row's top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                double width = i + 3 < wordsAndLefts.length
                        ? Math.min(0.0075 * word.length(), (Double) wordsAndLefts[i + 3] - left - 0.004)
                        : 0.0075 * word.length();
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
