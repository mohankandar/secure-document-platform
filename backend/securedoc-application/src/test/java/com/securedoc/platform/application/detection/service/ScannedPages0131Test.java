package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0131: scanned pages. The word places are those Tesseract gave for the owner's v3 test set (synthetic values):
 * a card's label column read as "pop", lost entirely, or split; a co-purchaser's SSN split across two columns.
 */
class ScannedPages0131Test {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v2", "d".repeat(64));
    private static final Set<EntityType> BOTH = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH);

    // --------------------------------------------------------------------------- item 3: a value bound to its label

    @Test
    void aCardsDateOfBirthIsBoundToItsLabelWithNoSeparatorAndWhenOcrReadsTheLabelAsPop() {
        for (String label : List.of("DOB", "pop", "‘pop", "D.O.B.")) {
            PageText page = new Page(1).row(0.195, "STATE", 0.195, "OF", 0.277, "VA", 0.314, "DRIVER", 0.366,
                            "LICENSE", 0.459)
                    .row(0.200, label, 0.386, "—-", 0.429, "12/05/1978", 0.452)
                    .row(0.226, "NAME", 0.387, "MARCHETTI,", 0.452).build();
            List<DetectedEntity> bound = OcrLabelBinding.find(page, BOTH, TODAY);
            assertEquals(1, bound.size(), label);
            assertEquals("DATE_OF_BIRTH", bound.get(0).entityType());
            assertEquals("12/05/1978", valueOf(page, bound.get(0)), label);
            assertEquals(OcrLabelBinding.LABEL_BOUND_CONFIDENCE, bound.get(0).confidence(), 1e-9);
        }
    }

    @Test
    void aTableRowBindsItsValuesThoughOcrPutOtherWordsBetweenThePiecesOfOne() {
        // "Social Security No. | _535- Sarah. 9289 78-1205": the address column was read into the row.
        Page p = new Page(1);
        p.row(0.316, "Social", 0.129, "Security", 0.179, "No.", 0.234, "|", 0.262, "_535-", 0.266);
        p.row(0.340, "Sarah.", 0.270, "9289", 0.320);
        p.row(0.323, "78-1205", 0.304);
        p.row(0.304, "Date", 0.530, "of", 0.563, "Birth", 0.579, "a", 0.612, "|", 0.622, "_", 0.628, "08/22/1953", 0.636);
        PageText page = p.build();
        List<DetectedEntity> bound = OcrLabelBinding.find(page, BOTH, TODAY);
        List<String> ssnPieces = bound.stream().filter(e -> e.entityType().equals("SSN")).map(e -> valueOf(page, e))
                .toList();
        assertEquals(List.of("535-", "78-1205"), ssnPieces, "both pieces of the one value, never the words between");
        assertEquals(List.of("08/22/1953"), bound.stream().filter(e -> e.entityType().equals("DATE_OF_BIRTH"))
                .map(e -> valueOf(page, e)).toList(), "noise between label and value is skipped");
    }

    @Test
    void aStrayMarkBeforeTheValueIsNotPartOfIt() {
        PageText page = new Page(1).row(0.252, "Social", 0.133, "Security", 0.179, "No.", 0.235, "7]", 0.262,
                "735-99-1014", 0.277).build();
        List<DetectedEntity> bound = OcrLabelBinding.find(page, BOTH, TODAY);
        assertEquals(List.of("735-99-1014"), bound.stream().map(e -> valueOf(page, e)).toList());
    }

    @Test
    void onAnIdCardADateWithNoLabelIsNoDateOfBirth() {
        // 610076137036: OCR lost "DL", "DOB" and "EXP". Task 0162 (owner D5): the ID-card layout no longer decides a
        // date of birth (task 0131 took the one plausible date); with no label read, no finding (the card's field code,
        // "3 DOB", is its label when OCR reads it).
        Page card = new Page(1).row(0.118, "STATE", 0.212, "OF", 0.294, "FL", 0.333, "DRIVER", 0.380, "LICENSE", 0.472)
                .row(0.170, "V661-160-28-721-3", 0.465).row(0.197, "11/17/1990", 0.459)
                .row(0.222, "HALVORSEN,", 0.464).row(0.380, "11/17/2031", 0.459);
        PageText page = card.build();
        assertTrue(OcrLabelBinding.find(page, BOTH, TODAY).isEmpty());

        // An issue date with its label is not the date of birth.
        PageText issued = new Page(1).row(0.1, "DRIVER", 0.1, "LICENSE", 0.2).row(0.2, "ISS", 0.1, "03/11/2001", 0.2)
                .build();
        assertTrue(OcrLabelBinding.find(issued, BOTH, TODAY).isEmpty());
        // Two possible birth dates and no label: the layout does not decide.
        PageText two = new Page(1).row(0.1, "DRIVER", 0.1, "LICENSE", 0.2).row(0.2, "03/11/1960", 0.2)
                .row(0.3, "04/12/1970", 0.2).build();
        assertTrue(OcrLabelBinding.find(two, BOTH, TODAY).isEmpty());
        // Not an ID card: a bare date is no date of birth.
        PageText letter = new Page(1).row(0.2, "11/17/1990", 0.2).build();
        assertTrue(OcrLabelBinding.find(letter, BOTH, TODAY).isEmpty());
    }

    @Test
    void a9xxValueIsAnItinNeverAnSsnOnTheVisionPath() {
        // Task 0188 (owner 3 Dec 15:25, replaces 0138): an ITIN (area 9xx) is never an SSN, not even a damaged one.
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.SSN, "912-78-1234", TODAY));
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.SSN, "987654320", TODAY));
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.SSN, "912-00-1234", TODAY));
        assertEquals(ValueShapes.Shape.VALID, ValueShapes.of(EntityType.ITIN, "912-78-1234", TODAY));
        assertEquals(ValueShapes.Shape.VALID, ValueShapes.of(EntityType.ITIN, "987654320", TODAY));
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.ITIN, "512-78-1234", TODAY));
        assertEquals(ValueShapes.Shape.DAMAGED, ValueShapes.of(EntityType.SSN, "666-12-3456", TODAY));
        PageText page = new Page(1).row(0.2, "SSN", 0.1, "912-78-1234", 0.15).build();
        assertTrue(OcrLabelBinding.find(page, BOTH, TODAY).isEmpty(), "never an SSN, ITIN off");
        assertEquals(List.of("ITIN"), OcrLabelBinding.find(page, Set.of(EntityType.SSN, EntityType.ITIN), TODAY)
                .stream().map(e -> e.entityType()).toList(), "an SSN label over a 9xx value: its ITIN label");
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.SSN, "987-65-4320", TODAY), "not an SSN in the final check");
    }

    /** Task 0147 (D13): a vision "date of birth" over an expiry date is never one; the real one beside it still is. */
    @Test
    void anExpiryDateIsNeverADateOfBirthOnTheVisionPath() {
        PageText card = new Page(1).row(0.40, "DOB", 0.40, "03/17/1980", 0.46).row(0.60, "EXP", 0.40, "03/17/2031", 0.46)
                .build();
        assertTrue(of(card, item(Kind.DATE_OF_BIRTH, 0.455, 0.596, 0.09, 0.02)).isEmpty(), "the expiry date");
        assertEquals(1, of(card, item(Kind.DATE_OF_BIRTH, 0.455, 0.396, 0.09, 0.02)).size(), "the birth date");
        // Read unclearly, a future date is still no birth date; a past one beside "ISS" neither.
        PageText unclear = new Page(1).confidence(0.2).row(0.60, "03/17/2031", 0.46).build();
        assertTrue(of(unclear, item(Kind.DATE_OF_BIRTH, 0.455, 0.596, 0.09, 0.02)).isEmpty());
        PageText issued = new Page(1).row(0.60, "ISS", 0.40, "03/17/2021", 0.46).build();
        assertTrue(of(issued, item(Kind.DATE_OF_BIRTH, 0.455, 0.596, 0.09, 0.02)).isEmpty());
        assertEquals(ValueShapes.Shape.NONE, ValueShapes.of(EntityType.DATE_OF_BIRTH, "O3/17/2O31", TODAY),
                "a damaged date with a future year");
    }

    @Test
    void aDamagedBirthDateReadsABarInItsYearAsAOne() {
        assertEquals(ValueShapes.Shape.DAMAGED, ValueShapes.of(EntityType.DATE_OF_BIRTH, "42/43/|970", TODAY));
        assertEquals(ValueShapes.Shape.DAMAGED, ValueShapes.of(EntityType.DATE_OF_BIRTH, "42/43/l97O", TODAY));
    }

    /** Task 0147 (D14 to D16): no bank words, no bank number; the case's own value is never an ID-like finding. */
    @Test
    void bankContextAndTheCasesOwnValuesOnTheVisionPath() {
        PageText id = new Page(1).row(0.044, "Copy", 0.10, "of", 0.14, "Identification", 0.17, "attached", 0.30, "to", 0.38,
                        "Contract", 0.41, "No.", 0.50).row(0.068, "Member", 0.10, "Number", 0.16, "148936221", 0.232, "30", 0.32)
                .row(0.20, "STATE", 0.20, "OF", 0.27, "FL", 0.30, "DRIVER", 0.34, "LICENSE", 0.42).build();
        // Task 0163 (D4): "Member Number" is the label of something else; the own-label rule drops the item first.
        assertTrue(of(id, item(Kind.BANK_ACCOUNT, 0.230, 0.064, 0.083, 0.026)).isEmpty(), "the rule: Member is not an account");
        // The bank-context filter itself, on an item placed directly:
        List<Candidate> account = List.of(vision(EntityType.BANK_ACCOUNT_NUMBER, box(0.230, 0.064, 0.083, 0.026), 0.75));
        assertTrue(VisionFindings.notOwnNorWithoutBank(account, id, Set.of()).isEmpty(), "no bank words on the page");
        // A picture page OCR read too little of (a photo of a check): too little to rule a bank number out, kept.
        PageText photo = new Page(1).row(0.068, "148936221", 0.232).build();
        assertEquals(1, VisionFindings.notOwnNorWithoutBank(account, photo, Set.of()).size(),
                "too little text: kept (fail closed)");
        // Task 0168 part 3 (owner 2 Dec 07:51; was task 0163's drop): a vision proposal with no label the rules know goes
        // to a person, however little text the page has.
        List<Candidate> unlabelled = of(photo, item(Kind.BANK_ACCOUNT, 0.230, 0.064, 0.083, 0.026));
        assertEquals(1, unlabelled.size(), "weak and unlabelled: a person");
        assertEquals("LABEL_NOT_RECOGNISED", unlabelled.get(0).placement().reason());
        PageText bank = new Page(1).row(0.068, "Savings", 0.10, "Account", 0.16, "148936221", 0.232).build();
        List<Candidate> onBank = of(bank, item(Kind.BANK_ACCOUNT, 0.230, 0.064, 0.083, 0.026));
        assertEquals(1, VisionFindings.notOwnNorWithoutBank(onBank, bank, Set.of()).size(), "bank words: kept");
        assertTrue(VisionFindings.notOwnNorWithoutBank(onBank, bank, Set.of("148936221")).isEmpty(),
                "the case's own value: dropped");
        assertEquals(1, VisionFindings.notOwnNorWithoutBank(onBank, bank, Set.of("93170012131")).size(),
                "another case value: kept");
        assertEquals(1, VisionFindings.notOwnNorWithoutBank(onBank, null, Set.of("148936221")).size(),
                "no words known: kept (fail closed)");
    }

    @Test
    void proseAndInvalidValuesAreNeverBound() {
        PageText prose = new Page(1).row(0.2, "Your", 0.1, "Social", 0.15, "Security", 0.2, "number", 0.26, "and", 0.32,
                "income", 0.36).build();
        assertTrue(OcrLabelBinding.find(prose, BOTH, TODAY).isEmpty());
        PageText bad = new Page(1).row(0.2, "SSN", 0.1, "000-12-3456", 0.15).row(0.3, "DOB", 0.1, "13/45/1980", 0.15)
                .row(0.4, "DOB", 0.1, "01/02/2031", 0.15).build();
        assertTrue(OcrLabelBinding.find(bad, BOTH, TODAY).isEmpty(), "never-issued SSN, no such date, a future date");
        PageText off = new Page(1).row(0.2, "DOB", 0.1, "01/02/1980", 0.15).build();
        assertTrue(OcrLabelBinding.find(off, EnumSet.of(EntityType.SSN), TODAY).isEmpty(), "the entity's kinds only");
    }

    @Test
    void theOcrGuardAddsTheBoundValueAsALocatedFinding() {
        PageText page = new Page(1).row(0.200, "pop", 0.386, "12/05/1978", 0.452).build();
        var evaluation = new OcrSensitiveFieldSafetyPolicy().evaluate(java.util.Map.of(1, page), List.of(), BOTH);
        assertEquals(1, evaluation.locatedEntities().size());
        assertEquals(OcrLabelBinding.DETECTOR_NAME, evaluation.locatedEntities().get(0).detectorName());
        assertTrue(evaluation.reviewSignals().isEmpty());
    }

    // ------------------------------------------------------- task 0163: the kind fallback and ITIN (audit bugs 3, 4)

    /**
     * Task 0163, audit bug 4 (0160 V23), DET-13: an SSN item the entity takes as an ITIN (SSN off, ITIN on) over the
     * case's own value is dropped like every other ID-like kind. (Task 0131's GROUP_INCOMPLETE test that stood here is
     * gone with the check, task 0163 item 4.)
     */
    @Test
    void anItinOverTheCasesOwnValueIsDroppedOnTheVisionPath() {
        PageText page = new Page(1).row(0.30, "ITIN", 0.10, "912-78-1234", 0.20).build();
        List<Candidate> itin = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.SSN, 0.20, 0.30,
                0.083, 0.012)), false), policyOf(EntityType.ITIN), page, false, TODAY);
        assertEquals(1, itin.size());
        assertEquals(EntityType.ITIN, itin.get(0).type());
        assertTrue(VisionFindings.notOwnNorWithoutBank(itin, page, Set.of("912781234")).isEmpty(),
                "the case's own value: dropped");
        assertEquals(1, VisionFindings.notOwnNorWithoutBank(itin, page, Set.of("93170012131")).size(),
                "another case value: kept");
    }

    /**
     * Task 0163, audit bug 3 (0160 V14), DET-13: the model's SSN taken as an ITIN, or its government ID taken as a
     * passport, because the entity turned the model's own kind off, never covers it without a person.
     */
    @Test
    void aKindTheEntityTurnedOffIsNeverCoveredAsTheKindItCantBeToldFrom() {
        PageText page = new Page(1).row(0.30, "ITIN", 0.10, "912-78-1234", 0.20).build();
        PageText ssnPage = new Page(1).row(0.30, "SSN", 0.10, "512-78-1234", 0.20).build();
        Candidate itin = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.SSN, 0.20, 0.30, 0.083,
                0.012)), false), policyOf(EntityType.ITIN), page, false, TODAY).get(0);
        assertEquals(EntityType.ITIN, itin.type());
        // Task 0188: the box holds a 9xx value, so it is an ITIN by its value, not a stand-in for the model's SSN.
        assertNull(itin.placement().reason());
        Candidate ssn = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.SSN, 0.20, 0.30, 0.083,
                0.012)), false), policyOf(EntityType.SSN, EntityType.ITIN), ssnPage, false, TODAY).get(0);
        assertEquals(EntityType.SSN, ssn.type());
        assertNull(ssn.placement().reason(), "the model's own kind is on: nothing to doubt");
        // Task 0188: a 9xx value is an ITIN by its value, whatever the model named it: no stand-in, nothing to doubt.
        PageText ssnLabelItin = new Page(1).row(0.30, "SSN", 0.10, "912-78-1234", 0.20).build();
        Candidate byValue = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.SSN, 0.20, 0.30, 0.083,
                0.012)), false), policyOf(EntityType.SSN, EntityType.ITIN), ssnLabelItin, false, TODAY).get(0);
        assertEquals(EntityType.ITIN, byValue.type());
        assertNull(byValue.placement().reason());
        assertTrue(VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.SSN, 0.20, 0.30, 0.083,
                0.012)), false), policyOf(EntityType.SSN), ssnLabelItin, false, TODAY).isEmpty(), "ITIN off: nothing");

        Candidate passport = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.GOVERNMENT_ID, 0.25,
                0.30, 0.083, 0.012)), false), policyOf(EntityType.PASSPORT_NUMBER), null, false, TODAY).get(0);
        assertEquals(EntityType.PASSPORT_NUMBER, passport.type());
        assertEquals(FindingPlacement.KIND_UNSURE, passport.placement().reason());
        Candidate licence = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.GOVERNMENT_ID, 0.25,
                0.30, 0.083, 0.012)), false), policyOf(EntityType.DRIVERS_LICENSE_NUMBER), null, false, TODAY).get(0);
        assertEquals("CHARACTERS_UNSURE", licence.placement().reason(), "no page words: a person, but not KIND_UNSURE");
    }

    // ------------------------------------------------------------ task 0163 items 2-3: the rule decides a vision box

    /** DET-05: own label and valid shape in the box's words: covered, with the label words; no reason. */
    @Test
    void aVisionBoxOverALabelledValidValueIsCovered() {
        PageText page = new Page(1).row(0.30, "SSN", 0.10, "287-65-4321", 0.20).build();
        List<Candidate> found = of(page, item(Kind.SSN, 0.20, 0.30, 0.083, 0.012));
        assertEquals(1, found.size());
        assertNull(found.get(0).placement().reason(), "covered without a person");
        assertEquals("SSN", found.get(0).placement().labelWords());
    }

    /**
     * DET-17 (E1, the v6b date of birth boxed on a first name): its own label is beside the box, the words in it are no
     * date: the box is in the wrong place, a person draws it.
     */
    @Test
    void aBoxBesideItsLabelThatHoldsNoValueOfItsKindIsForAPersonToDraw() {
        PageText page = new Page(1).row(0.30, "DOB", 0.10, "MARIA", 0.20).build();
        List<Candidate> found = of(page, item(Kind.DATE_OF_BIRTH, 0.20, 0.30, 0.04, 0.012));
        assertEquals(1, found.size());
        assertEquals("BOX_WORDS_NOT_KIND", found.get(0).placement().reason());
    }

    /**
     * DET-06 (D3): a strong shape with no label goes to a person. Task 0168 part 3, task 0172 (it was dropped): a valid
     * one with no label the rules know goes to a person too, LABEL_NOT_RECOGNISED, here with no label words ("Notes" is
     * not a label's end). An invalid one is dropped (D1; {@code bankNumbersOverANameOrADate...}).
     */
    @Test
    void anUnlabelledValueInAVisionBoxIsDecidedByTheStrengthOfItsShape() {
        PageText ssn = new Page(1).row(0.30, "Notes", 0.10, "287-65-4321", 0.20).build();
        List<Candidate> strong = of(ssn, item(Kind.SSN, 0.20, 0.30, 0.083, 0.012));
        assertEquals(1, strong.size());
        assertEquals("STRONG_SHAPE_NO_LABEL", strong.get(0).placement().reason());
        PageText account = new Page(1).row(0.30, "Notes", 0.10, "4410098765", 0.20).build();
        List<Candidate> weak = of(account, item(Kind.BANK_ACCOUNT, 0.20, 0.30, 0.075, 0.012));
        assertEquals(1, weak.size(), "weak and unlabelled: a person");
        assertEquals("LABEL_NOT_RECOGNISED", weak.get(0).placement().reason());
        assertEquals(null, weak.get(0).placement().labelWords());
    }

    /** No words in the box, or none known: the characters could not be read; a person decides (never dropped). */
    @Test
    void aBoxWithNoWordsGoesToAPerson() {
        PageText page = new Page(1).row(0.30, "Notes", 0.10).build();
        List<Candidate> empty = of(page, item(Kind.SSN, 0.50, 0.60, 0.083, 0.012));
        assertEquals("CHARACTERS_UNSURE", empty.get(0).placement().reason());
        List<Candidate> unknown = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.SSN, 0.5, 0.6,
                0.083, 0.012)), false), policy(), null, false, TODAY);
        assertEquals("CHARACTERS_UNSURE", unknown.get(0).placement().reason());
    }

    private static TenantRedactionPolicy policyOf(EntityType first, EntityType... more) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(first, more), 0.8,
                com.securedoc.platform.domain.business.ReviewMode.UNCERTAIN_ONLY, true, java.time.Instant.now());
    }

    // -------------------------------------------------------------------------- item 5: what a vision box holds (D3)

    @Test
    void aMaskedCardInAVisionBoxIsDropped() {
        PageText page = new Page(9).row(0.40, "Card", 0.10, "Number", 0.15, "XXXXXXXXXXXX1005", 0.25).build();
        List<Candidate> found = of(page, item(Kind.CREDIT_CARD_NUMBER, 0.245, 0.395, 0.16, 0.02));
        assertTrue(found.isEmpty(), "only the last four digits are shown");
    }

    @Test
    void bankNumbersOverANameOrADateOnALicenceAreDroppedAndUnclearWordsOnAHandwrittenPageKeepThem() {
        PageText page = new Page(1).row(0.226, "NAME", 0.387, "MARCHETTI,", 0.452, "JESSICA", 0.556)
                .row(0.197, "12/05/1978", 0.452).build();
        // Task 0172 (D1; 0168 part 3 had sent it to a person): neither its own label nor a valid shape, read clearly.
        assertTrue(of(page, item(Kind.BANK_ACCOUNT, 0.550, 0.218, 0.080, 0.025)).isEmpty(), "a name: no account");
        assertTrue(of(page, item(Kind.ROUTING_NUMBER, 0.446, 0.193, 0.100, 0.020)).isEmpty(), "a date: no routing");
        // Round-1 benchmark: every scanned page is routed HANDWRITING for its noise; clearly read words still decide.
        assertTrue(VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.BANK_ACCOUNT, 0.550, 0.218,
                0.080, 0.025)), false), policy(), page, true, TODAY).isEmpty(), "a clearly read name on a noisy scan");
        // A date OCR is unsure of: task 0163 (audit bug 7, 0161 M20) drops it on a handwriting page too (it was kept).
        PageText unsure = new Page(1).confidence(0.2).row(0.197, "12/05/1978", 0.452).build();
        assertTrue(VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item(Kind.ROUTING_NUMBER, 0.446,
                0.193, 0.100, 0.020)), false), policy(), unsure, true, TODAY).isEmpty());
        assertTrue(of(unsure, item(Kind.ROUTING_NUMBER, 0.446, 0.193, 0.100, 0.020)).isEmpty(), "no handwriting: dropped");
        // Round 3 (610087916827): a check-line "account" over the card's "NC 28296": a state and its ZIP code.
        PageText city = new Page(1).row(0.277, "CHARLOTTE,", 0.464, "NC", 0.573, "28296", 0.600).build();
        // Task 0172 (D1; 0168 part 3 had sent it to a person): "NC 28296" is no account's shape, read clearly.
        assertTrue(of(city, item(Kind.BANK_ACCOUNT, 0.566, 0.276, 0.078, 0.024)).isEmpty(), "a ZIP code: no account");
        assertEquals(ValueShapes.Shape.VALID, ValueShapes.of(EntityType.BANK_ACCOUNT_NUMBER, "4410098765", TODAY));
        // The final check's reading of a finished page uses the same rule (task 0165: the same decision, not a score):
        // a name under an account box and an unsure date under a routing box are no value there.
        assertNull(VisionFindings.decideModelBox(EntityType.BANK_ACCOUNT_NUMBER, box(0.550, 0.218, 0.080, 0.025), page,
                false, TODAY));
        assertNull(VisionFindings.decideModelBox(EntityType.BANK_ROUTING_NUMBER, box(0.446, 0.193, 0.100, 0.020),
                unsure, false, TODAY));
    }

    /**
     * Task 0131's labelled-field cases, decided since task 0163 (D1) by the own-label rule instead of a score: the reason
     * on the placement says what a person must decide; no reason: covered.
     */
    @Test
    void aValueInItsOwnLabelledFieldIsDecidedByTheRule() {
        // 610050223890: the co-purchaser SSN, split by OCR, found only by vision.
        PageText page = new Page(1).row(0.316, "Social", 0.129, "Security", 0.179, "No.", 0.234, "|", 0.262, "_535-",
                0.266, "78-1205", 0.304).build();
        // Task 0163 on 0162: the rule's shape ignores OCR's edge marks ("|", "_"), so own label and valid shape: covered.
        assertEquals("null / Social Security No", reason(of(page, item(Kind.SSN, 0.262, 0.314, 0.100, 0.022))));

        // 610099717670: "Date of Birth 4243/1970": the day and month misread.
        PageText damaged = new Page(1).row(0.300, "Date", 0.50, "of", 0.53, "Birth", 0.55, "4243/1970.", 0.60).build();
        assertEquals("SHAPE_NOT_VALID / Date of Birth", reason(of(damaged, item(Kind.DATE_OF_BIRTH, 0.595, 0.296, 0.09, 0.02))));

        PageText unlabelled = new Page(1).row(0.3, "Ref", 0.1, "735-99-1014", 0.6).build();
        assertEquals("OTHER_LABEL_CLAIMS / Ref", reason(of(unlabelled, item(Kind.SSN, 0.595, 0.296, 0.09, 0.02))));
        PageText empty = new Page(1).row(0.8, "Signature", 0.1).build();
        assertEquals("CHARACTERS_UNSURE / null", reason(of(empty, item(Kind.SSN, 0.5, 0.3, 0.1, 0.02))), "no words in the box");
    }

    private static String reason(List<Candidate> found) {
        if (found.isEmpty()) return "DROPPED";
        return found.get(0).placement().reason() + " / " + found.get(0).placement().labelWords();
    }

    // --------------------------------------------------------------------- item 6: one value, one finding (D8)

    @Test
    void aRowWideBoxAndAValuesOwnBoxOfTheSameKindAreOneFindingWithTheTighterBox() {
        Candidate rowWide = new Candidate(EntityType.CREDIT_SCORE, FindingLocation.withBounds(1, 40, 80,
                box(0.10, 0.50, 0.80, 0.022)), 0.50, new DetectorSource("ocr-sensitive-field-guard", "1.5.0"),
                FindingOrigin.of(DetectionPath.TEXT, List.of()));
        Candidate tight = vision(EntityType.CREDIT_SCORE, box(0.36, 0.503, 0.03, 0.014), 0.75);
        List<Candidate> merged = VisionFindings.merge(List.of(rowWide), List.of(tight));
        assertEquals(1, merged.size());
        assertEquals(tight.location().boundingBox(), merged.get(0).location().boundingBox(), "the tighter box");
        assertEquals(0.80, merged.get(0).confidence(), 1e-9, "the higher score, and two readers agree");
        assertEquals(Set.of(DetectionPath.TEXT, DetectionPath.VISION), merged.get(0).origin().paths(), "both readers");

        // Another row: still two.
        Candidate below = vision(EntityType.CREDIT_SCORE, box(0.36, 0.60, 0.03, 0.014), 0.75);
        assertEquals(2, VisionFindings.merge(List.of(rowWide), List.of(below)).size());
    }

    @Test
    void theGuardsUnsureValueBoxCoversTheValueNotTheRestOfTheRow() {
        assertEquals("76B".length(), OcrSensitiveFieldSafetyPolicy.valueLength("76B   Phone (432) 555-0138"));
        assertEquals("123 45 6789".length(), OcrSensitiveFieldSafetyPolicy.valueLength("123 45 6789 Relationship"));
        assertEquals("XXXX 1005".length(), OcrSensitiveFieldSafetyPolicy.valueLength("XXXX 1005 Name on card"));
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    private static List<Candidate> of(PageText page, VisionPageResult.Item item) {
        return VisionFindings.of(VisionPageResult.read(page.pageNumber(), VISION, List.of(item), false), policy(), page,
                false, TODAY);
    }

    /** Every kind the vision model names, at the default threshold. */
    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.CREDIT_CARD_NUMBER, EntityType.CREDIT_SCORE, EntityType.BANK_ACCOUNT_NUMBER,
                EntityType.BANK_ROUTING_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER), 0.8,
                com.securedoc.platform.domain.business.ReviewMode.UNCERTAIN_ONLY, true, java.time.Instant.now());
    }

    private static VisionPageResult.Item item(Kind kind, double l, double t, double w, double h) {
        return new VisionPageResult.Item(kind, box(l, t, w, h));
    }

    private static Candidate vision(EntityType type, BoundingBox box, double confidence) {
        return new Candidate(type, FindingLocation.withBounds(1, 0, 0, box), confidence,
                new DetectorSource("vision", "vision-prompt-v2"), FindingOrigin.of(DetectionPath.VISION, List.of(VISION)));
    }

    private static BoundingBox box(double l, double t, double w, double h) {
        return BoundingBox.of(l, t, w, h);
    }

    private static String valueOf(PageText page, DetectedEntity e) {
        return page.text().substring(e.startOffset(), e.endOffset());
    }

    /** A read page built row by row: word, left, word, left, … at the row's top; widths from the word length. */
    private static final class Page {
        private final int number;
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();
        private double confidence = 0.9;

        /** The OCR confidence of the words of the rows that follow. */
        Page confidence(double value) {
            confidence = value;
            return this;
        }

        Page(int number) {
            this.number = number;
        }

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                spans.add(new TextSpan(start, text.length(), left, top, Math.min(0.0075 * word.length(),
                        nextLeft(wordsAndLefts, i, left)), 0.012, confidence));
            }
            return this;
        }

        /** A word never reaches the next one on its row. */
        private static double nextLeft(Object[] wordsAndLefts, int i, double left) {
            if (i + 3 >= wordsAndLefts.length) return 1;
            return Math.max(0.001, (Double) wordsAndLefts[i + 3] - left - 0.004);
        }

        PageText build() {
            return new PageText(number, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
