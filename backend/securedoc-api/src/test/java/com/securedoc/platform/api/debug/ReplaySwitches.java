package com.securedoc.platform.api.debug;

import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;

/**
 * The search's switches as the app sets them, for the replay: each at its default in {@link DetectionSettings}, as
 * Spring gives it to the app ({@code AssistantConfig}'s search and the rules' own setters), unless
 * {@code REPLAY_SWITCHES} names it ("STRAY_MARK=off,CARD_DIGITS_AGREE=on"). The replay builds the search without
 * Spring, so without this every switch would be off. {@code ReplaySwitchesTest} fails when the app's search reads a
 * switch this table does not set.
 */
final class ReplaySwitches {

    /** What a switch is set on. */
    record Targets(LocalRuleBasedDetectionAdapter rules, SensitiveDataDetectionService search) { }

    /** Switch (its DetectionSettings name) → how the app sets it. */
    static final Map<String, BiConsumer<Targets, Boolean>> FIND = new LinkedHashMap<>();

    /** Switches the replay sets itself, from its own REPLAY_ settings (named in the tool). */
    static final Set<String> SET_BY_THE_TOOL = Set.of("ID_PAGES_TO_PERSON", "CONTEXT_LAYER", "CONTEXT_REGIONS");

    static {
        // The rules' own setters (LocalRuleBasedDetectionAdapter, @Value in the app).
        FIND.put("CARD_CONTEXT_WORDS", (t, on) -> t.rules().cardContextWords(on));
        FIND.put("SPACED_LICENCE", (t, on) -> t.rules().spacedLicence(on));
        FIND.put("CARD_STOPS_AT_DATE", (t, on) -> t.rules().cardStopsAtDate(on));
        FIND.put("CARD_BORDER_BAR", (t, on) -> t.rules().cardBorderBar(on));
        FIND.put("CARD_STRAY_DOT", (t, on) -> t.rules().cardStrayDot(on));
        FIND.put("LICENCE_LETTER_DASH", (t, on) -> t.rules().licenceLetterDash(on));
        FIND.put("STRAY_MARK", (t, on) -> t.rules().strayMark(on));
        FIND.put("LICENCE_ANY_FORMAT", (t, on) -> t.rules().licenceAnyFormat(on));
        FIND.put("CARD_COLUMN_GAP", (t, on) -> t.rules().cardColumnGap(on));
        // Date role is read by both, as in the app.
        FIND.put("DATE_ROLE", (t, on) -> {
            t.rules().dateRole(on);
            t.search().withDateRole(on);
        });
        // The search's (AssistantConfig).
        FIND.put("OTHER_LABEL_BEATS_SHAPE", (t, on) -> t.search().withOtherLabelBeatsShape(on));
        FIND.put("WASHINGTON_LICENCE", (t, on) -> t.search().withWashingtonLicence(on));
        FIND.put("TWO_DIGIT_BIRTH_YEAR", (t, on) -> t.search().withTwoDigitBirthYear(on));
        FIND.put("MASKED_CARD_OWN_TEXT", (t, on) -> t.search().withMaskedCardOwnText(on));
        FIND.put("CARD_DIGITS_AGREE", (t, on) -> t.search().withCardDigitsAgree(on));
        FIND.put("CARD_CONTEXT_PROPOSALS", (t, on) -> t.search().withCardContextProposals(on));
        FIND.put("SSN_NAMED_KIND_QUOTE", (t, on) -> t.search().withSsnNamedKindQuote(on));
        FIND.put("VISION_CARD_BOX_TRIM", (t, on) -> t.search().withVisionCardBoxTrim(on));
        FIND.put("FINAL_COVER_SPENDS", (t, on) -> t.search().withFinalCoverSpends(on));
        FIND.put("ABOVE_CAPTION_ONLY", (t, on) -> t.search().withAboveCaptionOnly(on));
        FIND.put("DATE_STRAY_MARK", (t, on) -> t.search().withDateStrayMark(on));
        FIND.put("CHECKSUM_RUN", (t, on) -> t.search().withChecksumRun(on));
        FIND.put("EVIDENCE_RECORD", (t, on) -> t.search().withEvidenceRecord(on));
        FIND.put("SAME_VALUE", (t, on) -> t.search().withSameValueCopies(on));
        FIND.put("NEAR_CARD_COPY", (t, on) -> t.search().withNearCardCopies(on));
        FIND.put("PARTIAL_DATE_OF_BIRTH", (t, on) -> t.search().withPartialDateOfBirth(on));
        FIND.put("UNREADABLE_DATE_OF_BIRTH", (t, on) -> t.search().withUnreadableDateOfBirth(on));
        FIND.put("COVER_MARGIN_TRIM", (t, on) -> t.search().withCoverMarginTrim(on));
        FIND.put("MERGE_KEEPS_COVER", (t, on) -> t.search().withMergeKeepsCover(on));
        FIND.put("COLUMN_HEADER_WORDS", (t, on) -> t.search().withColumnHeaderWords(on));
        FIND.put("SCORE_BY_ITS_BUREAU", (t, on) -> t.search().withScoreByItsBureau(on));
        FIND.put("SCORE_COLUMN_ROWS", (t, on) -> t.search().withScoreColumnRows(on));
        FIND.put("LETTER_PAIR_MISREADS", (t, on) -> t.search().withLetterPairMisreads(on));
        FIND.put("BOX_ON_LETTERS_TO_PERSON", (t, on) -> t.search().withBoxOnLettersToPerson(on));
        FIND.put("CONTEXT_ROW_PLACEMENT", (t, on) -> t.search().withContextRowPlacement(on));
        FIND.put("ACCOUNT_WITH_LETTERS", (t, on) -> t.rules().accountWithLetters(on));
        FIND.put("LAST_FOUR_FORMS", (t, on) -> t.search().withLastFourForms(on));
        FIND.put("LICENCE_WORD_ON_LICENCE", (t, on) -> t.search().withLicenceWordOnLicence(on));
        FIND.put("FIELD_NUMBER_VOUCHES", (t, on) -> t.search().withFieldNumberVouches(on));
        FIND.put("TITLE_NUMBER", (t, on) -> t.search().withTitleNumber(on));
        FIND.put("GLUED_LABEL_VALUE", (t, on) -> t.search().withGluedLabelValue(on));
        FIND.put("SCORE_MODEL_NUMBER", (t, on) -> t.search().withScoreModelNumber(on));
        FIND.put("MONTH_NAME_DASH_DATE", (t, on) -> t.search().withMonthNameDashDate(on));
        FIND.put("ID_DATE_FORMS", (t, on) -> t.search().withIdDateForms(on));
        FIND.put("VALUE_ACROSS_MARKS", (t, on) -> t.search().withValueAcrossMarks(on));
        FIND.put("HELD_COVER_WHOLE_VALUE", (t, on) -> t.search().withHeldCoverWholeValue(on));
        FIND.put("HELD_BOX_ONTO_ROW_VALUE", (t, on) -> t.search().withHeldBoxOntoRowValue(on));
        FIND.put("LOOK_ALIKE_DIGITS_TO_PERSON", (t, on) -> t.search().withLookAlikeDigitsToPerson(on));
        FIND.put("SPACED_ACCOUNT", (t, on) -> t.rules().spacedAccount(on));
        FIND.put("LABEL_INSIDE_CAPTION", (t, on) -> t.search().withLabelInsideCaption(on));
        FIND.put("SLASHED_LABEL_AFTER_VALUE", (t, on) -> t.search().withSlashedLabelAfterValue(on));
        FIND.put("SLANTED_TEXT_TO_PERSON", (t, on) -> t.search().withSlantedTextToPerson(on));
        FIND.put("CAPTION_VALUE_NOT_READ", (t, on) -> t.search().withCaptionValueNotRead(on));
        FIND.put("ID_TWO_READERS", (t, on) -> t.search().withIdTwoReaders(on));
        FIND.put("FINAL_CHECK_OTHER_DATE", (t, on) -> t.search().withFinalCheckOtherDate(on));
        FIND.put("DOUBTFUL_READING_TO_PERSON", (t, on) -> t.search().withDoubtfulReadingToPerson(on));
        FIND.put("INK_WITHOUT_WORDS_TO_PERSON", (t, on) -> t.search().withInkWithoutWordsToPerson(on));
        FIND.put("TURNED_DIGITS_TO_PERSON", (t, on) -> t.search().withTurnedDigitsToPerson(on));
    }

    private ReplaySwitches() {
    }

    /**
     * Sets every switch of {@link #FIND} on the targets, at the app's default unless {@code overrides} names it;
     * returns what was set, by name. An override naming no switch stops the replay (a typo must not pass for a run).
     */
    static Map<String, Boolean> apply(Targets targets, String overrides) {
        Map<String, Boolean> named = overrides(overrides);
        Map<String, Boolean> set = new TreeMap<>();
        FIND.forEach((name, setter) -> {
            boolean on = named.containsKey(name) ? named.get(name) : defaultOf(name);
            setter.accept(targets, on);
            set.put(name, on);
        });
        return set;
    }

    /** The app's default for a switch: {@code DetectionSettings.<NAME>_DEFAULT}. */
    static boolean defaultOf(String name) {
        try {
            String value = (String) DetectionSettings.class.getField(name + "_DEFAULT").get(null);
            return Boolean.parseBoolean(value.strip());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("No default for switch " + name, e);
        }
    }

    static Map<String, Boolean> overrides(String text) {
        Map<String, Boolean> named = new TreeMap<>();
        if (text == null || text.isBlank()) return named;
        for (String part : text.split(",")) {
            String[] pair = part.strip().split("=");
            String name = pair[0].strip().toUpperCase(Locale.ROOT).replace('-', '_');
            if (pair.length != 2 || !FIND.containsKey(name)) {
                throw new IllegalArgumentException("REPLAY_SWITCHES: not a switch of the search: " + part.strip());
            }
            String value = pair[1].strip().toLowerCase(Locale.ROOT);
            if (!value.equals("on") && !value.equals("off")) {
                throw new IllegalArgumentException("REPLAY_SWITCHES: on or off: " + part.strip());
            }
            named.put(name, value.equals("on"));
        }
        return named;
    }
}
