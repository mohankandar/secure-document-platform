package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0172 (design chat 14:25, D1): part 3's "never dropped" is for a real value. An AI or vision proposal with no label
 * the rules know goes to a person ({@code LABEL_NOT_RECOGNISED}) only when its characters have a valid shape for its
 * kind; neither own label nor valid shape, read clearly, is dropped; characters read unsurely go to a person
 * ({@code CHARACTERS_UNSURE}). Made-up values.
 */
class Task0172ValidShapeProposalsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v2", "d".repeat(64));

    @Test
    void aValidShapeWithNoLabelTheRulesKnowGoesToAPerson() {
        // The photo-ID date of birth: a real date, its "DOB" label not read by OCR.
        List<Candidate> dob = vision(Kind.DATE_OF_BIRTH, 0.95, "04/05/1961");
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, dob.get(0).placement().reason());
        // A 10-digit number proposed as an account: a valid account shape.
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED,
                vision(Kind.BANK_ACCOUNT, 0.95, "4410098765").get(0).placement().reason());
    }

    @Test
    void aNameOrAZipCodeProposedAsAnAccountIsDropped() {
        assertTrue(vision(Kind.BANK_ACCOUNT, 0.95, "JESSICA").isEmpty(), "a name");
        assertTrue(vision(Kind.BANK_ACCOUNT, 0.95, "NC 28296").isEmpty(), "a state and its ZIP code");
        assertTrue(vision(Kind.SSN, 0.95, "Harborline").isEmpty(), "a word as an SSN");
        assertEquals("SHAPE_NOT_VALID", OwnLabelRule.proposalDropReason(EntityType.BANK_ACCOUNT_NUMBER,
                PageWords.fromText("Notes JESSICA"), ValuePlace.ofText(6, 13), TODAY));
    }

    @Test
    void charactersReadUnsurelyGoToAPersonNeverDropped() {
        List<Candidate> unsure = vision(Kind.BANK_ACCOUNT, 0.30, "44l0O9B765");
        assertEquals(1, unsure.size());
        assertEquals("CHARACTERS_UNSURE", unsure.get(0).placement().reason());
        // A box's words whose mean is under 0.6, though none is under 0.5.
        assertEquals("CHARACTERS_UNSURE", vision(Kind.SSN, 0.55, "Harborline").get(0).placement().reason());
    }

    @Test
    void theAiPathIsDecidedTheSameWay() {
        String typed = "Notes JESSICA and 4410098765";
        PageText page = new PageText(1, 612, 792, typed, List.of(), ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        assertNull(SensitiveDataDetectionService.byRule(EntityType.BANK_ACCOUNT_NUMBER, page, new HashMap<>(), TODAY,
                new DetectedEntity("BANK_ACCOUNT_NUMBER", 1, 6, 13, 0.9, "ai", "1")), "a name, typed: dropped");
        DetectedEntity valid = SensitiveDataDetectionService.byRule(EntityType.BANK_ACCOUNT_NUMBER, page,
                new HashMap<>(), TODAY, new DetectedEntity("BANK_ACCOUNT_NUMBER", 1, 18, 28, 0.9, "ai", "1"));
        assertEquals("LABEL_NOT_RECOGNISED", valid.reasonCode());
        // On an OCR page, a word read under 0.5: a person.
        String read = "Notes 44l0O9B765";
        PageText ocr = new PageText(1, 612, 792, read, List.of(new TextSpan(0, 5, 0.10, 0.30, 0.04, 0.012, 0.95),
                new TextSpan(6, 16, 0.20, 0.30, 0.075, 0.012, 0.30)), ExtractionSource.OCR, 0.6);
        assertEquals("CHARACTERS_UNSURE", SensitiveDataDetectionService.byRule(EntityType.BANK_ACCOUNT_NUMBER, ocr,
                new HashMap<>(), TODAY, new DetectedEntity("BANK_ACCOUNT_NUMBER", 1, 6, 16, 0.9, "ai", "1")).reasonCode());
    }

    /** One vision box over one OCR word (after "Notes") read at {@code confidence}. */
    private static List<Candidate> vision(Kind kind, double confidence, String words) {
        StringBuilder text = new StringBuilder("Notes");
        List<TextSpan> spans = new ArrayList<>(List.of(new TextSpan(0, 5, 0.10, 0.30, 0.04, 0.012, 0.95)));
        double left = 0.20;
        for (String w : words.split(" ")) {
            text.append(' ');
            int start = text.length();
            text.append(w);
            spans.add(new TextSpan(start, text.length(), left, 0.30, 0.0075 * w.length(), 0.012, confidence));
            left += 0.0075 * w.length() + 0.01;
        }
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(kind,
                BoundingBox.of(0.195, 0.295, left - 0.19, 0.022))), false), policy(), page, false, TODAY);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.BANK_ACCOUNT_NUMBER, EntityType.BANK_ROUTING_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }
}
