package com.securedoc.platform.api.observability;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.FileAppender;
import com.securedoc.platform.ai.analysis.AiRequestLog;
import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.domain.kinds.KindsList;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Task 0152: two log lines that answer "what is this server set to?" and "stuck or slow?". Codes, counts, names of
 * settings and times only: never a document value, a key, a password or a path of the AI link.
 * <ul>
 *   <li>{@code STARTUP_SETTINGS} once, when the app is ready: the AI link's host (no path, no key), the text and vision
 *   model names, reasoning effort, parallelism, page batch, the reading clean-up switch (task 0266), work folder, log
 *   file, log level.</li>
 *   <li>{@code PIPELINE_STATUS} every 2 minutes, only while there is work: per stage the jobs waiting and running, AI
 *   requests in flight on this server, and the average AI answer time over the last 2 minutes, text and vision apart.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "securedoc.logging.operations-lines-enabled", havingValue = "true", matchIfMissing = true)
public class OperationsLogLines {

    static final Duration STATUS_WINDOW = Duration.ofMinutes(2);
    /** The stages PIPELINE_STATUS names, in order. */
    static final List<PipelineStage> STAGES = List.of(PipelineStage.TEXT, PipelineStage.FIND, PipelineStage.VISION,
            PipelineStage.REDACT, PipelineStage.EXPORT);

    private static final org.slf4j.Logger log = LoggerFactory.getLogger(OperationsLogLines.class);

    private final Environment environment;
    private final PipelineJobRepository jobs;

    public OperationsLogLines(Environment environment, PipelineJobRepository jobs) {
        this.environment = environment;
        this.jobs = jobs;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startupSettings() {
        log.info(startupSettingsLine());
    }

    /** The install's settings as {@code STARTUP_SETTINGS} names them; the search record takes the same list. */
    public static String startupSettingsLine(Environment environment) {
        return new OperationsLogLines(environment, null).startupSettingsLine();
    }

    String startupSettingsLine() {
        String effort = environment.getProperty("securedoc.ai.reasoning-effort", "");
        String visionModel = environment.getProperty("securedoc.ai.vision.model", "");
        return "STARTUP_SETTINGS aiProvider=" + word(environment.getProperty("securedoc.ai.provider", ""), "none")
                + " aiHost=" + host(environment.getProperty("securedoc.ai.base-url", ""))
                + " textModel=" + word(environment.getProperty("securedoc.ai.model", ""), "none")
                + " visionHost=" + host(environment.getProperty("securedoc.ai.vision.base-url", "").isBlank()
                        ? environment.getProperty("securedoc.ai.base-url", "")
                        : environment.getProperty("securedoc.ai.vision.base-url", ""))
                + " visionModel=" + word(visionModel, "none")
                + " reasoningEffort=" + word(effort, "not-set")
                + " parallelism=" + word(environment.getProperty("securedoc.ai.parallelism", ""), "default")
                + " requestsAtOnce=" + word(environment.getProperty("securedoc.ai.requests-at-once", ""), "learned")
                + " pageBatch=" + word(environment.getProperty("securedoc.ai.page-batch-size", ""), "default")
                + "/" + word(environment.getProperty("securedoc.ai.page-batch-max-characters", ""), "default")
                + " readingCleanUp=" + (Boolean.parseBoolean(environment.getProperty(
                        "securedoc.reading.python.clean-up", "false").strip()) ? "on" : "off")
                // A page scanned sideways or upside down is read turned upright (default on).
                + " pageTurn=" + (Boolean.parseBoolean(environment.getProperty(
                        "securedoc.ocr.tesseract.page-turn", "true").strip()) ? "on" : "off")
                + " readingTurnedText=" + (Boolean.parseBoolean(environment.getProperty(
                        "securedoc.reading.python.turned-text", "true").strip()) ? "on" : "off")
                + " workFolder=" + path(environment.getProperty("securedoc.work-folder.path", ""))
                + " nameComparison=" + word(environment.getProperty("securedoc.casefields.name-comparison", ""), "false")
                + " logFile=" + logFile()
                + " logLevel=" + logLevel()
                // Task 0273: this server's name and the two cluster switches.
                + " nodeId=" + word(environment.getProperty("securedoc.logging.node-id", ""), "none")
                + " watchedFolderCoordination=" + onOff(environment.getProperty(
                        "securedoc.platform-admin.watched-folder-coordination-enabled", "true"))
                + " runOnce=" + onOff(environment.getProperty("securedoc.cluster.run-once", "true"))
                + " watchedFolderPerEntity=" + onOff(environment.getProperty("securedoc.intake.watched-folder.per-entity", "false")) // 0274
                // Task 0275: how this server stops (graceful waits for requests in progress, up to the timeout).
                + " stop=" + word(environment.getProperty("server.shutdown", ""), "graceful")
                + "/" + word(environment.getProperty("spring.lifecycle.timeout-per-shutdown-phase", ""), "30s")
                // Task 0276: whether the start checks that this release fits the database's app tables.
                + " appSchemaCheck=" + (Boolean.parseBoolean(environment.getProperty("securedoc.schema.app-check", "true").strip())
                        ? "on" : "off")
                // Task 0284: whether this release also starts before its contract step (rolling patch).
                + " contractPending=" + (Boolean.parseBoolean(environment.getProperty(
                        "securedoc.schema.contract-pending", "true").strip()) ? "on" : "off")
                // Task 0279: the own-label rule's spaced licence candidates (internal switch, default on).
                + " spacedLicence=" + (Boolean.parseBoolean(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SPACED_LICENCE, com.securedoc.platform.application.settings.DetectionSettings.SPACED_LICENCE_DEFAULT)) ? "on" : "off")
                // Owner 14 Dec 08:51: every identity document's page goes to a person (default on).
                + " idPagesToPerson=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.ID_PAGES_TO_PERSON, com.securedoc.platform.application.settings.DetectionSettings.ID_PAGES_TO_PERSON_DEFAULT))
                // A rule's cover is kept where only the AI would hold the same place (default on).
                + " mergeKeepsCover=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.MERGE_KEEPS_COVER, com.securedoc.platform.application.settings.DetectionSettings.MERGE_KEEPS_COVER_DEFAULT))
                // A header word of a kind over a column labels the values under it (default on).
                + " columnHeaderWords=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.COLUMN_HEADER_WORDS, com.securedoc.platform.application.settings.DetectionSettings.COLUMN_HEADER_WORDS_DEFAULT))
                // On a page that names credit scores, a score on a bureau's row or the line right under it is that bureau's (default on).
                + " scoreByItsBureau=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SCORE_BY_ITS_BUREAU, com.securedoc.platform.application.settings.DetectionSettings.SCORE_BY_ITS_BUREAU_DEFAULT))
                + " scoreColumnRows=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SCORE_COLUMN_ROWS, com.securedoc.platform.application.settings.DetectionSettings.SCORE_COLUMN_ROWS_DEFAULT))
                // A label word read with two narrow letters merged or one split ("CW2" for "CVV2") still labels (default on).
                + " letterPairMisreads=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.LETTER_PAIR_MISREADS, com.securedoc.platform.application.settings.DetectionSettings.LETTER_PAIR_MISREADS_DEFAULT))
                // A vision box on letters only, its value's digits nowhere on the page, also sends the page to a person (default on).
                + " boxOnLettersToPerson=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.BOX_ON_LETTERS_TO_PERSON, com.securedoc.platform.application.settings.DetectionSettings.BOX_ON_LETTERS_TO_PERSON_DEFAULT))
                // An AI value OCR misread is placed, for a person, on the row its context's neighbour line points to (default on).
                + " contextRowPlacement=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_ROW_PLACEMENT, com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_ROW_PLACEMENT_DEFAULT))
                // The caption over a value labels it when its own label stands one letter off among other words, as in a caption of several languages (default on).
                + " labelInsideCaption=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.LABEL_INSIDE_CAPTION, com.securedoc.platform.application.settings.DetectionSettings.LABEL_INSIDE_CAPTION_DEFAULT))
                // A label after the value that a slash joins to the label of another thing ("(Account / Contract)") is no proof alone: both labels stand and a person decides (default on).
                + " slashedLabelAfterValue=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SLASHED_LABEL_AFTER_VALUE, com.securedoc.platform.application.settings.DetectionSettings.SLASHED_LABEL_AFTER_VALUE_DEFAULT))
                // A page with text set at a slant goes to a person (default on).
                + " slantedTextToPerson=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SLANTED_TEXT_TO_PERSON, com.securedoc.platform.application.settings.DetectionSettings.SLANTED_TEXT_TO_PERSON_DEFAULT))
                // A page the text reader read with a low mean word confidence goes to a person (default on).
                + " doubtfulReadingToPerson=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.DOUBTFUL_READING_TO_PERSON, com.securedoc.platform.application.settings.DetectionSettings.DOUBTFUL_READING_TO_PERSON_DEFAULT))
                // A scanned page with ink and no words read goes to a person (default on).
                + " inkWithoutWordsToPerson=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.INK_WITHOUT_WORDS_TO_PERSON, com.securedoc.platform.application.settings.DetectionSettings.INK_WITHOUT_WORDS_TO_PERSON_DEFAULT))
                // A sideways line with a long number no finder recognised goes to a person, boxed whole (default on).
                + " turnedDigitsToPerson=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.TURNED_DIGITS_TO_PERSON, com.securedoc.platform.application.settings.DetectionSettings.TURNED_DIGITS_TO_PERSON_DEFAULT))
                // Task 0298: every other copy of a found value is covered with it (default off).
                + " sameValue=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SAME_VALUE, com.securedoc.platform.application.settings.DetectionSettings.SAME_VALUE_DEFAULT))
                // Task 0380: a near copy of a proven card on its page is covered with it (default off).
                + " nearCardCopy=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.NEAR_CARD_COPY, com.securedoc.platform.application.settings.DetectionSettings.NEAR_CARD_COPY_DEFAULT))
                // Task 0378: a partial date under its own date-of-birth label is covered (default off).
                + " partialDateOfBirth=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.PARTIAL_DATE_OF_BIRTH, com.securedoc.platform.application.settings.DetectionSettings.PARTIAL_DATE_OF_BIRTH_DEFAULT))
                // Task 0377: an unreadable date of birth under its clear label is covered at its box (default off).
                + " unreadableDateOfBirth=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.UNREADABLE_DATE_OF_BIRTH, com.securedoc.platform.application.settings.DetectionSettings.UNREADABLE_DATE_OF_BIRTH_DEFAULT))
                // Task 0394: a cover's glyph margin stops at a word of another row (default off).
                + " coverMarginTrim=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.COVER_MARGIN_TRIM, com.securedoc.platform.application.settings.DetectionSettings.COVER_MARGIN_TRIM_DEFAULT))
                // Task 0291: the machine-readable zone check (default on since task 0327).
                + " mrzCheck=" + onOff(environment.getProperty(com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.KEY,
                        com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.DEFAULT))
                // Task 0313: a business's own number beats the SSN shape (a); a date's role decides its kind (b). Default off.
                + " otherLabelBeatsShape=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.OTHER_LABEL_BEATS_SHAPE, com.securedoc.platform.application.settings.DetectionSettings.OTHER_LABEL_BEATS_SHAPE_DEFAULT))
                + " dateRole=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.DATE_ROLE, com.securedoc.platform.application.settings.DetectionSettings.DATE_ROLE_DEFAULT))
                // Task 0344: card and routing numbers proven by their checksum in vision's reading (default off).
                + " checksumRun=" + onOff(environment.getProperty(
                        com.securedoc.platform.application.settings.DetectionSettings.CHECKSUM_RUN,
                        com.securedoc.platform.application.settings.DetectionSettings.CHECKSUM_RUN_DEFAULT))
                // Task 0358: each page's turned lines are read and added after its text (default off).
                + " sidewaysText=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SIDEWAYS_TEXT, com.securedoc.platform.application.settings.DetectionSettings.SIDEWAYS_TEXT_DEFAULT))
                // W10 cause 2: a strong card with no label, a card word within two lines, is covered (default off).
                + " cardContextWords=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CARD_CONTEXT_WORDS, com.securedoc.platform.application.settings.DetectionSettings.CARD_CONTEXT_WORDS_DEFAULT))
                // An account number printed in spaced digit groups is a candidate under its own label (default off).
                + " spacedAccount=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SPACED_ACCOUNT, com.securedoc.platform.application.settings.DetectionSettings.SPACED_ACCOUNT_DEFAULT))
                // An account number with letters among its digits is a candidate under its own label (default off).
                + " accountWithLetters=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.ACCOUNT_WITH_LETTERS, com.securedoc.platform.application.settings.DetectionSettings.ACCOUNT_WITH_LETTERS_DEFAULT))
                // W10 (ts1w-33): the own-label shape test takes a Washington licence's form (default off).
                + " washingtonLicence=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.WASHINGTON_LICENCE, com.securedoc.platform.application.settings.DetectionSettings.WASHINGTON_LICENCE_DEFAULT))
                // W10 (ts1w-05): a birth date's 2-digit year read into the future is of the century before (default off).
                + " twoDigitBirthYear=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.TWO_DIGIT_BIRTH_YEAR, com.securedoc.platform.application.settings.DetectionSettings.TWO_DIGIT_BIRTH_YEAR_DEFAULT))
              // A vision item held for a person covers the whole value its box reaches (default off).
                + " heldCoverWholeValue=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.HELD_COVER_WHOLE_VALUE, com.securedoc.platform.application.settings.DetectionSettings.HELD_COVER_WHOLE_VALUE_DEFAULT))
                + " heldBoxOntoRowValue=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.HELD_BOX_ONTO_ROW_VALUE, com.securedoc.platform.application.settings.DetectionSettings.HELD_BOX_ONTO_ROW_VALUE_DEFAULT))
                + " lookAlikeDigitsToPerson=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.LOOK_ALIKE_DIGITS_TO_PERSON, com.securedoc.platform.application.settings.DetectionSettings.LOOK_ALIKE_DIGITS_TO_PERSON_DEFAULT))
                // A lone mark between two parts of a labelled value is part of the value (default off).
                + " valueAcrossMarks=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.VALUE_ACROSS_MARKS, com.securedoc.platform.application.settings.DetectionSettings.VALUE_ACROSS_MARKS_DEFAULT))
                // An identity document's ways of writing a date of birth: slash-glued labels, "DD MM YYYY" (default off).
                + " idDateForms=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.ID_DATE_FORMS, com.securedoc.platform.application.settings.DetectionSettings.ID_DATE_FORMS_DEFAULT))
              // A label glued to its value by a colon is read as label and value (default off).
                + " gluedLabelValue=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.GLUED_LABEL_VALUE, com.securedoc.platform.application.settings.DetectionSettings.GLUED_LABEL_VALUE_DEFAULT))
              // A value after a bare number word takes its kind from the page's title (default off).
                + " titleNumber=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.TITLE_NUMBER, com.securedoc.platform.application.settings.DetectionSettings.TITLE_NUMBER_DEFAULT))
                // On a page titled as a driving licence, a bare "LIC" or "LICENSE" labels the licence number (default off).
                + " licenceWordOnLicence=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.LICENCE_WORD_ON_LICENCE, com.securedoc.platform.application.settings.DetectionSettings.LICENCE_WORD_ON_LICENCE_DEFAULT))
                // On a page titled as a driving licence, a field's number vouches for its short label read one letter off (default on).
                + " fieldNumberVouches=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.FIELD_NUMBER_VOUCHES, com.securedoc.platform.application.settings.DetectionSettings.FIELD_NUMBER_VOUCHES_DEFAULT))
                // An SSN's last four as running text wraps and words it: "ending with", the four on the next line (default off).
                + " lastFourForms=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.LAST_FOUR_FORMS, com.securedoc.platform.application.settings.DetectionSettings.LAST_FOUR_FORMS_DEFAULT))
                // W10 (ts1w-48): a vision card read as a masked card, its box on no valid card, is dropped (default off).
                + " maskedCardOwnText=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.MASKED_CARD_OWN_TEXT, com.securedoc.platform.application.settings.DetectionSettings.MASKED_CARD_OWN_TEXT_DEFAULT))
                // W10 (ts1w-25): a held vision card whose box digits pass the check and agree with the model is covered (default off).
                + " cardDigitsAgree=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CARD_DIGITS_AGREE, com.securedoc.platform.application.settings.DetectionSettings.CARD_DIGITS_AGREE_DEFAULT))
                // W10 (ts1w-05): an AI or vision card proposal gets card-context-words' step (default off).
                + " cardContextProposals=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CARD_CONTEXT_PROPOSALS, com.securedoc.platform.application.settings.DetectionSettings.CARD_CONTEXT_PROPOSALS_DEFAULT))
                // A date written day, month's name, year with dashes is read as a date (default off).
                + " monthNameDashDate=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.MONTH_NAME_DASH_DATE, com.securedoc.platform.application.settings.DetectionSettings.MONTH_NAME_DASH_DATE_DEFAULT))
                // A score model's number after a credit score label is part of the label (default off).
                + " scoreModelNumber=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SCORE_MODEL_NUMBER, com.securedoc.platform.application.settings.DetectionSettings.SCORE_MODEL_NUMBER_DEFAULT))
                // A field's caption with no value read beside or under it goes to a person (default on).
                + " captionValueNotRead=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CAPTION_VALUE_NOT_READ, com.securedoc.platform.application.settings.DetectionSettings.CAPTION_VALUE_NOT_READ_DEFAULT))
                // An ID number of an unknown format, read alike by two readers, goes to a person (default on).
                + " idTwoReaders=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.ID_TWO_READERS, com.securedoc.platform.application.settings.DetectionSettings.ID_TWO_READERS_DEFAULT))
                + " finalCheckOtherDate=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_OTHER_DATE, com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_OTHER_DATE_DEFAULT))
                // W10 (owner 14 Dec 14:30): a held SSN-shaped value the text AI proves to be a business number is let go (default off).
                + " ssnNamedKindQuote=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SSN_NAMED_KIND_QUOTE, com.securedoc.platform.application.settings.DetectionSettings.SSN_NAMED_KIND_QUOTE_DEFAULT))
                // W10 (ts1w-13): a merged card's box as wide as the reader's card words (default off).
                + " visionCardBoxTrim=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.VISION_CARD_BOX_TRIM, com.securedoc.platform.application.settings.DetectionSettings.VISION_CARD_BOX_TRIM_DEFAULT))
                // Check 1 (design chat 15 Dec): a card's run ends at a date; a label phrase's head word; "SSNE" as "SSN#" (default off).
                + " cardStopsAtDate=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CARD_STOPS_AT_DATE, com.securedoc.platform.application.settings.DetectionSettings.CARD_STOPS_AT_DATE_DEFAULT))
                + " cardBorderBar=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CARD_BORDER_BAR, com.securedoc.platform.application.settings.DetectionSettings.CARD_BORDER_BAR_DEFAULT))
                + " licenceAnyFormat=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.LICENCE_ANY_FORMAT, com.securedoc.platform.application.settings.DetectionSettings.LICENCE_ANY_FORMAT_DEFAULT))
                + " finalCoverSpends=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.FINAL_COVER_SPENDS, com.securedoc.platform.application.settings.DetectionSettings.FINAL_COVER_SPENDS_DEFAULT))
                + " cardStrayDot=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CARD_STRAY_DOT, com.securedoc.platform.application.settings.DetectionSettings.CARD_STRAY_DOT_DEFAULT))
                + " licenceLetterDash=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.LICENCE_LETTER_DASH, com.securedoc.platform.application.settings.DetectionSettings.LICENCE_LETTER_DASH_DEFAULT))
                + " aboveCaptionOnly=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.ABOVE_CAPTION_ONLY, com.securedoc.platform.application.settings.DetectionSettings.ABOVE_CAPTION_ONLY_DEFAULT))
                + " strayMark=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.STRAY_MARK, com.securedoc.platform.application.settings.DetectionSettings.STRAY_MARK_DEFAULT))
                + " dateStrayMark=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.DATE_STRAY_MARK, com.securedoc.platform.application.settings.DetectionSettings.DATE_STRAY_MARK_DEFAULT))
                + " cardColumnGap=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CARD_COLUMN_GAP, com.securedoc.platform.application.settings.DetectionSettings.CARD_COLUMN_GAP_DEFAULT))
                // W10 (3b): the burn writes a turned OCR word turned (default off).
                + " burnTurnedWords=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.BURN_TURNED_WORDS, com.securedoc.platform.application.settings.DetectionSettings.BURN_TURNED_WORDS_DEFAULT))
                // Task 0317: the rules read their kind facts from the kinds list; the list's version. Task 0334: on by default.
                + " kindsList=" + onOff(environment.getProperty(com.securedoc.platform.domain.kinds.KindsList.SWITCH,
                        com.securedoc.platform.domain.kinds.KindsList.ON_UNLESS_SET))
                + "/" + kindsListVersion()
                + " evidenceRecord=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.EVIDENCE_RECORD, com.securedoc.platform.application.settings.DetectionSettings.EVIDENCE_RECORD_DEFAULT))
                // Task 0316 (LV-077): pages read clean before review and unchanged are not read again (default off).
                + " beforeReviewReading=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.BEFORE_REVIEW_READING, com.securedoc.platform.application.settings.DetectionSettings.BEFORE_REVIEW_READING_DEFAULT))
                // Task 0328: a turned copy of a covered value is covered too (default off).
                + " turnedLineCopies=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.TURNED_LINE_COPIES, com.securedoc.platform.application.settings.DetectionSettings.TURNED_LINE_COPIES_DEFAULT))
                // Owner guardrail 14 Dec 15:52: after review every picture page is read again before keeping (default off).
                + " finalCheckEveryPage=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_EVERY_PAGE, com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_EVERY_PAGE_DEFAULT))
                + " finalCheckLabelsUnderCovers=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_LABELS_UNDER_COVERS, com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_LABELS_UNDER_COVERS_DEFAULT))
                // The final check holds a readable MRZ date of birth at the row's box (default on).
                + " mrzHoldBox=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.MRZ_HOLD_BOX, com.securedoc.platform.application.settings.DetectionSettings.MRZ_HOLD_BOX_DEFAULT))
                // Task 0390: the zone's number field counts as covered only where a cover holds it (default off).
                + " zoneRowGuard=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.ZONE_ROW_GUARD, com.securedoc.platform.application.settings.DetectionSettings.ZONE_ROW_GUARD_DEFAULT))
                // Task 0338: test runs only: the vision model kept off the finished file (only under a licence for tests).
                + " finalCheckVision=" + (Boolean.parseBoolean(environment.getProperty(
                        com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_VISION,
                        com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_VISION_DEFAULT).strip())
                        ? "on" : "off-for-tests")
                // Task 0295: the context layer's confirm step (default off).
                + " contextLayer=" + (Boolean.parseBoolean(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_LAYER, com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_LAYER_DEFAULT).strip()) ? "on" : "off")
                // Task 0295 (Source A): where its table cells come from (reader-lines by default, or docling).
                + " contextRegions=" + environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_REGIONS, com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_REGIONS_DEFAULT)
                        .strip().toUpperCase(java.util.Locale.ROOT).replace('-', '_')
                // Task 0302: the zone check reads OCR's filler misreadings back as fillers (default on since task 0327).
                + " mrzOcrTolerant=" + onOff(environment.getProperty(
                        com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.OCR_TOLERANT_KEY, com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.DEFAULT))
                // Task 0345: the minutes a stage's work may wait with nobody taking it (processing/export).
                + " stageGateMinutes=" + stageGateMinutes()
                // Task 0398: the zone check's repair of OCR's check-digit and filler misreadings (default off).
                + " mrzZoneRepair=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.MRZ_ZONE_REPAIR, com.securedoc.platform.application.settings.DetectionSettings.MRZ_ZONE_REPAIR_DEFAULT))
                // Task 0395 (group A): exact copies of covered values on their page, in the check's reading (default off).
                + " samePageCopies=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.SAME_PAGE_COPIES, com.securedoc.platform.application.settings.DetectionSettings.SAME_PAGE_COPIES_DEFAULT))
                // T37: a card cover along a sloping line is turned with it (default off).
                + " turnedCardCovers=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.TURNED_CARD_COVERS, com.securedoc.platform.application.settings.DetectionSettings.TURNED_CARD_COVERS_DEFAULT))
                // T41: the vision model's other names for an asked kind (default off).
                + " visionOtherNames=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.VISION_OTHER_NAMES, com.securedoc.platform.application.settings.DetectionSettings.VISION_OTHER_NAMES_DEFAULT))
                + switches(); // 0269a and the reading switches, last
    }

    private String stageGateMinutes() {
        try {
            return com.securedoc.platform.api.processing.StageWorkCheck.describe(
                    com.securedoc.platform.api.processing.StageWorkCheck.limits(environment));
        } catch (IllegalStateException wrong) {
            return "refused";
        }
    }

    private static String kindsListVersion() {
        try {
            return KindsList.builtIn().version();
        } catch (RuntimeException refused) {
            return "refused";
        }
    }

    private static String onOff(String value) {
        return Boolean.parseBoolean(value == null ? "" : value.strip()) ? "on" : "off";
    }

    @Scheduled(initialDelayString = "${securedoc.logging.pipeline-status-interval-ms:120000}",
            fixedDelayString = "${securedoc.logging.pipeline-status-interval-ms:120000}")
    public void pipelineStatus() {
        try {
            String line = pipelineStatusLine(jobs.countOpenByStage(), AiRequestLog.inFlight(),
                    AiRequestLog.averageMillis(AiRequestLog.Kind.TEXT, STATUS_WINDOW),
                    AiRequestLog.averageMillis(AiRequestLog.Kind.VISION, STATUS_WINDOW));
            if (line != null) log.info(line);
        } catch (RuntimeException notCounted) {
            log.debug("PIPELINE_STATUS_NOT_COUNTED type={}", notCounted.getClass().getSimpleName());
        }
    }

    /** The line, or null when there is no work (nothing waiting, running or in flight): an idle server writes nothing. */
    static String pipelineStatusLine(Map<PipelineStage, Map<PipelineJobStatus, Integer>> open, int aiInFlight,
                                     OptionalLong textAverageMs, OptionalLong visionAverageMs) {
        StringBuilder stages = new StringBuilder();
        int total = 0;
        for (PipelineStage stage : STAGES) {
            Map<PipelineJobStatus, Integer> counts = open.getOrDefault(stage, Map.of());
            int running = counts.getOrDefault(PipelineJobStatus.RUNNING, 0);
            int waiting = counts.getOrDefault(PipelineJobStatus.READY, 0) + counts.getOrDefault(PipelineJobStatus.WAITING_RETRY, 0)
                    + counts.getOrDefault(PipelineJobStatus.PAUSED, 0);
            total += running + waiting;
            stages.append(' ').append(stage.name()).append("=waiting:").append(waiting).append("/running:").append(running);
        }
        if (total == 0 && aiInFlight == 0) return null;
        return "PIPELINE_STATUS" + stages + " aiInFlight=" + aiInFlight
                + " aiTextAvgMs=" + (textAverageMs.isPresent() ? textAverageMs.getAsLong() : "none")
                + " aiVisionAvgMs=" + (visionAverageMs.isPresent() ? visionAverageMs.getAsLong() : "none")
                + " windowMinutes=" + STATUS_WINDOW.toMinutes();
    }

    /** Host and port of a link, never its path, query or user part; "none" when unset, "not-a-link" when unreadable. */
    static String host(String link) {
        if (link == null || link.isBlank()) return "none";
        try {
            URI uri = URI.create(link.trim());
            if (uri.getHost() == null) return "not-a-link";
            return uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
        } catch (IllegalArgumentException notALink) {
            return "not-a-link";
        }
    }

    /** A setting's plain value (a model name, a number); anything with spaces or odd characters is not printed. */
    static String word(String value, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        String v = value.trim();
        return v.matches("[A-Za-z0-9._:/@+\\-]{1,128}") ? v : "set";
    }

    private static String path(String value) {
        if (value == null || value.isBlank()) return "none";
        try {
            return Path.of(value.trim()).toAbsolutePath().normalize().toString().replace(' ', '_');
        } catch (RuntimeException notAPath) {
            return "set";
        }
    }

    /** The file the log is written to, from the logging set-up itself; "none" for console only. */
    static String logFile() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) return "unknown";
        for (Logger logger : context.getLoggerList()) {
            for (Iterator<Appender<ch.qos.logback.classic.spi.ILoggingEvent>> it = logger.iteratorForAppenders(); it.hasNext(); ) {
                if (it.next() instanceof FileAppender<?> file && file.getFile() != null) {
                    return path(file.getFile());
                }
            }
        }
        return "none";
    }

    private static String logLevel() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) return "unknown";
        return String.valueOf(context.getLogger("com.securedoc.platform").getEffectiveLevel());
    }

    /**
     * Owner's standing rule (6 Dec 19:17): every internal technique switch is named in this line, in both positions. Ours,
     * never a customer setting: {@code reading} is {@code securedoc.reading.engine} (task 0218; blank is STANDARD),
     * {@code readingServiceEngine} is {@code securedoc.reading.python.engine} (task C1; doctr unless set),
     * {@code labeller} is {@code securedoc.labeller.engine} (task 0259; OFF unless set) and {@code eitherReader} is
     * {@code securedoc.casefields.either-reader} (task 0269a; on unless set to false).
     */
    String switches() {
        return " reading=" + word(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.READING_ENGINE, com.securedoc.platform.application.settings.DetectionSettings.READING_ENGINE_DEFAULT).strip()
                .toUpperCase(java.util.Locale.ROOT), "STANDARD")
                // Task C1: the engine the reading service must run (securedoc.reading.python.engine; doctr unless set).
                + " readingServiceEngine=" + word(environment.getProperty("securedoc.reading.python.engine", "").strip(),
                "doctr")
                + " labeller=" + word(environment.getProperty("securedoc.labeller.engine", "").strip()
                .toUpperCase(java.util.Locale.ROOT), "OFF")
                + " eitherReader=" + !"false".equalsIgnoreCase(environment.getProperty("securedoc.casefields.either-reader",
                "true").strip())
                // Task 0300: turned text read as words, in detection and in the verification of the redacted copy.
                + " turnedText=" + onOff(environment.getProperty(com.securedoc.platform.application.settings.DetectionSettings.TURNED_TEXT, com.securedoc.platform.application.settings.DetectionSettings.TURNED_TEXT_DEFAULT));
    }
}
