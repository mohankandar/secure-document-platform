package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.ownlabel.Outcome.Decision;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0162 (owner decisions D1, D3, D10): the decision table, one test per outcome and reason code. */
class OwnLabelRuleDecideTest {

    private static final FoundLabel SSN_LABEL = new FoundLabel("SSN", LabelPlace.SAME_ROW_BEFORE, EntityType.SSN);
    private static final FoundLabel REF_LABEL = new FoundLabel("Reference No.", LabelPlace.SAME_ROW_BEFORE, null);

    private static Outcome decide(FoundLabel own, ValueShape shape, FoundLabel other, boolean unsure) {
        return OwnLabelRule.decide(new Evidence(own, shape, other, unsure));
    }

    @Test
    @DisplayName("DET-05: own label and valid shape: covered, with the label words")
    void ownLabelAndValidShapeIsCovered() {
        assertEquals(Outcome.cover("SSN"), decide(SSN_LABEL, ValueShape.STRONG, null, false));
        assertEquals(Outcome.cover("SSN"), decide(SSN_LABEL, ValueShape.VALID, null, false));
    }

    @Test
    @DisplayName("D10: a labelled SSN outside the issued ranges is still covered (VALID, not STRONG)")
    void labelledSsnInAnyRangeIsCovered() {
        assertEquals(Decision.COVER, decide(SSN_LABEL, ValueShape.VALID, null, false).decision());
    }

    @Test
    @DisplayName("Own label, shape not valid: a person, SHAPE_NOT_VALID with the label")
    void ownLabelButInvalidShapeGoesToAPerson() {
        assertEquals(Outcome.person(ReasonCode.SHAPE_NOT_VALID, "SSN"), decide(SSN_LABEL, ValueShape.NONE, null, false));
    }

    @Test
    @DisplayName("DET-25: own label and valid shape, characters guessed: a person, CHARACTERS_UNSURE")
    void guessedCharactersGoToAPerson() {
        assertEquals(Outcome.person(ReasonCode.CHARACTERS_UNSURE, "SSN"),
                decide(SSN_LABEL, ValueShape.STRONG, null, true));
    }

    @Test
    @DisplayName("DET-06 (D3): a strong shape and no label: a person, STRONG_SHAPE_NO_LABEL")
    void strongShapeNoLabelGoesToAPerson() {
        assertEquals(Outcome.person(ReasonCode.STRONG_SHAPE_NO_LABEL, null),
                decide(null, ValueShape.STRONG, null, false));
    }

    @Test
    @DisplayName("DET-06 (D3): a weak shape and no label: dropped")
    void weakShapeNoLabelIsDropped() {
        assertEquals(Decision.DROP, decide(null, ValueShape.VALID, null, false).decision());
        assertEquals(Decision.DROP, decide(null, ValueShape.NONE, null, false).decision());
    }

    @Test
    @DisplayName("DET-12 / D10: the label of something else: a strong shape to a person, a weak one dropped")
    void anotherLabelClaimsTheValue() {
        assertEquals(Outcome.person(ReasonCode.OTHER_LABEL_CLAIMS, "Reference No."),
                decide(null, ValueShape.STRONG, REF_LABEL, false));
        assertEquals(Decision.DROP, decide(null, ValueShape.VALID, REF_LABEL, false).decision());
    }

    @Test
    @DisplayName("Own label and the label of something else in the same place: a person, TWO_LABELS_CLAIM")
    void twoLabelsClaim() {
        assertEquals(Outcome.person(ReasonCode.TWO_LABELS_CLAIM, "SSN / Reference No."),
                decide(SSN_LABEL, ValueShape.STRONG, REF_LABEL, false));
    }

    @Test
    @DisplayName("Masked by the sender: dropped, label or not")
    void maskedIsDropped() {
        assertEquals(Decision.DROP, decide(SSN_LABEL, ValueShape.MASKED, null, false).decision());
        assertEquals(Decision.DROP, decide(null, ValueShape.MASKED, null, false).decision());
    }

    @Test
    @DisplayName("An outcome for a person always carries its reason; the others carry none")
    void outcomesCarryReasonsOnlyForAPerson() {
        assertNull(Outcome.cover("SSN").reason());
        assertNull(Outcome.drop(DropReason.NO_LABEL).labelWords());
        // Task 0368: every drop names its reason.
        assertThrows(IllegalArgumentException.class, () -> new Outcome(Decision.DROP, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new Outcome(Decision.PERSON, null, "SSN"));
    }

    @Test
    @DisplayName("PageRows: one row definition (overlap or near centres), unit-free")
    void oneRowDefinition() {
        assertTrue(PageRows.sameRow(0.10, 0.02, 0.105, 0.02));
        assertFalse(PageRows.sameRow(10, 1, 11, 1));
        assertTrue(PageRows.sameRow(100, 20, 108, 30));
    }
}
