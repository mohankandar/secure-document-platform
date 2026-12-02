package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0162 (owner decision D1): why a finding goes to a person. Stable names: the Review screen builds its sentence
 * from the code and the label words; renaming one is a data change.
 */
public enum ReasonCode {
    /** A value of the kind with no own label, on a path that sends it to a person (reserved for proposals, 0163). */
    NO_OWN_LABEL,
    /** Its own label is there, but the value is not a valid value of the kind ("DOB 13/45/1990"). */
    SHAPE_NOT_VALID,
    /** A strong shape under the label of something else ("Reference No. 123-45-6789", D10). */
    OTHER_LABEL_CLAIMS,
    /** Its own label and the label of something else stand in the same place: a person reads which one it is. */
    TWO_LABELS_CLAIM,
    /** Own label and valid shape, but some characters were guessed (OCR letters read as digits, a low-confidence word). */
    CHARACTERS_UNSURE,
    /** A strong shape with no label at all (D3): "has the SSN format, but no label". */
    STRONG_SHAPE_NO_LABEL,
    /** Raised by the orchestration (0163, E6): marks after a label that could not be read. */
    UNREADABLE_AFTER_LABEL,
    /** Raised by the orchestration (0163, E11): two readers name different kinds on the same spot. */
    KINDS_DISAGREE,
    /** Raised by the orchestration (0163, E1): a proposed box whose words do not hold a value of its kind. */
    BOX_WORDS_NOT_KIND,
    /** Raised by the orchestration (0163, audit bug 3): the reader's own kind is off for the entity, so a person decides. */
    KIND_UNSURE,
    /**
     * Task 0168 part 3 (owner 2 Dec 07:51): an AI or vision proposal whose label the rules do not know, or that only the
     * model could read. Never dropped (D2: AI and vision only propose); a person decides, with the page's label words.
     */
    LABEL_NOT_RECOGNISED
}
