package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.Outcome;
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
 * Task 0178 (owner 3 Dec 09:10): on a voided check the MICR line labels the routing and account numbers; another reader's
 * different kind at the same spot joins the MICR value (no KINDS_DISAGREE); a street's "Pl" is no licence label. Layouts
 * and boxes from the v6d voided checks (made-up values; the check number stays a plain number).
 */
class Task0178VoidedCheckTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v2", "d".repeat(64));

    // The v6d check line as the app's OCR reads it: "|:231734776|: 163477225893||' 3153".
    private static final BoundingBox ROUTING_TEXT = BoundingBox.of(0.171, 0.348, 0.233, 0.028);
    private static final BoundingBox ACCOUNT_TEXT = BoundingBox.of(0.447, 0.348, 0.221, 0.028);

    // ------------------------------------------------------------------ item 2: a MICR value wins the kind (vision)

    @Test
    void theVisionModelsAccountOnTheRoutingSpotJoinsTheMicrRoutingNumber() {
        // v6d-14 / -28: the model's box over the routing field, a little wider, called an account: was KINDS_DISAGREE.
        List<Candidate> merged = VisionFindings.merge(List.of(micr(EntityType.BANK_ROUTING_NUMBER, ROUTING_TEXT)),
                List.of(model(EntityType.BANK_ACCOUNT_NUMBER, BoundingBox.of(0.159, 0.343, 0.262, 0.033), null)));
        assertEquals(1, merged.size());
        Candidate routing = merged.get(0);
        assertEquals(EntityType.BANK_ROUTING_NUMBER, routing.type());
        assertNull(routing.placement().reason(), "covered: the MICR line is its label");
        assertEquals(MicrLine.LABEL_WORDS, routing.placement().labelWords());
        assertEquals(ROUTING_TEXT, routing.location().boundingBox(), "the MICR value keeps its own box");
        assertTrue(routing.origin().paths().contains(DetectionPath.VISION), "the model's reading is kept as evidence");
    }

    @Test
    void theVisionModelsRoutingOnTheAccountSpotJoinsTheMicrAccountNumber() {
        // v6d-17: the model swapped the kinds; its "routing" box on the account field went to a person on its own.
        List<Candidate> merged = VisionFindings.merge(
                List.of(micr(EntityType.BANK_ROUTING_NUMBER, ROUTING_TEXT), micr(EntityType.BANK_ACCOUNT_NUMBER,
                        ACCOUNT_TEXT)),
                List.of(model(EntityType.BANK_ACCOUNT_NUMBER, BoundingBox.of(0.171, 0.343, 0.233, 0.033), null),
                        model(EntityType.BANK_ROUTING_NUMBER, BoundingBox.of(0.433, 0.343, 0.148, 0.031),
                                "CHARACTERS_UNSURE")));
        assertEquals(2, merged.size());
        assertEquals(EntityType.BANK_ROUTING_NUMBER, merged.get(0).type());
        assertEquals(EntityType.BANK_ACCOUNT_NUMBER, merged.get(1).type());
        merged.forEach(c -> assertNull(c.placement().reason(), c.type() + " covered"));
        assertEquals(ACCOUNT_TEXT, merged.get(1).location().boundingBox());
    }

    @Test
    void aBoxReachingPastTheMicrValueStaysApart() {
        // One box over the routing and the account number together is not one MICR value: it is decided on its own.
        BoundingBox both = BoundingBox.of(0.160, 0.343, 0.520, 0.033);
        List<Candidate> merged = VisionFindings.merge(List.of(micr(EntityType.BANK_ROUTING_NUMBER, ROUTING_TEXT),
                micr(EntityType.BANK_ACCOUNT_NUMBER, ACCOUNT_TEXT)), List.of(model(EntityType.SSN, both, null)));
        assertEquals(3, merged.size());
        assertEquals(EntityType.SSN, merged.get(2).type());
    }

    @Test
    void withoutTheMicrLineTwoKindsAtOnePlaceStillGoToAPerson() {
        // Unchanged (E11): a rule value with no MICR label and another kind at its place.
        Candidate rule = new Candidate(EntityType.BANK_ROUTING_NUMBER, FindingLocation.withBounds(1, 0, 9, ROUTING_TEXT),
                0.9, new DetectorSource("own-label-rule", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()),
                FindingPlacement.automatic(Reader.OCR, Method.PATTERN, How.READER_WORDS).decided(null, "Routing"));
        List<Candidate> merged = VisionFindings.merge(List.of(rule),
                List.of(model(EntityType.BANK_ACCOUNT_NUMBER, BoundingBox.of(0.171, 0.343, 0.233, 0.033), null)));
        assertEquals(1, merged.size());
        assertEquals(FindingPlacement.KINDS_DISAGREE, merged.get(0).placement().reason());
    }

    // ------------------------------------------------------------------ item 1: the MICR line is the label (vision)

    @Test
    void aCheckLineBoxHoldingItsValueIsCoveredByTheMicrLabel() {
        PageText check = checkPage();
        List<Candidate> items = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(
                new VisionPageResult.Item(Kind.ROUTING_NUMBER, BoundingBox.of(0.150, 0.343, 0.260, 0.033), true),
                new VisionPageResult.Item(Kind.BANK_ACCOUNT, BoundingBox.of(0.440, 0.343, 0.235, 0.033), true)),
                false), policy(), check, false, TODAY);
        assertEquals(2, items.size());
        for (Candidate c : items) {
            assertNull(c.placement().reason(), c.type() + " covered by the MICR line");
            assertEquals(MicrLine.LABEL_WORDS, c.placement().labelWords());
        }
    }

    @Test
    void aCheckLineBoxWithoutAValidRoutingNumberStillGoesToAPerson() {
        // Fail closed: nine digits that fail the ABA check digit are not read as the routing number.
        PageText check = new Page().row(0.348, "|:231734775|:", 0.150, "163477225893||'", 0.440, "3153", 0.700).build();
        List<Candidate> items = VisionFindings.of(VisionPageResult.read(1, VISION, List.of(
                new VisionPageResult.Item(Kind.ROUTING_NUMBER, BoundingBox.of(0.150, 0.343, 0.260, 0.033), true)),
                false), policy(), check, false, TODAY);
        assertEquals(1, items.size());
        assertTrue(items.get(0).placement().reason() != null, "a person decides");
    }

    // ------------------------------------------------------------------ item 2: a MICR value wins the kind (text AI)

    @Test
    void theAiReadingOfAMicrValueTakesTheMicrLabel() {
        // v6d-08: the AI found the same routing and account numbers; its "no label" reason sent both to a person.
        DetectedEntity micrRouting = micrEntity("BANK_ROUTING_NUMBER", 30, 39);
        DetectedEntity micrAccount = micrEntity("BANK_ACCOUNT_NUMBER", 42, 54);
        DetectedEntity aiRouting = ai("BANK_ROUTING_NUMBER", 30, 39, "STRONG_SHAPE_NO_LABEL");
        DetectedEntity aiAccount = ai("BANK_ACCOUNT_NUMBER", 42, 54, "LABEL_NOT_RECOGNISED");
        List<DetectedEntity> merged = SensitiveDataDetectionService.mergeEvidence(List.of(aiRouting, aiAccount),
                List.of(micrRouting, micrAccount), Set.of(EntityType.BANK_ROUTING_NUMBER, EntityType.BANK_ACCOUNT_NUMBER));
        assertEquals(2, merged.size());
        for (DetectedEntity e : merged) {
            assertNull(e.reasonCode(), e.entityType() + " covered");
            assertEquals(MicrLine.LABEL_WORDS, e.labelWords());
        }
    }

    @Test
    void anAiReadingOfAnotherKindInsideAMicrValueJoinsIt() {
        // The AI called the routing number an account: it is the routing number.
        List<DetectedEntity> merged = SensitiveDataDetectionService.mergeEvidence(
                List.of(ai("BANK_ACCOUNT_NUMBER", 30, 39, "STRONG_SHAPE_NO_LABEL")),
                List.of(micrEntity("BANK_ROUTING_NUMBER", 30, 39)),
                Set.of(EntityType.BANK_ROUTING_NUMBER, EntityType.BANK_ACCOUNT_NUMBER));
        assertEquals(1, merged.size());
        assertEquals("BANK_ROUTING_NUMBER", merged.get(0).entityType());
        assertNull(merged.get(0).reasonCode());
    }

    @Test
    void anAiReadingReachingPastTheMicrValueStaysItsOwn() {
        // Fail closed: a reading over more than the MICR value (here up to the check number) stays a finding of its own.
        List<DetectedEntity> merged = SensitiveDataDetectionService.mergeEvidence(
                List.of(ai("BANK_ACCOUNT_NUMBER", 30, 60, "LABEL_NOT_RECOGNISED")),
                List.of(micrEntity("BANK_ROUTING_NUMBER", 30, 39)),
                Set.of(EntityType.BANK_ROUTING_NUMBER, EntityType.BANK_ACCOUNT_NUMBER));
        assertEquals(2, merged.size());
        assertTrue(merged.stream().anyMatch(e -> "LABEL_NOT_RECOGNISED".equals(e.reasonCode())));
    }

    // ------------------------------------------------------------------ item 3: "Pl" is no licence label above a value

    @Test
    void aStreetsPlAboveTheZipIsNoLicenceLabel() {
        // v6d-03: "5405 Foxglove Pl" over "Albany, NY 12236"; the final check read the ZIP as a licence (LEFT_READABLE).
        PageText address = new Page().row(0.125, "5405", 0.094, "Foxglove", 0.128, "Pl", 0.200)
                .row(0.139, "Albany,", 0.094, "NY", 0.140, "12236", 0.175).build();
        int zip = address.text().indexOf("12236");
        Outcome licence = OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, PageWords.fromPageText(address),
                ValuePlace.ofText(zip, zip + 5), TODAY);
        assertFalse(licence.covers(), "no licence label of its own");
        assertFalse(licence.forAPerson(), "and no finding");
    }

    @Test
    void aCardsMisreadDlBesideItsNumberIsStillALicenceLabel() {
        // How OCR reads a small bold "DL" on a card: before the number on its row it still labels it.
        String card = "Pl D1234567";
        assertEquals(Outcome.cover("Pl"), OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER,
                PageWords.fromText(card), ValuePlace.ofText(3, 11), TODAY));
        // A real "DL" caption over the number is still its label.
        PageText caption = new Page().row(0.100, "DL", 0.200).row(0.114, "D1234567", 0.200).build();
        int at = caption.text().indexOf("D1234567");
        assertTrue(OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, PageWords.fromPageText(caption),
                ValuePlace.ofText(at, at + 8), TODAY).covers());
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    private static Candidate micr(EntityType type, BoundingBox box) {
        return new Candidate(type, FindingLocation.withBounds(1, 0, 9, box), 0.75,
                new DetectorSource("local-pattern-kinds", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()),
                FindingPlacement.automatic(Reader.OCR, Method.PATTERN, How.READER_WORDS)
                        .decided(null, MicrLine.LABEL_WORDS));
    }

    private static Candidate model(EntityType type, BoundingBox box, String reason) {
        FindingPlacement placement = reason == null
                ? FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX)
                : FindingPlacement.forPerson(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX, reason);
        return new Candidate(type, FindingLocation.withBounds(1, 0, 0, box), 0.75, new DetectorSource("vision", "1"),
                FindingOrigin.of(DetectionPath.VISION, List.of(VISION)), placement);
    }

    private static DetectedEntity micrEntity(String type, int start, int end) {
        return new DetectedEntity(type, 1, start, end, 0.9, "local-pattern-kinds", "1", null, MicrLine.LABEL_WORDS);
    }

    private static DetectedEntity ai(String type, int start, int end, String reason) {
        return new DetectedEntity(type, 1, start, end, 0.9, "ai:1", "1", reason, null);
    }

    private static PageText checkPage() {
        return new Page().row(0.100, "PAY", 0.094, "TO", 0.130, "THE", 0.160, "ORDER", 0.200, "OF", 0.260)
                .row(0.348, "|:231734776|:", 0.150, "163477225893||'", 0.440, "3153", 0.700).build();
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.BANK_ROUTING_NUMBER,
                EntityType.BANK_ACCOUNT_NUMBER, EntityType.SSN, EntityType.DRIVERS_LICENSE_NUMBER), 0.8,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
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
