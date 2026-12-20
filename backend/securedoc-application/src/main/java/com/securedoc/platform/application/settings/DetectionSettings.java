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

    /** An account number printed in digit groups with single spaces is a candidate under its own label. */
    public static final String SPACED_ACCOUNT = "securedoc.detection.spaced-account.enabled";
    public static final String SPACED_ACCOUNT_DEFAULT = "true";
    public static final String SPACED_ACCOUNT_VALUE = "${" + SPACED_ACCOUNT + ":" + SPACED_ACCOUNT_DEFAULT + "}";
    /** An account number with letters among its digits ("CHK-4402917730") is a candidate under its own label. */
    public static final String ACCOUNT_WITH_LETTERS = "securedoc.detection.account-with-letters.enabled";
    public static final String ACCOUNT_WITH_LETTERS_DEFAULT = "true";
    public static final String ACCOUNT_WITH_LETTERS_VALUE = "${" + ACCOUNT_WITH_LETTERS + ":" + ACCOUNT_WITH_LETTERS_DEFAULT + "}";

    /** W10 (ts1w-33): the own-label rule's shape test takes a Washington licence's form (the AI's proposals of it). */
    public static final String WASHINGTON_LICENCE = "securedoc.detection.washington-licence.enabled";
    public static final String WASHINGTON_LICENCE_DEFAULT = "false";
    public static final String WASHINGTON_LICENCE_VALUE = "${" + WASHINGTON_LICENCE + ":" + WASHINGTON_LICENCE_DEFAULT + "}";

    /** W10 (ts1w-05): a date of birth whose 2-digit year reads into the future is of the century before. */
    public static final String TWO_DIGIT_BIRTH_YEAR = "securedoc.detection.two-digit-birth-year.enabled";
    public static final String TWO_DIGIT_BIRTH_YEAR_DEFAULT = "false";
    public static final String TWO_DIGIT_BIRTH_YEAR_VALUE = "${" + TWO_DIGIT_BIRTH_YEAR + ":" + TWO_DIGIT_BIRTH_YEAR_DEFAULT + "}";

    /** A vision item held for a person covers the whole value its box reaches, as a covered one does. */
    public static final String HELD_COVER_WHOLE_VALUE = "securedoc.detection.held-cover-whole-value.enabled";
    public static final String HELD_COVER_WHOLE_VALUE_DEFAULT = "true";
    public static final String HELD_COVER_WHOLE_VALUE_VALUE = "${" + HELD_COVER_WHOLE_VALUE + ":" + HELD_COVER_WHOLE_VALUE_DEFAULT + "}";
    /** A held vision box on its label's letters only also takes in the row's value of the item's kind (default on). */
    public static final String HELD_BOX_ONTO_ROW_VALUE = "securedoc.detection.held-box-onto-row-value.enabled";
    public static final String HELD_BOX_ONTO_ROW_VALUE_DEFAULT = "true";
    public static final String HELD_BOX_ONTO_ROW_VALUE_VALUE = "${" + HELD_BOX_ONTO_ROW_VALUE + ":" + HELD_BOX_ONTO_ROW_VALUE_DEFAULT + "}";

    /**
     * A vision value read under its own label whose box words differ from it only by look-alike or unknown characters in
     * its digit places goes to a person instead of being dropped (general cause: OCR misread the digits a shape needs).
     */
    public static final String LOOK_ALIKE_DIGITS_TO_PERSON = "securedoc.detection.look-alike-digits-to-person.enabled";
    public static final String LOOK_ALIKE_DIGITS_TO_PERSON_DEFAULT = "true";
    public static final String LOOK_ALIKE_DIGITS_TO_PERSON_VALUE = "${" + LOOK_ALIKE_DIGITS_TO_PERSON + ":" + LOOK_ALIKE_DIGITS_TO_PERSON_DEFAULT + "}";
    /** A lone mark between two parts of a labelled value (a misread separator) is part of the value. */
    public static final String VALUE_ACROSS_MARKS = "securedoc.detection.value-across-marks.enabled";
    public static final String VALUE_ACROSS_MARKS_DEFAULT = "true";
    public static final String VALUE_ACROSS_MARKS_VALUE = "${" + VALUE_ACROSS_MARKS + ":" + VALUE_ACROSS_MARKS_DEFAULT + "}";
    /** An identity document's ways of writing a date of birth: a slash-glued label of several languages, "DD MM YYYY". */
    public static final String ID_DATE_FORMS = "securedoc.detection.id-date-forms.enabled";
    public static final String ID_DATE_FORMS_DEFAULT = "true";
    public static final String ID_DATE_FORMS_VALUE = "${" + ID_DATE_FORMS + ":" + ID_DATE_FORMS_DEFAULT + "}";
    /** A label glued to its value by a colon or semicolon with no space ("CVV2:482") is read as label and value. */
    public static final String GLUED_LABEL_VALUE = "securedoc.detection.glued-label-value.enabled";
    public static final String GLUED_LABEL_VALUE_DEFAULT = "true";
    public static final String GLUED_LABEL_VALUE_VALUE = "${" + GLUED_LABEL_VALUE + ":" + GLUED_LABEL_VALUE_DEFAULT + "}";
    /** A value after a bare number word ("NO.") takes its kind from the page's title ("OPERATOR LICENSE"). */
    public static final String TITLE_NUMBER = "securedoc.detection.title-number.enabled";
    public static final String TITLE_NUMBER_DEFAULT = "true";
    public static final String TITLE_NUMBER_VALUE = "${" + TITLE_NUMBER + ":" + TITLE_NUMBER_DEFAULT + "}";
    /** On a page titled as a driving licence, a bare "LIC" or "LICENSE" labels the licence number. */
    public static final String LICENCE_WORD_ON_LICENCE = "securedoc.detection.licence-word-on-licence.enabled";
    public static final String LICENCE_WORD_ON_LICENCE_DEFAULT = "true";
    public static final String LICENCE_WORD_ON_LICENCE_VALUE = "${" + LICENCE_WORD_ON_LICENCE + ":" + LICENCE_WORD_ON_LICENCE_DEFAULT + "}";
    /** On a page titled as a driving licence, a field's number vouches for its short label read one letter off. */
    public static final String FIELD_NUMBER_VOUCHES = "securedoc.detection.field-number-vouches.enabled";
    public static final String FIELD_NUMBER_VOUCHES_DEFAULT = "true";
    public static final String FIELD_NUMBER_VOUCHES_VALUE = "${" + FIELD_NUMBER_VOUCHES + ":" + FIELD_NUMBER_VOUCHES_DEFAULT + "}";
    /** An SSN's last four as running text wraps and words it: "ending with", the four on the next line. */
    public static final String LAST_FOUR_FORMS = "securedoc.detection.last-four-forms.enabled";
    public static final String LAST_FOUR_FORMS_DEFAULT = "true";
    public static final String LAST_FOUR_FORMS_VALUE = "${" + LAST_FOUR_FORMS + ":" + LAST_FOUR_FORMS_DEFAULT + "}";

    /** W10 (ts1w-48): a vision card item read as a masked card, its box on no valid card, is the masked card (dropped). */
    public static final String MASKED_CARD_OWN_TEXT = "securedoc.detection.masked-card-own-text.enabled";
    public static final String MASKED_CARD_OWN_TEXT_DEFAULT = "false";
    public static final String MASKED_CARD_OWN_TEXT_VALUE = "${" + MASKED_CARD_OWN_TEXT + ":" + MASKED_CARD_OWN_TEXT_DEFAULT + "}";

    /** W10 (ts1w-25): a held vision card whose box digits pass the check and agree with the model's reading is covered. */
    public static final String CARD_DIGITS_AGREE = "securedoc.detection.card-digits-agree.enabled";
    public static final String CARD_DIGITS_AGREE_DEFAULT = "false";
    public static final String CARD_DIGITS_AGREE_VALUE = "${" + CARD_DIGITS_AGREE + ":" + CARD_DIGITS_AGREE_DEFAULT + "}";

    /** W10 (ts1w-05): an AI or vision card proposal gets card-context-words' step (a card word within two lines). */
    public static final String CARD_CONTEXT_PROPOSALS = "securedoc.detection.card-context-proposals.enabled";
    public static final String CARD_CONTEXT_PROPOSALS_DEFAULT = "false";
    public static final String CARD_CONTEXT_PROPOSALS_VALUE = "${" + CARD_CONTEXT_PROPOSALS + ":" + CARD_CONTEXT_PROPOSALS_DEFAULT + "}";

    /** A date written day, month's name, year with "-" or "." between them ("01-SEP-1941") is read as a date. */
    public static final String MONTH_NAME_DASH_DATE = "securedoc.detection.month-name-dash-date.enabled";
    public static final String MONTH_NAME_DASH_DATE_DEFAULT = "true";
    public static final String MONTH_NAME_DASH_DATE_VALUE = "${" + MONTH_NAME_DASH_DATE + ":" + MONTH_NAME_DASH_DATE_DEFAULT + "}";
    /** A score model's number between a credit score label and the score ("FICO 2 696") is part of the label. */
    public static final String SCORE_MODEL_NUMBER = "securedoc.detection.score-model-number.enabled";
    public static final String SCORE_MODEL_NUMBER_DEFAULT = "true";
    public static final String SCORE_MODEL_NUMBER_VALUE = "${" + SCORE_MODEL_NUMBER + ":" + SCORE_MODEL_NUMBER_DEFAULT + "}";
    /** A field's caption (its label alone on its line) with no value read beside or under it goes to a person. */
    public static final String CAPTION_VALUE_NOT_READ = "securedoc.detection.caption-value-not-read.enabled";
    public static final String CAPTION_VALUE_NOT_READ_DEFAULT = "true";
    public static final String CAPTION_VALUE_NOT_READ_VALUE = "${" + CAPTION_VALUE_NOT_READ + ":" + CAPTION_VALUE_NOT_READ_DEFAULT + "}";
    /** An ID number of a format the shape rules don't know, read alike by two readers, goes to a person, never dropped. */
    public static final String ID_TWO_READERS = "securedoc.detection.id-two-readers.enabled";
    public static final String ID_TWO_READERS_DEFAULT = "true";
    public static final String ID_TWO_READERS_VALUE = "${" + ID_TWO_READERS + ":" + ID_TWO_READERS_DEFAULT + "}";
    /** The final check lets go a picture date of birth that its page's own label gives another meaning (a wire or debit date). */
    public static final String FINAL_CHECK_OTHER_DATE = "securedoc.detection.final-check-other-date.enabled";
    public static final String FINAL_CHECK_OTHER_DATE_DEFAULT = "true";
    public static final String FINAL_CHECK_OTHER_DATE_VALUE = "${" + FINAL_CHECK_OTHER_DATE + ":" + FINAL_CHECK_OTHER_DATE_DEFAULT + "}";

    /** W10 (owner 14 Dec 14:30): a held SSN-shaped value is let go only on the text AI's checked quote naming a business number. */
    public static final String SSN_NAMED_KIND_QUOTE = "securedoc.detection.ssn-named-kind-quote.enabled";
    public static final String SSN_NAMED_KIND_QUOTE_DEFAULT = "false";
    public static final String SSN_NAMED_KIND_QUOTE_VALUE = "${" + SSN_NAMED_KIND_QUOTE + ":" + SSN_NAMED_KIND_QUOTE_DEFAULT + "}";

    /** W10 (ts1w-13): a merged card's box is kept as wide as the reader's card words, not the wider vision box. */
    public static final String VISION_CARD_BOX_TRIM = "securedoc.detection.vision-card-box-trim.enabled";
    public static final String VISION_CARD_BOX_TRIM_DEFAULT = "false";
    public static final String VISION_CARD_BOX_TRIM_VALUE = "${" + VISION_CARD_BOX_TRIM + ":" + VISION_CARD_BOX_TRIM_DEFAULT + "}";

    /** W10 (3b): the burn writes a turned OCR word turned in the finished page's hidden text. */
    public static final String BURN_TURNED_WORDS = "securedoc.redaction.burn-turned-words.enabled";
    public static final String BURN_TURNED_WORDS_DEFAULT = "false";
    public static final String BURN_TURNED_WORDS_VALUE = "${" + BURN_TURNED_WORDS + ":" + BURN_TURNED_WORDS_DEFAULT + "}";

    /** Check 1 cause 1 B (design chat 15 Dec 00:17): a card number's run ends before a date's slash ("card, then MM/YY"). */
    public static final String CARD_STOPS_AT_DATE = "securedoc.detection.card-stops-at-date.enabled";
    public static final String CARD_STOPS_AT_DATE_DEFAULT = "false";
    public static final String CARD_STOPS_AT_DATE_VALUE = "${" + CARD_STOPS_AT_DATE + ":" + CARD_STOPS_AT_DATE_DEFAULT + "}";

    /** Check 1, B's Lambda case (design chat 15 Dec 01:47): a lone look-alike glyph at a card run's end is a border, not a digit. */
    public static final String CARD_BORDER_BAR = "securedoc.detection.card-border-bar.enabled";
    public static final String CARD_BORDER_BAR_DEFAULT = "false";
    public static final String CARD_BORDER_BAR_VALUE = "${" + CARD_BORDER_BAR + ":" + CARD_BORDER_BAR_DEFAULT + "}";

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

    /** A licence written with a dash after its leading letters, under a licence label. */
    public static final String LICENCE_LETTER_DASH = "securedoc.detection.licence-letter-dash.enabled";
    public static final String LICENCE_LETTER_DASH_DEFAULT = "true";
    public static final String LICENCE_LETTER_DASH_VALUE = "${" + LICENCE_LETTER_DASH + ":" + LICENCE_LETTER_DASH_DEFAULT + "}";

    /** Only a caption above a value outranks the value's own row label, never a title. */
    public static final String ABOVE_CAPTION_ONLY = "securedoc.detection.above-caption-only.enabled";
    public static final String ABOVE_CAPTION_ONLY_DEFAULT = "true";
    public static final String ABOVE_CAPTION_ONLY_VALUE = "${" + ABOVE_CAPTION_ONLY + ":" + ABOVE_CAPTION_ONLY_DEFAULT + "}";

    /** One stray mark (". : , '") inside a card or SSN run, under its own label; replaces card-stray-dot when on. */
    public static final String STRAY_MARK = "securedoc.detection.stray-mark.enabled";
    public static final String STRAY_MARK_DEFAULT = "true";
    public static final String STRAY_MARK_VALUE = "${" + STRAY_MARK + ":" + STRAY_MARK_DEFAULT + "}";

    /** A stray ":" or "." OCR glued after a birth date's month word. */
    public static final String DATE_STRAY_MARK = "securedoc.detection.date-stray-mark.enabled";
    public static final String DATE_STRAY_MARK_DEFAULT = "true";
    public static final String DATE_STRAY_MARK_VALUE = "${" + DATE_STRAY_MARK + ":" + DATE_STRAY_MARK_DEFAULT + "}";

    /** A card run never joins digits across a column gap: two fields side by side are two values. */
    public static final String CARD_COLUMN_GAP = "securedoc.detection.card-column-gap.enabled";
    public static final String CARD_COLUMN_GAP_DEFAULT = "false";
    public static final String CARD_COLUMN_GAP_VALUE = "${" + CARD_COLUMN_GAP + ":" + CARD_COLUMN_GAP_DEFAULT + "}";

    /** Task 0313 (b): a date's role decides its kind. */
    public static final String DATE_ROLE = "securedoc.detection.date-role.enabled";
    public static final String DATE_ROLE_DEFAULT = "false";
    public static final String DATE_ROLE_VALUE = "${" + DATE_ROLE + ":" + DATE_ROLE_DEFAULT + "}";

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

    /** Where a rule covers a value, an AI hold at the same place never replaces the cover (default on). */
    public static final String MERGE_KEEPS_COVER = "securedoc.detection.merge-keeps-cover.enabled";
    public static final String MERGE_KEEPS_COVER_DEFAULT = "true";
    public static final String MERGE_KEEPS_COVER_VALUE = "${" + MERGE_KEEPS_COVER + ":" + MERGE_KEEPS_COVER_DEFAULT + "}";
    /** A header word of a kind over a column labels the values under it (default on). */
    public static final String COLUMN_HEADER_WORDS = "securedoc.detection.column-header-words.enabled";
    public static final String COLUMN_HEADER_WORDS_DEFAULT = "true";
    public static final String COLUMN_HEADER_WORDS_VALUE = "${" + COLUMN_HEADER_WORDS + ":" + COLUMN_HEADER_WORDS_DEFAULT + "}";
    /** On a page that names credit scores, a score on a bureau's row or the line right under it is that bureau's. */
    public static final String SCORE_BY_ITS_BUREAU = "securedoc.detection.score-by-its-bureau.enabled";
    public static final String SCORE_BY_ITS_BUREAU_DEFAULT = "true";
    public static final String SCORE_BY_ITS_BUREAU_VALUE = "${" + SCORE_BY_ITS_BUREAU + ":" + SCORE_BY_ITS_BUREAU_DEFAULT + "}";
    /**
     * A row name misread with a digit for a look-alike letter still names its row, and a score with no label in the same
     * column as covered scores goes to a person (default off).
     */
    public static final String SCORE_COLUMN_ROWS = "securedoc.detection.score-column-rows.enabled";
    public static final String SCORE_COLUMN_ROWS_DEFAULT = "true";
    public static final String SCORE_COLUMN_ROWS_VALUE = "${" + SCORE_COLUMN_ROWS + ":" + SCORE_COLUMN_ROWS_DEFAULT + "}";
    /** A label word read with two narrow letters merged or one split ("CW2" for "CVV2", "Nurnber") still labels. */
    public static final String LETTER_PAIR_MISREADS = "securedoc.detection.letter-pair-misreads.enabled";
    public static final String LETTER_PAIR_MISREADS_DEFAULT = "true";
    public static final String LETTER_PAIR_MISREADS_VALUE = "${" + LETTER_PAIR_MISREADS + ":" + LETTER_PAIR_MISREADS_DEFAULT + "}";
    /** A vision box on letters only, its value's digits nowhere on the page, also sends the page to a person. */
    public static final String BOX_ON_LETTERS_TO_PERSON = "securedoc.detection.box-on-letters-to-person.enabled";
    public static final String BOX_ON_LETTERS_TO_PERSON_DEFAULT = "true";
    public static final String BOX_ON_LETTERS_TO_PERSON_VALUE = "${" + BOX_ON_LETTERS_TO_PERSON + ":" + BOX_ON_LETTERS_TO_PERSON_DEFAULT + "}";
    /** An AI value OCR misread is placed, for a person, on the row its context's neighbour line points to. */
    public static final String CONTEXT_ROW_PLACEMENT = "securedoc.detection.context-row-placement.enabled";
    public static final String CONTEXT_ROW_PLACEMENT_DEFAULT = "true";
    public static final String CONTEXT_ROW_PLACEMENT_VALUE = "${" + CONTEXT_ROW_PLACEMENT + ":" + CONTEXT_ROW_PLACEMENT_DEFAULT + "}";
    /** The caption over a value labels it when its own label stands one letter off among other words, as in a caption of several languages (default on). */
    public static final String LABEL_INSIDE_CAPTION = "securedoc.detection.label-inside-caption.enabled";
    public static final String LABEL_INSIDE_CAPTION_DEFAULT = "true";
    public static final String LABEL_INSIDE_CAPTION_VALUE = "${" + LABEL_INSIDE_CAPTION + ":" + LABEL_INSIDE_CAPTION_DEFAULT + "}";
    /** A label after the value that a slash joins to the label of another thing ("(Account / Contract)") is no proof alone: both labels stand and a person decides (default on). */
    public static final String SLASHED_LABEL_AFTER_VALUE = "securedoc.detection.slashed-label-after-value.enabled";
    public static final String SLASHED_LABEL_AFTER_VALUE_DEFAULT = "true";
    public static final String SLASHED_LABEL_AFTER_VALUE_VALUE = "${" + SLASHED_LABEL_AFTER_VALUE + ":" + SLASHED_LABEL_AFTER_VALUE_DEFAULT + "}";
    /** A page with text set at a slant (a stamp, a value written across the page) goes to a person (default on). */
    public static final String SLANTED_TEXT_TO_PERSON = "securedoc.detection.slanted-text-to-person.enabled";
    public static final String SLANTED_TEXT_TO_PERSON_DEFAULT = "true";
    public static final String SLANTED_TEXT_TO_PERSON_VALUE = "${" + SLANTED_TEXT_TO_PERSON + ":" + SLANTED_TEXT_TO_PERSON_DEFAULT + "}";
    /** A page the text reader read with a low mean word confidence goes to a person, whole page. */
    public static final String DOUBTFUL_READING_TO_PERSON = "securedoc.detection.doubtful-reading-to-person.enabled";
    public static final String DOUBTFUL_READING_TO_PERSON_DEFAULT = "true";
    public static final String DOUBTFUL_READING_TO_PERSON_VALUE = "${" + DOUBTFUL_READING_TO_PERSON + ":" + DOUBTFUL_READING_TO_PERSON_DEFAULT + "}";
    /** A scanned page with ink on it where the text reader read no words goes to a person, whole page. */
    public static final String INK_WITHOUT_WORDS_TO_PERSON = "securedoc.detection.ink-without-words-to-person.enabled";
    public static final String INK_WITHOUT_WORDS_TO_PERSON_DEFAULT = "true";
    public static final String INK_WITHOUT_WORDS_TO_PERSON_VALUE = "${" + INK_WITHOUT_WORDS_TO_PERSON + ":" + INK_WITHOUT_WORDS_TO_PERSON_DEFAULT + "}";
    /** A sideways margin line holding a long number no finder recognised goes to a person, boxed whole. */
    public static final String TURNED_DIGITS_TO_PERSON = "securedoc.detection.turned-digits-to-person.enabled";
    public static final String TURNED_DIGITS_TO_PERSON_DEFAULT = "true";
    public static final String TURNED_DIGITS_TO_PERSON_VALUE = "${" + TURNED_DIGITS_TO_PERSON + ":" + TURNED_DIGITS_TO_PERSON_DEFAULT + "}";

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
    public static final String FINAL_CHECK_EVERY_PAGE_DEFAULT = "true";
    public static final String FINAL_CHECK_EVERY_PAGE_VALUE =
            "${" + FINAL_CHECK_EVERY_PAGE + ":" + FINAL_CHECK_EVERY_PAGE_DEFAULT + "}";
    /**
     * The final check reads each covered page with the original's label words under its covers added back, so a cover
     * that runs over the next row's caption does not leave the value below it unlabelled (general cause: a cover hiding
     * a label from the check that reads the finished page).
     */
    public static final String FINAL_CHECK_LABELS_UNDER_COVERS = "securedoc.redaction.final-check-labels-under-covers.enabled";
    public static final String FINAL_CHECK_LABELS_UNDER_COVERS_DEFAULT = "false";
    public static final String FINAL_CHECK_LABELS_UNDER_COVERS_VALUE =
            "${" + FINAL_CHECK_LABELS_UNDER_COVERS + ":" + FINAL_CHECK_LABELS_UNDER_COVERS_DEFAULT + "}";

    /** The final check holds a machine-readable zone's readable date of birth at the row's box, not as a page check. */
    public static final String MRZ_HOLD_BOX = "securedoc.redaction.mrz-hold-box.enabled";
    public static final String MRZ_HOLD_BOX_DEFAULT = "true";
    public static final String MRZ_HOLD_BOX_VALUE = "${" + MRZ_HOLD_BOX + ":" + MRZ_HOLD_BOX_DEFAULT + "}";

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

    /**
     * The platform's reading, STANDARD or PYTHON (the reading service at {@code securedoc.reading.python.url}). Under
     * PYTHON a page the service does not read is never read the standard way: the case waits for the service.
     */
    public static final String READING_ENGINE = "securedoc.reading.engine";
    public static final String READING_ENGINE_DEFAULT = "PYTHON";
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
