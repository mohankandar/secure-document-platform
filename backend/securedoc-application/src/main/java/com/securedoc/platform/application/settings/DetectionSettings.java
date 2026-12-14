package com.securedoc.platform.application.settings;

/**
 * Task C3 (design chat 11 Dec 19:48; principle 0 (6)): each detection and redaction setting's name and its one default,
 * read by the wiring ({@code @Value} with the {@code *_VALUE} expression), by the adapters that read it themselves, and by
 * STARTUP_SETTINGS ({@code OperationsLogLines}, with {@code KEY} and {@code DEFAULT}). Before this each reader wrote its
 * own default, so one could differ from another (round 14's zone-check gap, 0332 Q1). The zone check keeps its own
 * class ({@code MrzCheckSetting}, task 0327b), the kinds list its own ({@code KindsList.SWITCH}, task 0334).
 * Internal settings, never a customer's.
 */
public final class DetectionSettings {

    /** Task 0298: every other copy of a found value is covered with it. */
    public static final String SAME_VALUE = "securedoc.detection.same-value.enabled";
    public static final String SAME_VALUE_DEFAULT = "false";
    public static final String SAME_VALUE_VALUE = "${" + SAME_VALUE + ":" + SAME_VALUE_DEFAULT + "}";

    /** Task 0313 (a): a business's own number beats the SSN shape. */
    public static final String OTHER_LABEL_BEATS_SHAPE = "securedoc.detection.other-label-beats-shape.enabled";
    public static final String OTHER_LABEL_BEATS_SHAPE_DEFAULT = "false";
    public static final String OTHER_LABEL_BEATS_SHAPE_VALUE =
            "${" + OTHER_LABEL_BEATS_SHAPE + ":" + OTHER_LABEL_BEATS_SHAPE_DEFAULT + "}";

    /** Task 0313 (b): a date's role decides its kind. */
    public static final String DATE_ROLE = "securedoc.detection.date-role.enabled";
    public static final String DATE_ROLE_DEFAULT = "false";
    public static final String DATE_ROLE_VALUE = "${" + DATE_ROLE + ":" + DATE_ROLE_DEFAULT + "}";

    /** Task 0325: a date of birth takes its label only from its own place. */
    public static final String DATE_OF_BIRTH_PLACE = "securedoc.detection.date-of-birth-place.enabled";
    public static final String DATE_OF_BIRTH_PLACE_DEFAULT = "false";
    public static final String DATE_OF_BIRTH_PLACE_VALUE =
            "${" + DATE_OF_BIRTH_PLACE + ":" + DATE_OF_BIRTH_PLACE_DEFAULT + "}";

    /** Task 0344: card and routing numbers proven by their checksum in vision's reading. */
    public static final String CHECKSUM_RUN = "securedoc.detection.checksum-run.enabled";
    public static final String CHECKSUM_RUN_DEFAULT = "false";
    public static final String CHECKSUM_RUN_VALUE = "${" + CHECKSUM_RUN + ":" + CHECKSUM_RUN_DEFAULT + "}";

    /**
     * Task 0393: a vision item whose box holds the model's own label (an ID card's field code, "5 DD") before its value
     * is judged by that label as one whose label OCR missed (0194's rule-out by own words).
     */
    public static final String VISION_LABEL_IN_BOX = "securedoc.detection.vision-label-in-box.enabled";
    public static final String VISION_LABEL_IN_BOX_DEFAULT = "false";
    public static final String VISION_LABEL_IN_BOX_VALUE =
            "${" + VISION_LABEL_IN_BOX + ":" + VISION_LABEL_IN_BOX_DEFAULT + "}";

    /**
     * Task 0375 (audit G1): every two-dimensional barcode on a page with an ID kind finding is covered whole; one placed
     * only in part, or a page that could not be looked at, goes to a person.
     */
    public static final String ID_BARCODE_COVER = "securedoc.detection.id-barcode-cover.enabled";
    public static final String ID_BARCODE_COVER_DEFAULT = "false";
    public static final String ID_BARCODE_COVER_VALUE = "${" + ID_BARCODE_COVER + ":" + ID_BARCODE_COVER_DEFAULT + "}";

    /**
     * Task 0393 (Michigan "AUDIT", design chat 14 Dec): "audit" and "document discriminator" are labels of another field,
     * so a number under them is not taken as the licence number.
     */
    public static final String ID_DISCRIMINATOR_LABEL = "securedoc.detection.id-discriminator-label.enabled";
    public static final String ID_DISCRIMINATOR_LABEL_DEFAULT = "false";
    public static final String ID_DISCRIMINATOR_LABEL_VALUE =
            "${" + ID_DISCRIMINATOR_LABEL + ":" + ID_DISCRIMINATOR_LABEL_DEFAULT + "}";

    /** Task 0318: every finding carries its evidence record. */
    public static final String EVIDENCE_RECORD = "securedoc.detection.evidence-record.enabled";
    public static final String EVIDENCE_RECORD_DEFAULT = "false";
    public static final String EVIDENCE_RECORD_VALUE = "${" + EVIDENCE_RECORD + ":" + EVIDENCE_RECORD_DEFAULT + "}";

    /** Task 0295 (R3): the context layer's confirm step. */
    public static final String CONTEXT_LAYER = "securedoc.detection.context-layer.enabled";
    public static final String CONTEXT_LAYER_DEFAULT = "false";
    public static final String CONTEXT_LAYER_VALUE = "${" + CONTEXT_LAYER + ":" + CONTEXT_LAYER_DEFAULT + "}";

    /** Task 0295 (Source A): where the context layer's table cells come from (reader-lines or docling). */
    public static final String CONTEXT_REGIONS = "securedoc.detection.context-layer.regions";
    public static final String CONTEXT_REGIONS_DEFAULT = "reader-lines";
    public static final String CONTEXT_REGIONS_VALUE = "${" + CONTEXT_REGIONS + ":" + CONTEXT_REGIONS_DEFAULT + "}";

    /** Task 0279: the own-label rule's spaced licence candidates. */
    public static final String SPACED_LICENCE = "securedoc.detection.own-label.spaced-licence";
    public static final String SPACED_LICENCE_DEFAULT = "true";
    public static final String SPACED_LICENCE_VALUE = "${" + SPACED_LICENCE + ":" + SPACED_LICENCE_DEFAULT + "}";

    /** Task 0316 (LV-077): pages read clean before review and unchanged are not read again. */
    public static final String BEFORE_REVIEW_READING = "securedoc.redaction.before-review-reading.enabled";
    public static final String BEFORE_REVIEW_READING_DEFAULT = "false";
    public static final String BEFORE_REVIEW_READING_VALUE =
            "${" + BEFORE_REVIEW_READING + ":" + BEFORE_REVIEW_READING_DEFAULT + "}";

    /** Task 0328: a turned copy of a covered value is covered too. */
    public static final String TURNED_LINE_COPIES = "securedoc.redaction.turned-line-copies.enabled";
    public static final String TURNED_LINE_COPIES_DEFAULT = "false";
    public static final String TURNED_LINE_COPIES_VALUE =
            "${" + TURNED_LINE_COPIES + ":" + TURNED_LINE_COPIES_DEFAULT + "}";

    /** Task 0300: turned text read as words, in detection and in the verification of the redacted copy. */
    public static final String TURNED_TEXT = "securedoc.reading.turned-text.enabled";
    public static final String TURNED_TEXT_DEFAULT = "true";
    public static final String TURNED_TEXT_VALUE = "${" + TURNED_TEXT + ":" + TURNED_TEXT_DEFAULT + "}";

    /** Task 0218: the platform's reading, STANDARD or PYTHON. */
    public static final String READING_ENGINE = "securedoc.reading.engine";
    public static final String READING_ENGINE_DEFAULT = "STANDARD";
    public static final String READING_ENGINE_VALUE = "${" + READING_ENGINE + ":" + READING_ENGINE_DEFAULT + "}";

    /**
     * Task 0338 (owner 12 Dec 11:25): test runs only. False keeps the vision model off the finished file, and only while
     * the licence is one for tests; any other licence reads as always, whatever this says.
     */
    public static final String FINAL_CHECK_VISION = "securedoc.test.final-check-vision.enabled";
    public static final String FINAL_CHECK_VISION_DEFAULT = "true";
    public static final String FINAL_CHECK_VISION_VALUE =
            "${" + FINAL_CHECK_VISION + ":" + FINAL_CHECK_VISION_DEFAULT + "}";

    private DetectionSettings() {
    }
}
