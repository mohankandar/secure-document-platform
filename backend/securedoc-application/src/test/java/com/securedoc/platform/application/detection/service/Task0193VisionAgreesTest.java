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
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Item;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0193 B1 (design chat 3 Dec 23:48; v6-06): OCR missed "Date of Birth", so the AI's "07/05/1958" waited for a person
 * (LABEL_NOT_RECOGNISED). The vision model read the same characters under "Date of Birth", its box one row too high, and
 * dropped. Places from the 0181 replay; made-up values.
 */
class Task0193VisionAgreesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v4", "d".repeat(64));
    private static final String TEXT = "Borrower 07/05/1958 Phone (407) 555-0159";
    private static final BoundingBox AI_BOX = BoundingBox.of(0.2511, 0.2814, 0.0647, 0.0170);
    /** The model's box: a row above the value, across it. */
    private static final BoundingBox MODEL_BOX = BoundingBox.of(0.17, 0.254, 0.142, 0.021);

    private static PageText page() {
        return new PageText(1, 612, 792, TEXT, List.of(
                new TextSpan(0, 8, 0.10, 0.2814, 0.06, 0.017, 0.96),
                new TextSpan(9, 19, AI_BOX.left(), AI_BOX.top(), AI_BOX.width(), AI_BOX.height(), 0.96)),
                ExtractionSource.OCR, 0.9);
    }

    private static Candidate aiProposal(String reason) {
        return new Candidate(EntityType.DATE_OF_BIRTH, FindingLocation.withBounds(1, 9, 19, AI_BOX), 0.6,
                new DetectorSource("ai:qwen", "1.5.0"), FindingOrigin.of(DetectionPath.TEXT, List.of()),
                FindingPlacement.forPerson(FindingPlacement.Reader.OCR, FindingPlacement.Method.AI_MODEL,
                        FindingPlacement.How.READER_WORDS, reason));
    }

    private static Candidate after(Candidate c, Item... items) {
        return VisionFindings.agreedWithVision(List.of(c), VisionPageResult.read(1, VISION, List.of(items), false), page(),
                policy(), TODAY).get(0);
    }

    @Test
    void anUnlabelledProposalTheModelReadUnderItsOwnLabelIsCoveredAtItsPlace() {
        Candidate c = after(aiProposal("LABEL_NOT_RECOGNISED"),
                new Item(Kind.DATE_OF_BIRTH, MODEL_BOX, false, "07/05/1958", "Date of Birth"));
        assertNull(c.placement().reason());
        assertEquals("Date of Birth", c.placement().labelWords());
        assertEquals(AI_BOX, c.location().boundingBox(), "the AI's place, not the model's box");
    }

    @Test
    void otherwiseItStaysWithAPerson() {
        String held = "LABEL_NOT_RECOGNISED";
        // Characters differ by one.
        assertEquals(held, after(aiProposal(held), new Item(Kind.DATE_OF_BIRTH, MODEL_BOX, false, "07/05/1959",
                "Date of Birth")).placement().reason());
        // The model's label is no date-of-birth label.
        assertEquals(held, after(aiProposal(held), new Item(Kind.DATE_OF_BIRTH, MODEL_BOX, false, "07/05/1958",
                "Issue Date")).placement().reason());
        // Another kind.
        assertEquals(held, after(aiProposal(held), new Item(Kind.SSN, MODEL_BOX, false, "07/05/1958",
                "SSN")).placement().reason());
        // Two rows away.
        assertEquals(held, after(aiProposal(held), new Item(Kind.DATE_OF_BIRTH, BoundingBox.of(0.17, 0.20, 0.142, 0.021),
                false, "07/05/1958", "Date of Birth")).placement().reason());
        // Another reason is never settled here.
        assertEquals("OTHER_LABEL_CLAIMS", after(aiProposal("OTHER_LABEL_CLAIMS"), new Item(Kind.DATE_OF_BIRTH,
                MODEL_BOX, false, "07/05/1958", "Date of Birth")).placement().reason());
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH),
                0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }
}
