package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;

import java.time.LocalDate;

/**
 * Task 0162 (owner decisions D1, D3, D4; principle of 1 Dec 12:59): the one rule every reader uses to decide a
 * candidate value. A finding comes only from a value's own label and its own shape:
 * <ul>
 *   <li>own label and a valid shape: covered without a person;</li>
 *   <li>only one of the two: a person decides, told which half failed ({@link ReasonCode});</li>
 *   <li>neither: no finding.</li>
 * </ul>
 * A strong shape (an issuable 3-2-4 SSN, a card with a check digit and an issuer prefix, an ABA-valid routing number)
 * with no label goes to a person; a weak shape with no label is dropped. A label of something else rules a value out,
 * except a strong shape, which goes to a person. Pure: no I/O, no settings, no values kept or logged. The caller
 * filters kinds the entity turned off.
 */
public final class OwnLabelRule {

    private OwnLabelRule() {
    }

    /**
     * The decision from the evidence. {@code evidence.otherLabel} is set only when it competes with the own label: at the
     * same place (both set), or nearer (the own label is then left out by {@link #evidence}).
     */
    public static Outcome decide(Evidence evidence) {
        ValueShape shape = evidence.shape();
        if (shape == ValueShape.MASKED) return Outcome.drop();
        boolean strong = shape == ValueShape.STRONG;
        boolean valid = strong || shape == ValueShape.VALID;
        if (evidence.hasOwnLabel() && evidence.hasOtherLabel()) {
            return Outcome.person(ReasonCode.TWO_LABELS_CLAIM,
                    evidence.ownLabel().words() + " / " + evidence.otherLabel().words());
        }
        if (evidence.hasOwnLabel()) {
            String label = evidence.ownLabel().words();
            if (!valid) return Outcome.person(ReasonCode.SHAPE_NOT_VALID, label);
            if (evidence.charactersUnsure()) return Outcome.person(ReasonCode.CHARACTERS_UNSURE, label);
            return Outcome.cover(label);
        }
        if (evidence.hasOtherLabel()) {
            return strong ? Outcome.person(ReasonCode.OTHER_LABEL_CLAIMS, evidence.otherLabel().words()) : Outcome.drop();
        }
        return strong ? Outcome.person(ReasonCode.STRONG_SHAPE_NO_LABEL, null) : Outcome.drop();
    }

    /** The shape of {@code valueText} for {@code kind}; {@link ValueShape#NONE} for a kind with no shape check. */
    public static ValueShape shapeOf(EntityType kind, String valueText, LocalDate today) {
        throw new UnsupportedOperationException("Task 0162: built on this branch after the interface commit");
    }

    /**
     * What the page shows about the value at {@code place}: its own label and a competing label of something else, by
     * position (same row before, in brackets right after, the row directly above, the column header, an ID card's field
     * code), never by character distance.
     */
    public static Evidence evidence(EntityType kind, ValueShape shape, PageWords page, ValuePlace place,
                                    boolean charactersUnsure) {
        throw new UnsupportedOperationException("Task 0162: built on this branch after the interface commit");
    }

    /** {@link #evidence} with the shape read from the words at {@code place}, then {@link #decide}. */
    public static Outcome evaluate(EntityType kind, PageWords page, ValuePlace place, LocalDate today) {
        throw new UnsupportedOperationException("Task 0162: built on this branch after the interface commit");
    }
}
