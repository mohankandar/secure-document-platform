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

    /** Task 0380: a run of digits one digit from a proven card on its page is that card misread, covered with it. */
    public static final String NEAR_CARD_COPY = "securedoc.detection.near-card-copy.enabled";
    public static final String NEAR_CARD_COPY_DEFAULT = "false";
    public static final String NEAR_CARD_COPY_VALUE = "${" + NEAR_CARD_COPY + ":" + NEAR_CARD_COPY_DEFAULT + "}";

    /** Task 0382: a card under its own label whose check digit fails is covered (a misread digit), not held. */
    public static final String LABELLED_CARD_FAILS_LUHN = "securedoc.detection.labelled-card-fails-luhn.enabled";
    public static final String LABELLED_CARD_FAILS_LUHN_DEFAULT = "false";
    public static final String LABELLED_CARD_FAILS_LUHN_VALUE =
            "${" + LABELLED_CARD_FAILS_LUHN + ":" + LABELLED_CARD_FAILS_LUHN_DEFAULT + "}";
    /** Task 0377: a date of birth OCR could not read under its clear label, boxed at its words or ink, is covered. */
    public static final String UNREADABLE_DATE_OF_BIRTH = "securedoc.detection.unreadable-date-of-birth.enabled";
    public static final String UNREADABLE_DATE_OF_BIRTH_DEFAULT = "false";
    public static final String UNREADABLE_DATE_OF_BIRTH_VALUE =
            "${" + UNREADABLE_DATE_OF_BIRTH + ":" + UNREADABLE_DATE_OF_BIRTH_DEFAULT + "}";

    /**
     * Task 0394 (pkg/DOB-1; ts1w-39's Oregon licence): a cover's glyph margin stops at a word of another row above or
     * below the value; the value's own words stay covered whole.
     */
    public static final String COVER_MARGIN_TRIM = "securedoc.detection.cover-margin-trim.enabled";
    public static final String COVER_MARGIN_TRIM_DEFAULT = "false";
    public static final String COVER_MARGIN_TRIM_VALUE = "${" + COVER_MARGIN_TRIM + ":" + COVER_MARGIN_TRIM_DEFAULT + "}";

    /** Task 0396: a misread date-of-birth label in running text above a value labels no value (signing dates). */
    public static final String NEAR_MISS_PROSE = "securedoc.detection.near-miss-prose.enabled";
    public static final String NEAR_MISS_PROSE_DEFAULT = "false";
    public static final String NEAR_MISS_PROSE_VALUE = "${" + NEAR_MISS_PROSE + ":" + NEAR_MISS_PROSE_DEFAULT + "}";

    /** Task 0378: a partial date ("May 1985", "XX/XX/1985", a year) under its own date-of-birth label is covered. */
    public static final String PARTIAL_DATE_OF_BIRTH = "securedoc.detection.partial-date-of-birth.enabled";
    public static final String PARTIAL_DATE_OF_BIRTH_DEFAULT = "false";
    public static final String PARTIAL_DATE_OF_BIRTH_VALUE =
            "${" + PARTIAL_DATE_OF_BIRTH + ":" + PARTIAL_DATE_OF_BIRTH_DEFAULT + "}";

    /** Task 0313 (a): a business's own number beats the SSN shape. */
    public static final String OTHER_LABEL_BEATS_SHAPE = "securedoc.detection.other-label-beats-shape.enabled";
    public static final String OTHER_LABEL_BEATS_SHAPE_DEFAULT = "false";
    public static final String OTHER_LABEL_BEATS_SHAPE_VALUE =
            "${" + OTHER_LABEL_BEATS_SHAPE + ":" + OTHER_LABEL_BEATS_SHAPE_DEFAULT + "}";

    /**
     * W10 cause 2 (round 20261214-150239, card imprint slips): a card with no label of its own whose shape is strong (a
     * passing check digit and an issuer's prefix and length) is covered when a card word of the language pack
     * ({@code card-context}) stands within two lines of it; else a person decides, as before.
     */
    public static final String CARD_CONTEXT_WORDS = "securedoc.detection.card-context-words.enabled";
    public static final String CARD_CONTEXT_WORDS_DEFAULT = "false";
    public static final String CARD_CONTEXT_WORDS_VALUE = "${" + CARD_CONTEXT_WORDS + ":" + CARD_CONTEXT_WORDS_DEFAULT + "}";

    /**
     * W10 cause 3: a date the text AI alone calls a date of birth, printed on a card row and nowhere under a birth label,
     * is no date of birth ({@code CardRowDates}).
     */
    public static final String CARD_ROW_DATE = "securedoc.detection.card-row-date.enabled";
    public static final String CARD_ROW_DATE_DEFAULT = "false";
    public static final String CARD_ROW_DATE_VALUE = "${" + CARD_ROW_DATE + ":" + CARD_ROW_DATE_DEFAULT + "}";

    /** W10 (ts1w-33): the own-label rule's shape test takes a Washington licence's form (the AI's proposals of it). */
    public static final String WASHINGTON_LICENCE = "securedoc.detection.washington-licence.enabled";
    public static final String WASHINGTON_LICENCE_DEFAULT = "false";
    public static final String WASHINGTON_LICENCE_VALUE = "${" + WASHINGTON_LICENCE + ":" + WASHINGTON_LICENCE_DEFAULT + "}";

    /** W10 (ts1w-05): a date of birth whose 2-digit year reads into the future is of the century before. */
    public static final String TWO_DIGIT_BIRTH_YEAR = "securedoc.detection.two-digit-birth-year.enabled";
    public static final String TWO_DIGIT_BIRTH_YEAR_DEFAULT = "false";
    public static final String TWO_DIGIT_BIRTH_YEAR_VALUE = "${" + TWO_DIGIT_BIRTH_YEAR + ":" + TWO_DIGIT_BIRTH_YEAR_DEFAULT + "}";

    /** W10 (ts1w-48): a vision card item read as a masked card, its box on no valid card, is the masked card (dropped). */
    public static final String MASKED_CARD_OWN_TEXT = "securedoc.detection.masked-card-own-text.enabled";
    public static final String MASKED_CARD_OWN_TEXT_DEFAULT = "false";
    public static final String MASKED_CARD_OWN_TEXT_VALUE = "${" + MASKED_CARD_OWN_TEXT + ":" + MASKED_CARD_OWN_TEXT_DEFAULT + "}";

    /** W10 (ts1w-25): the OCR field guard takes a run of marks ("SSN#:") as one delimiter. */
    public static final String FIELD_LABEL_DOUBLE_MARK = "securedoc.detection.field-label-double-mark.enabled";
    public static final String FIELD_LABEL_DOUBLE_MARK_DEFAULT = "false";
    public static final String FIELD_LABEL_DOUBLE_MARK_VALUE = "${" + FIELD_LABEL_DOUBLE_MARK + ":" + FIELD_LABEL_DOUBLE_MARK_DEFAULT + "}";

    /** W10 (ts1w-25): a held vision card whose box digits pass the check and agree with the model's reading is covered. */
    public static final String CARD_DIGITS_AGREE = "securedoc.detection.card-digits-agree.enabled";
    public static final String CARD_DIGITS_AGREE_DEFAULT = "false";
    public static final String CARD_DIGITS_AGREE_VALUE = "${" + CARD_DIGITS_AGREE + ":" + CARD_DIGITS_AGREE_DEFAULT + "}";

    /** W10 (ts1w-05): an AI or vision card proposal gets card-context-words' step (a card word within two lines). */
    public static final String CARD_CONTEXT_PROPOSALS = "securedoc.detection.card-context-proposals.enabled";
    public static final String CARD_CONTEXT_PROPOSALS_DEFAULT = "false";
    public static final String CARD_CONTEXT_PROPOSALS_VALUE = "${" + CARD_CONTEXT_PROPOSALS + ":" + CARD_CONTEXT_PROPOSALS_DEFAULT + "}";

    /** W10 (owner 14 Dec 14:30): a held SSN-shaped value is let go only on the text AI's checked quote naming a business number. */
    public static final String SSN_NAMED_KIND_QUOTE = "securedoc.detection.ssn-named-kind-quote.enabled";
    public static final String SSN_NAMED_KIND_QUOTE_DEFAULT = "false";
    public static final String SSN_NAMED_KIND_QUOTE_VALUE = "${" + SSN_NAMED_KIND_QUOTE + ":" + SSN_NAMED_KIND_QUOTE_DEFAULT + "}";

    /** W10 (ts1w-13): a label followed in its cell by its field's word ("DL State", "Licence Class") labels no number. */
    public static final String LABEL_FIELD_WORD = "securedoc.detection.label-field-word.enabled";
    public static final String LABEL_FIELD_WORD_DEFAULT = "false";
    public static final String LABEL_FIELD_WORD_VALUE = "${" + LABEL_FIELD_WORD + ":" + LABEL_FIELD_WORD_DEFAULT + "}";

    /** W10 (ts1w-02): one stray letter left of a wrapped value ("DL" ending the line above) does not stop wrapped-label. */
    public static final String WRAPPED_LABEL_STRAY_LETTER = "securedoc.detection.wrapped-label-stray-letter.enabled";
    public static final String WRAPPED_LABEL_STRAY_LETTER_DEFAULT = "false";
    public static final String WRAPPED_LABEL_STRAY_LETTER_VALUE = "${" + WRAPPED_LABEL_STRAY_LETTER + ":" + WRAPPED_LABEL_STRAY_LETTER_DEFAULT + "}";
    /** W10 (ts1w-13 NV): a value printed turned takes no wrapped label from the line above (acts with wrapped-label on). */
    public static final String WRAPPED_LABEL_UPRIGHT_ONLY = "securedoc.detection.wrapped-label-upright-only.enabled";
    public static final String WRAPPED_LABEL_UPRIGHT_ONLY_DEFAULT = "false";
    public static final String WRAPPED_LABEL_UPRIGHT_ONLY_VALUE = "${" + WRAPPED_LABEL_UPRIGHT_ONLY + ":" + WRAPPED_LABEL_UPRIGHT_ONLY_DEFAULT + "}";

    /** W10 (ts1w-13): a merged card's box is kept as wide as the reader's card words, not the wider vision box. */
    public static final String VISION_CARD_BOX_TRIM = "securedoc.detection.vision-card-box-trim.enabled";
    public static final String VISION_CARD_BOX_TRIM_DEFAULT = "false";
    public static final String VISION_CARD_BOX_TRIM_VALUE = "${" + VISION_CARD_BOX_TRIM + ":" + VISION_CARD_BOX_TRIM_DEFAULT + "}";

    /** W10 (ts1w-39): a word of letters joined by hyphens ("Social-Security") is read as its parts for labels. */
    public static final String HYPHEN_LABEL_WORDS = "securedoc.detection.hyphen-label-words.enabled";
    public static final String HYPHEN_LABEL_WORDS_DEFAULT = "false";
    public static final String HYPHEN_LABEL_WORDS_VALUE = "${" + HYPHEN_LABEL_WORDS + ":" + HYPHEN_LABEL_WORDS_DEFAULT + "}";

    /** W10 (3b): the burn writes a turned OCR word turned in the finished page's hidden text. */
    public static final String BURN_TURNED_WORDS = "securedoc.redaction.burn-turned-words.enabled";
    public static final String BURN_TURNED_WORDS_DEFAULT = "false";
    public static final String BURN_TURNED_WORDS_VALUE = "${" + BURN_TURNED_WORDS + ":" + BURN_TURNED_WORDS_DEFAULT + "}";

    /** Check 1 cause 1 B (design chat 15 Dec 00:17): a card number's run ends before a date's slash ("card, then MM/YY"). */
    public static final String CARD_STOPS_AT_DATE = "securedoc.detection.card-stops-at-date.enabled";
    public static final String CARD_STOPS_AT_DATE_DEFAULT = "false";
    public static final String CARD_STOPS_AT_DATE_VALUE = "${" + CARD_STOPS_AT_DATE + ":" + CARD_STOPS_AT_DATE_DEFAULT + "}";

    /** Check 1 cause 1 A (design chat 15 Dec 00:17): two labels printed as one phrase: its last word (the head) names it. */
    public static final String LABEL_PHRASE_HEAD = "securedoc.detection.label-phrase-head.enabled";
    public static final String LABEL_PHRASE_HEAD_DEFAULT = "false";
    public static final String LABEL_PHRASE_HEAD_VALUE = "${" + LABEL_PHRASE_HEAD + ":" + LABEL_PHRASE_HEAD_DEFAULT + "}";

    /** Check 1 cause 3 (design chat 15 Dec 00:47): "SSNE", "SSNI", "SSNNO": a short label with its "#" or "No" misread. */
    public static final String LABEL_HASH_MISREAD = "securedoc.detection.label-hash-misread.enabled";
    public static final String LABEL_HASH_MISREAD_DEFAULT = "false";
    public static final String LABEL_HASH_MISREAD_VALUE = "${" + LABEL_HASH_MISREAD + ":" + LABEL_HASH_MISREAD_DEFAULT + "}";

    /** Check 1, B's Lambda case (design chat 15 Dec 01:47): a lone look-alike glyph at a card run's end is a border, not a digit. */
    public static final String CARD_BORDER_BAR = "securedoc.detection.card-border-bar.enabled";
    public static final String CARD_BORDER_BAR_DEFAULT = "false";
    public static final String CARD_BORDER_BAR_VALUE = "${" + CARD_BORDER_BAR + ":" + CARD_BORDER_BAR_DEFAULT + "}";

    /** Check 1 cause 4 (design chat 15 Dec 01:47): only a value near a label spends it (acts with spent-label). */
    public static final String SPENT_LABEL_NEAR = "securedoc.detection.spent-label-near.enabled";
    public static final String SPENT_LABEL_NEAR_DEFAULT = "false";
    public static final String SPENT_LABEL_NEAR_VALUE = "${" + SPENT_LABEL_NEAR + ":" + SPENT_LABEL_NEAR_DEFAULT + "}";

    /** Check 1, work10c leak (design chat 15 Dec 04:27): a licence-like value in no known state format, under its own licence label, goes to a person. */
    public static final String LICENCE_ANY_FORMAT = "securedoc.detection.licence-any-format.enabled";
    public static final String LICENCE_ANY_FORMAT_DEFAULT = "false";
    public static final String LICENCE_ANY_FORMAT_VALUE = "${" + LICENCE_ANY_FORMAT + ":" + LICENCE_ANY_FORMAT_DEFAULT + "}";

    /** Check 1, work10c cause 2 (design chat 15 Dec 06:03): in the final check, a find step's cover beside a label spends it. */
    public static final String FINAL_COVER_SPENDS = "securedoc.detection.final-cover-spends.enabled";
    public static final String FINAL_COVER_SPENDS_DEFAULT = "false";
    public static final String FINAL_COVER_SPENDS_VALUE = "${" + FINAL_COVER_SPENDS + ":" + FINAL_COVER_SPENDS_DEFAULT + "}";

    /** Check 1, work10c cause 4 (design chat 15 Dec 06:03): a card run broken by a stray "." or "," after a group, under a card label. */
    public static final String CARD_STRAY_DOT = "securedoc.detection.card-stray-dot.enabled";
    public static final String CARD_STRAY_DOT_DEFAULT = "false";
    public static final String CARD_STRAY_DOT_VALUE = "${" + CARD_STRAY_DOT + ":" + CARD_STRAY_DOT_DEFAULT + "}";

    /** Check 1 phase 1 (design chat 15 Dec 08:24): a run of label words is one label named by its head (find step only). */
    public static final String LABEL_GRAMMAR = "securedoc.detection.label-grammar.enabled";
    public static final String LABEL_GRAMMAR_DEFAULT = "false";
    public static final String LABEL_GRAMMAR_VALUE = "${" + LABEL_GRAMMAR + ":" + LABEL_GRAMMAR_DEFAULT + "}";

    /**
     * Check 1 phase 1 (C's look 15 Dec 10:00, after work10e run 1's ts1w-58 wrong cover): {@code label-grammar} on with
     * {@code label-phrase-head} off is refused at start. The grammar replaces phrase-head only in the find step; the final
     * check still reads labels with phrase-head, so without it the final check loses a17's reading. Fail-closed: the
     * service does not start, as with 0295's refused regions value.
     *
     * @throws IllegalStateException for that combination
     */
    public static void requireCheckOneProfile(boolean labelGrammar, boolean labelPhraseHead) {
        if (labelGrammar && !labelPhraseHead) {
            throw new IllegalStateException(LABEL_GRAMMAR + "=true needs " + LABEL_PHRASE_HEAD
                    + "=true: the final check still reads labels with the phrase head (labelGrammar=on labelPhraseHead=off is invalid)");
        }
    }

    /** Check 1 phase 1, row 2 (C's should 1): a rule-out word before an own head is set aside (with label-grammar). */
    public static final String LABEL_GRAMMAR_MODIFIER_ASIDE = "securedoc.detection.label-grammar-modifier-aside.enabled";
    public static final String LABEL_GRAMMAR_MODIFIER_ASIDE_DEFAULT = "false";
    public static final String LABEL_GRAMMAR_MODIFIER_ASIDE_VALUE = "${" + LABEL_GRAMMAR_MODIFIER_ASIDE + ":"
            + LABEL_GRAMMAR_MODIFIER_ASIDE_DEFAULT + "}";

    /** Check 1 phase 1: the language pack's misread table for short labels, right before a value only (find step only). */
    public static final String LABEL_MISREAD_TABLE = "securedoc.detection.label-misread-table.enabled";
    public static final String LABEL_MISREAD_TABLE_DEFAULT = "false";
    public static final String LABEL_MISREAD_TABLE_VALUE = "${" + LABEL_MISREAD_TABLE + ":" + LABEL_MISREAD_TABLE_DEFAULT + "}";

    /** Task 0313 (b): a date's role decides its kind. */
    public static final String DATE_ROLE = "securedoc.detection.date-role.enabled";
    public static final String DATE_ROLE_DEFAULT = "false";
    public static final String DATE_ROLE_VALUE = "${" + DATE_ROLE + ":" + DATE_ROLE_DEFAULT + "}";

    /** Task 0325: a date of birth takes its label only from its own place. */
    public static final String DATE_OF_BIRTH_PLACE = "securedoc.detection.date-of-birth-place.enabled";
    public static final String DATE_OF_BIRTH_PLACE_DEFAULT = "false";
    public static final String DATE_OF_BIRTH_PLACE_VALUE =
            "${" + DATE_OF_BIRTH_PLACE + ":" + DATE_OF_BIRTH_PLACE_DEFAULT + "}";

    /** Task 0368: a label after the value on its row is the value's only when it is near. */
    public static final String NEAR_LABEL_AFTER = "securedoc.detection.near-label-after.enabled";
    public static final String NEAR_LABEL_AFTER_DEFAULT = "false";
    public static final String NEAR_LABEL_AFTER_VALUE = "${" + NEAR_LABEL_AFTER + ":" + NEAR_LABEL_AFTER_DEFAULT + "}";

    /** Task 0387: a label of another kind far left of the value yields to the value's own label right above it. */
    public static final String NEAR_LABEL_BEFORE = "securedoc.detection.near-label-before.enabled";
    public static final String NEAR_LABEL_BEFORE_DEFAULT = "false";
    public static final String NEAR_LABEL_BEFORE_VALUE = "${" + NEAR_LABEL_BEFORE + ":" + NEAR_LABEL_BEFORE_DEFAULT + "}";

    /** Task 0387 part 2: a value starting its line takes its own kind's label ending the line above (wrapped text). */
    public static final String WRAPPED_LABEL = "securedoc.detection.wrapped-label.enabled";
    public static final String WRAPPED_LABEL_DEFAULT = "false";
    public static final String WRAPPED_LABEL_VALUE = "${" + WRAPPED_LABEL + ":" + WRAPPED_LABEL_DEFAULT + "}";

    /**
     * W10 (design chat 11:52), spent labels: a label that owns a value on its own row labels no other row, and the final
     * check reads the page before as the original, so a label whose value was covered does not cross a page.
     */
    public static final String SPENT_LABEL = "securedoc.detection.spent-label.enabled";
    public static final String SPENT_LABEL_DEFAULT = "false";
    public static final String SPENT_LABEL_VALUE = "${" + SPENT_LABEL + ":" + SPENT_LABEL_DEFAULT + "}";

    /** Task 0344: card and routing numbers proven by their checksum in vision's reading. */
    public static final String CHECKSUM_RUN = "securedoc.detection.checksum-run.enabled";
    public static final String CHECKSUM_RUN_DEFAULT = "false";
    public static final String CHECKSUM_RUN_VALUE = "${" + CHECKSUM_RUN + ":" + CHECKSUM_RUN_DEFAULT + "}";

    /**
     * Task 0358 (trial): each page's turned lines (a note printed sideways in a margin) are read and added after its text,
     * so Find reads them as any line.
     */
    public static final String SIDEWAYS_TEXT = "securedoc.detection.sideways-text.enabled";
    public static final String SIDEWAYS_TEXT_DEFAULT = "false";
    public static final String SIDEWAYS_TEXT_VALUE = "${" + SIDEWAYS_TEXT + ":" + SIDEWAYS_TEXT_DEFAULT + "}";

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

    /** Owner 14 Dec 08:51 (design chat 09:10): every identity document's page goes to a person (default on). */
    public static final String ID_PAGES_TO_PERSON = "securedoc.detection.id-pages-to-person.enabled";
    public static final String ID_PAGES_TO_PERSON_DEFAULT = "true";
    public static final String ID_PAGES_TO_PERSON_VALUE = "${" + ID_PAGES_TO_PERSON + ":" + ID_PAGES_TO_PERSON_DEFAULT + "}";

    /** Task 0279: the own-label rule's spaced licence candidates. */
    public static final String SPACED_LICENCE = "securedoc.detection.own-label.spaced-licence";
    public static final String SPACED_LICENCE_DEFAULT = "true";
    public static final String SPACED_LICENCE_VALUE = "${" + SPACED_LICENCE + ":" + SPACED_LICENCE_DEFAULT + "}";

    /** Task 0316 (LV-077): pages read clean before review and unchanged are not read again. */
    public static final String BEFORE_REVIEW_READING = "securedoc.redaction.before-review-reading.enabled";
    public static final String BEFORE_REVIEW_READING_DEFAULT = "false";
    public static final String BEFORE_REVIEW_READING_VALUE =
            "${" + BEFORE_REVIEW_READING + ":" + BEFORE_REVIEW_READING_DEFAULT + "}";

    /**
     * Owner guardrail 14 Dec 15:52 (partial-page hold): after review, the final check reads every picture page again
     * before the finished file is kept, the pages a person finished included; the before-review reuse is not used.
     */
    public static final String FINAL_CHECK_EVERY_PAGE = "securedoc.redaction.final-check-every-page.enabled";
    public static final String FINAL_CHECK_EVERY_PAGE_DEFAULT = "false";
    public static final String FINAL_CHECK_EVERY_PAGE_VALUE =
            "${" + FINAL_CHECK_EVERY_PAGE + ":" + FINAL_CHECK_EVERY_PAGE_DEFAULT + "}";

    /** Task 0328: a turned copy of a covered value is covered too. */
    public static final String TURNED_LINE_COPIES = "securedoc.redaction.turned-line-copies.enabled";
    public static final String TURNED_LINE_COPIES_DEFAULT = "false";
    public static final String TURNED_LINE_COPIES_VALUE =
            "${" + TURNED_LINE_COPIES + ":" + TURNED_LINE_COPIES_DEFAULT + "}";

    /**
     * Task 0390: in a confirmed machine-readable zone, the document-number field counts as covered only where a cover
     * really holds it (its kind on); with that kind off, the final check reads it as the zone's own position (0323).
     */
    public static final String ZONE_ROW_GUARD = "securedoc.redaction.zone-row-guard.enabled";
    public static final String ZONE_ROW_GUARD_DEFAULT = "false";
    public static final String ZONE_ROW_GUARD_VALUE = "${" + ZONE_ROW_GUARD + ":" + ZONE_ROW_GUARD_DEFAULT + "}";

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

    /**
     * Task 0398: the zone check's OCR-tolerant reading also repairs a letter read at a check digit's place, fillers
     * dropped before a line's last check digit, and a TD2/TD3 first line's dropped end fillers; every check digit must
     * still pass. Read once at startup into {@code MrzZone.repair}, for detection and the checks alike.
     */
    public static final String MRZ_ZONE_REPAIR = "securedoc.detection.mrz-zone-repair.enabled";
    public static final String MRZ_ZONE_REPAIR_DEFAULT = "false";
    public static final String MRZ_ZONE_REPAIR_VALUE = "${" + MRZ_ZONE_REPAIR + ":" + MRZ_ZONE_REPAIR_DEFAULT + "}";

    /**
     * Task 0395 (group A): before the burn, each run of the standard reading's words equal to a value covered on its page
     * is covered too; the check of the redacted copy runs after, unchanged.
     */
    public static final String SAME_PAGE_COPIES = "securedoc.redaction.same-page-copies.enabled";
    public static final String SAME_PAGE_COPIES_DEFAULT = "false";
    public static final String SAME_PAGE_COPIES_VALUE = "${" + SAME_PAGE_COPIES + ":" + SAME_PAGE_COPIES_DEFAULT + "}";

    /**
     * T41 (design chat 14 Dec 20:03): the vision model's other names for an asked kind (CVC, CVV2, CID ... for CVV) are
     * read as that kind, and AMOUNT and REWARDS_MEMBER_NO as naming nothing sensitive, so they no longer leave the page
     * "incomplete" (ITEM_NOT_PLACED).
     */
    public static final String VISION_OTHER_NAMES = "securedoc.detection.vision-other-names.enabled";
    public static final String VISION_OTHER_NAMES_DEFAULT = "false";
    public static final String VISION_OTHER_NAMES_VALUE = "${" + VISION_OTHER_NAMES + ":" + VISION_OTHER_NAMES_DEFAULT + "}";

    /** T37 (design chat 14 Dec 19:27): a card cover along a sloping line is turned with it (TurnedCardCovers). */
    public static final String TURNED_CARD_COVERS = "securedoc.redaction.turned-card-covers.enabled";
    public static final String TURNED_CARD_COVERS_DEFAULT = "false";
    public static final String TURNED_CARD_COVERS_VALUE = "${" + TURNED_CARD_COVERS + ":" + TURNED_CARD_COVERS_DEFAULT + "}";

    private DetectionSettings() {
    }
}
