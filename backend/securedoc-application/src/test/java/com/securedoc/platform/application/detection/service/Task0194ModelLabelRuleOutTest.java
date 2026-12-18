package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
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
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Where OCR missed a label altogether, the page shows no label ({@code LABEL_NOT_RECOGNISED}) and the vision model's own
 * label words name something else: an AI never removes a find alone, so the item goes to a person, never visible. The
 * model's own label may still cover (lift) a value; a licence stays covered. Made-up values.
 */
class Task0194ModelLabelRuleOutTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    private static final BoundingBox DD_BOX = BoundingBox.of(0.343, 0.389, 0.194, 0.028);
    private static final BoundingBox DLN_BOX = BoundingBox.of(0.343, 0.163, 0.194, 0.028);
    private static final BoundingBox VALUE_BOX = BoundingBox.of(0.343, 0.301, 0.194, 0.028);

    /** v6-19's card as detection's OCR read it: the licence under "4d DLN", the DD number alone ("5DD" missed). */
    private static PageText card() {
        return new Page()
                .row(0.120, "TX", 0.36, "DRIVER", 0.39, "LICENSE", 0.45)
                .row(0.169, "4d", 0.30, "DLN", 0.32, "97214927", 0.36)
                .row(0.189, "3", 0.30, "DOB", 0.32, "08/10/1997", 0.36)
                .row(0.209, "SORENSEN", 0.36)
                .row(0.229, "YOLANDA", 0.36, "Z", 0.43)
                .row(0.305, "4a", 0.30, "11/20/2024", 0.36)
                .row(0.325, "4b", 0.30, "EXP", 0.32, "08/10/2032", 0.36)
                .row(0.345, "15", 0.30, "SEX", 0.32, "F", 0.36)
                .row(0.365, "16", 0.30, "HGT", 0.32, "6'-08\"", 0.36)
                .row(0.395, "3286958564", 0.36)
                .build();
    }

    @Test
    void aRuleFoundSsnTheModelCallsAMemberNumberGoesToAPerson() {
        PageText page = new Page().row(0.307, "589262241", 0.36).build();
        List<Candidate> held = vision(page, item(Kind.SSN, VALUE_BOX, "589262241", "Member No."), kinds());
        assertEquals(1, held.size(), "never dropped on the model's word alone");
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, held.get(0).placement().reason(), "a person, not visible");
    }

    @Test
    void aValueTheModelLabelsWithAnotherFieldsCodeGoesToAPerson() {
        List<Candidate> dd = vision(card(), item(Kind.GOVERNMENT_ID, DD_BOX, "3286958564", "5 DD"), kinds());
        assertEquals(1, dd.size());
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, dd.get(0).placement().reason());
    }

    @Test
    void theCardsLicenceStaysCovered() {
        List<Candidate> licence = vision(card(), item(Kind.GOVERNMENT_ID, DLN_BOX, "97214927", "4d DLN"), kinds());
        assertEquals(1, licence.size());
        assertNull(licence.get(0).placement().reason(), "covered under its own label");
        // The same licence where OCR missed "4d DLN": the model's own label lifts it (0184); never dropped.
        PageText unlabelled = new Page().row(0.169, "97214927", 0.36).build();
        List<Candidate> lifted = vision(unlabelled, item(Kind.GOVERNMENT_ID, DLN_BOX, "97214927", "4d DLN"), kinds());
        assertEquals(1, lifted.size());
        assertNull(lifted.get(0).placement().reason(), "covered on the model's own label");
    }

    @Test
    void withoutTheModelsWordsTheDdGoesToAPersonAsBefore() {
        List<Candidate> dd = vision(card(), item(Kind.GOVERNMENT_ID, DD_BOX, null, null), kinds());
        assertEquals(1, dd.size());
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, dd.get(0).placement().reason());
    }

    @Test
    void otherCharactersThanThePagesGoToAPerson() {
        List<Candidate> dd = vision(card(), item(Kind.GOVERNMENT_ID, DD_BOX, "3286958561", "5 DD"), kinds());
        assertEquals(1, dd.size(), "the model read other characters: not dropped");
    }

    @Test
    void aWeakValueTheModelLabelsLoanGoesToAPerson() {
        PageText page = new Page().row(0.307, "589262241", 0.36).build();
        List<Candidate> held = vision(page, item(Kind.SSN, VALUE_BOX, "589262241", "Loan #"), kinds());
        assertEquals(1, held.size());
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, held.get(0).placement().reason());
    }

    @Test
    void aStrongShapeUnderTheModelsRuleOutLabelStillGoesToAPerson() {
        // Option B (30 Nov): an issued-range SSN under a business label goes to a person.
        PageText ssn = new Page().row(0.307, "412-55-7531", 0.36).build();
        List<Candidate> held = vision(ssn, item(Kind.SSN, VALUE_BOX, "412-55-7531", "Loan #"), kinds());
        assertEquals(1, held.size());
        assertNotNull(held.get(0).placement().reason(), "a person, not covered");
        // D3: an ABA-valid routing number under another label goes to a person.
        PageText batch = new Page().row(0.307, "032000719", 0.36).build();
        assertEquals(1, vision(batch, item(Kind.ROUTING_NUMBER, VALUE_BOX, "032000719", "Batch"),
                policy(EnumSet.of(EntityType.BANK_ROUTING_NUMBER))).size());
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private static VisionPageResult.Item item(Kind kind, BoundingBox box, String text, String label) {
        return new VisionPageResult.Item(kind, box, false, text, label);
    }

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item, TenantRedactionPolicy policy) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy, page, false, TODAY);
    }

    private static TenantRedactionPolicy kinds() {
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
