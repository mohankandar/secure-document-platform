package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.decide.shapes.CardCheck;
import com.securedoc.platform.domain.text.LookAlikes;
import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.detection.ownlabel.DateRole;
import com.securedoc.platform.application.detection.ownlabel.Evidence;
import com.securedoc.platform.application.detection.ownlabel.FoundLabel;
import com.securedoc.platform.application.detection.ownlabel.LabelPlace;
import com.securedoc.platform.application.detection.ownlabel.MrzZone;
import com.securedoc.platform.application.detection.ownlabel.LanguagePack;
import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.detection.service.FindingLocationMapper;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0162 (owner decisions D1-D4, D10; E3, E4, E7): the rule readers on the one own-label rule. Candidates are found
 * by their shape only, for every kind; {@link OwnLabelRule} decides each one from its own label (by position on the
 * page) and its shape. COVER is written at {@link #COVER} and PERSON at {@link #PERSON} with the reason code and label
 * words, until the detection service decides on the outcome itself (task 0163). Offsets only: no value is kept or
 * logged. Kinds the entity turned off are dropped by the caller.
 */
final class OwnLabelRuleReader {

    static final String DETECTOR_NAME = "own-label-rule";
    static final String DETECTOR_VERSION = "1";
    /** Above the default auto-cover threshold: covered without a person. */
    static final double COVER = 0.95;
    /** Below it: a person decides. */
    static final double PERSON = 0.70;

    /** 3-2-4 with dash, en dash, dot or space (a line break may follow a dash); OCR's letters for digits. */
    private static final Pattern SSN_SHAPE = Pattern.compile(
            "(?<![\\w-])([0-9OoIl|SB]{3})([-–. ]|[-–][ \\t]*\\n[ \\t]*)([0-9OoIl|SB]{2})([-–. ]|[-–][ \\t]*\\n[ \\t]*)"
                    + "([0-9OoIl|SB]{4})(?![\\w-])");
    private static final Pattern NINE_DIGITS = Pattern.compile("(?<![\\w-])([0-9OoIlSB]{9})(?![\\w-])");
    /** E4: "ending in 1234", "last four of SSN: 1234", "SSN (last four only) 1234". */
    private static final Pattern LAST_FOUR = Pattern.compile(
            "(?i)(?<![a-z])(?:ends?(?:ing)?\\s+in|last\\s+(?:four|4)(?:\\s+digits)?)[^0-9\\n]{0,40}?(?<![\\d-])(\\d{4})(?![\\d-])");
    /** "ending with 1234", and the four on the next line after the phrase ("ending in" / "1234"). */
    private static final Pattern LAST_FOUR_WRAPPED = Pattern.compile(
            "(?i)(?<![a-z])(?:ends?(?:ing)?\\s+(?:in|with)|last\\s+(?:four|4)(?:\\s+digits)?)[^0-9\\n]{0,40}?"
                    + "(?:\\n[^0-9\\n]{0,10}?)?(?<![\\d-])(\\d{4})(?![\\d-])");
    /** Task 0167: four digits with the last-four label right after them ("1234 (last four of SSN)", "1234 - SSN last 4"). */
    private static final Pattern FOUR_THEN_LABEL = Pattern.compile(
            "(?<![\\d-])(\\d{4})(?![\\d-])(?=[ \\t]*[(\\[:=-]?[ \\t]*(?i:last[ \\t]+(?:four|4)|ssn|social))");
    /** E4: "XXX-XX-1234", "***-**-1234": the visible four. */
    private static final Pattern MASKED_SSN = Pattern.compile(
            "(?<![\\w-])[Xx*•#]{3}[-– .]?[Xx*•#]{2}[-– .]?(\\d{4})(?![\\w-])");
    private static final String MONTHS = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|"
            + "aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|enero|febrero|marzo|abril|"
            + "mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)";
    private static final Pattern NUMERIC_DATE = Pattern.compile(
            "(?<![\\w/.-])([0-9OoIl|]{1,2})([/.-])([0-9OoIl|]{1,2})\\2([0-9OoIl|]{4}|\\d{2})(?![\\w/-]|\\.\\d)");
    /** Task 0378: a partial date as a whole word run (OwnLabelRule.PARTIAL_DATE, not part of a longer number or date). */
    private static final Pattern PARTIAL_DATE_RUN = Pattern.compile(
            "(?<![\\w/.-])(?:" + OwnLabelRule.PARTIAL_DATE.pattern() + ")(?![\\w/-]|\\.\\d)");
    private static final Pattern ISO_DATE = Pattern.compile("(?<![\\w/.-])\\d{4}-\\d{2}-\\d{2}(?![\\w/-])");
    /**
     * Task 0398: a date of day, month and four-digit year with one separator ("/", ".", "-" or a space: "25 04 1951", an
     * ID card's way), compared day first and month first.
     */
    private static final Pattern EITHER_ORDER_DATE = Pattern.compile(
            "(?<![\\w/.-])(\\d{1,2})([/. -])(\\d{1,2})\\2(\\d{4})(?![\\w/-]|\\.\\d)");
    /** A date of day, month and four-digit year with single spaces, an identity document's way ("14 03 1962"). */
    private static final Pattern SPACED_DATE = Pattern.compile(
            "(?<![\\w/.-])(\\d{1,2}) (\\d{1,2}) (\\d{4})(?![\\w/-]|\\.\\d)");
    /** E3: dates written in words, "December 9, 1989", "9 de marzo de 1980". */
    private static final Pattern WORD_DATE = Pattern.compile(
            "(?i)(?<![a-z])" + MONTHS + "\\.?\\s+\\d{1,2}(?:st|nd|rd|th)?,?\\s+\\d{4}(?!\\d)"
                    + "|(?<![\\w])\\d{1,2}\\s+(?:de\\s+)?" + MONTHS + "\\.?,?\\s+(?:de(?:l)?\\s+)?\\d{4}(?!\\d)");
    /** A day, a month's name and a four-digit year joined by one "-" or "." ("01-SEP-1941"), with the switch on. */
    private static final Pattern DASHED_WORD_DATE = Pattern.compile(
            "(?i)(?<![\\w/.-])\\d{1,2}([-.])" + MONTHS + "\\1\\d{4}(?![\\w/-]|\\.\\d)");
    private static final Pattern CARD_RUN = Pattern.compile(
            "(?<![A-Za-z0-9])[0-9lIO|oSB](?:[ -]?[0-9lIO|oSB]){12,18}(?![A-Za-z0-9])");
    /**
     * Task 0313 (b) (a card form's "card number, then MM/YY" on one line): the card's digit run ends before a date's
     * slash, so the expiry's month is never part of the card number (nor under its cover).
     */
    private static final Pattern CARD_RUN_BEFORE_DATE = Pattern.compile(
            "(?<![A-Za-z0-9])[0-9lIO|oSB](?:[ -]?[0-9lIO|oSB]){12,18}(?![A-Za-z0-9/])");
    private static final Pattern SCORE = Pattern.compile("(?<![\\w$.,/:(-])([3-8][0-9OoIl|]{2})(?![\\w%/:)-]|[.,]\\d)");
    private static final Pattern ACCOUNT = Pattern.compile(
            "(?<![A-Za-z0-9$.,/\\-])(\\d(?:-?\\d){3,20})(?![A-Za-z0-9/]|[.,]\\d|-\\d)");
    /**
     * Task 0174 (design chat 19:03): a run of mask characters ("****", "xxxx", "•••", "###") right before the digits,
     * a space or a dash between allowed: the digits are a masked account's last four, never an account finding. Task
     * 0193 (v6-26): also one quotation mark or apostrophe OCR read for a mask character ("***\"5205").
     */
    private static final Pattern MASK_BEFORE = Pattern.compile("(?i)[x*•#]{2,}[\"'’”`]?[ -]?$");
    private static final Pattern ITIN = Pattern.compile("(?<![\\w-])(9\\d{2})([- ]?)(\\d{2})\\2(\\d{4})(?![\\w-])");
    private static final Pattern EIN = Pattern.compile("(?<![\\w-])(\\d{2})(-?)(\\d{7})(?![\\w-])");
    private static final Pattern LICENCE = Pattern.compile(
            "(?<![A-Za-z0-9*-])([A-Z]{0,3}\\d[A-Z0-9\\-]{3,18}[A-Z0-9]|[A-Z][A-Z*]{4}[A-Z][A-Z*]\\d{3}[A-Z0-9]{2}"
                    + "|WDL[A-Z0-9]{9})(?![A-Za-z0-9*-])");
    private static final Pattern LETTER_DASH_LICENCE = Pattern.compile(
            "(?<![A-Za-z0-9*-])([A-Z]{1,3}-\\d[0-9-]{3,18}\\d)(?![A-Za-z0-9*-])");
    /**
     * Task 0279 (v6e-20 leak, 7 Dec): a licence number printed in digit groups with single spaces ("123 456 789",
     * "D12 345 678"), the groups 2-4 digits; never part of a longer run of groups.
     */
    private static final Pattern SPACED_LICENCE = Pattern.compile(
            "(?<![A-Za-z0-9-])(?<!\\d )([A-Z]{0,3}\\d{1,4}(?: \\d{2,4}){1,4})(?![A-Za-z0-9-]| \\d)");
    /**
     * An account number printed in digit groups of 3 to 6 with single spaces ("5523 0098 1176"); never part of a longer
     * run of groups.
     */
    private static final Pattern SPACED_ACCOUNT = Pattern.compile(
            "(?<![A-Za-z0-9$.,/-])(?<!\\d )(\\d{3,6}(?: \\d{3,6}){1,4})(?![A-Za-z0-9/-]|[.,]\\d| \\d)");
    /**
     * An account number of capitals and digits, in parts joined by dashes ("CHK-4402917730", "4402917730A",
     * "44029-AB-17730", "GB29NWBK60161331926819"); never part of a longer token.
     */
    private static final Pattern ACCOUNT_WITH_LETTERS = Pattern.compile(
            "(?<![A-Za-z0-9-])([A-Z0-9]+(?:-[A-Z0-9]+){0,3})(?![A-Za-z0-9]|-[A-Za-z0-9])");
    private static final Pattern PASSPORT = Pattern.compile("(?<![A-Za-z0-9])([A-Z]{0,2}\\d{6,9})(?![A-Za-z0-9])");
    /**
     * Task 0291: a national ID number, one token of 6 to 20 capital letters and digits, or digit groups joined by single
     * dashes or spaces ("12 345 678", "1234-5678-9"); the own-label rule and {@code OwnLabelRule.shapeOf} decide.
     */
    private static final Pattern NATIONAL_ID = Pattern.compile(
            "(?<![A-Za-z0-9-])([A-Z0-9]{6,20}|[A-Z]{0,3}\\d{1,4}(?:[ -]\\d{2,4}){1,4}[A-Z]?)(?![A-Za-z0-9-]| \\d)");
    private static final Pattern SHORT_NUMBER = Pattern.compile("(?<![\\w$.,/:(-])(\\d{3,6})(?![\\w%/:)-]|[.,]\\d)");
    /** A short number glued to a word of letters by a colon or semicolon ("CVV2:482"; never a time such as "10:30"). */
    private static final Pattern GLUED_SHORT_NUMBER = Pattern.compile(
            "(?<=(?<![\\p{L}\\p{N}])\\p{L}[\\p{L}\\p{N}]{0,20}[:;])(\\d{3,6})(?![\\w%/:)-]|[.,]\\d)");
    /** A code OCR split with one stray space ("7 34", "82 64"). */
    private static final Pattern SPACED_CODE = Pattern.compile("(?<![\\w$.,/:(-])(\\d{1,4} \\d{1,4})(?![\\w%/:)-]|[.,]\\d)");
    /** DET-25: the end of a line and the start of the next, both digits (a value split over two lines). */
    private static final Pattern SPLIT = Pattern.compile(
            "(?<![\\w/-])([A-Z]{0,2}\\d[\\d /-]*?)[ \\t]*\\n[ \\t]*(\\d[\\d -]*\\d|\\d)[ \\t]*(?=\\n|$)");
    /** A token with digits and OCR's letters for digits ("O21OOOO21", "482Ol93746", "9l2-78-1234"). */
    private static final Pattern MISREAD_TOKEN = Pattern.compile(
            "(?<![A-Za-z0-9])([A-Z]{0,2}[0-9OoIl|SB][0-9OoIl|SB/-]{2,22}[0-9OoIl|SB])(?![A-Za-z0-9])");
    /** The kinds a damaged or split value after its own label can be, in the order they are tried. */
    private static final List<EntityType> LABELLED_KINDS = List.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
            EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ROUTING_NUMBER, EntityType.BANK_ACCOUNT_NUMBER,
            EntityType.ITIN, EntityType.EIN, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER,
            EntityType.NATIONAL_ID_NUMBER, EntityType.CREDIT_SCORE, EntityType.CVV, EntityType.PIN);
    /**
     * E7: a passport's second MRZ line (TD3), 44 characters, matched on one line with its spaces taken out (OCR puts
     * spaces into it: "A725561213USA6 907 020F..."). Task 0169: the first 28 characters (number, check digit,
     * nationality, date of birth, check digit, sex, expiry, check digit) must be read as printed; the rest (optional
     * data and the last check digits, mostly "&lt;" filler) may be OCR-damaged: on v7x OCR read "&lt;&lt;&lt;&lt;&lt;&lt;"
     * as "ese", and the whole line was missed. The rest may have any length: OCR adds and drops characters there
     * (Tesseract 5.3.4 read a 46-character line as 47), and a line not read as 44 characters goes to a person
     * ({@code CHARACTERS_UNSURE}). A length limit here had left a 47-character line no MRZ at all, its passport number
     * and date of birth neither covered nor held (PR #78 CI, LV-269).
     */
    private static final Pattern MRZ_LINE = Pattern.compile(
            "([A-Z0-9<]{9})([0-9<])([A-Z<]{3})(\\d{6})([0-9<])([MFX<])(\\d{6})([0-9<])\\S*");
    private static final Pattern DATE_SHAPE = Pattern.compile("\\d{1,4}[-/.]\\d{1,2}[-/.]\\d{1,4}");
    private static final Pattern PHONE_SHAPE = Pattern.compile("1?-?\\d{3}-\\d{3}-\\d{4}|\\d{3}-\\d{4}");
    private static final Pattern ZIP4_SHAPE = Pattern.compile("\\d{5}-\\d{4}");
    private static final Pattern SSN_DASHED = Pattern.compile("\\d{3}-\\d{2}-\\d{4}");
    private static final Pattern EIN_DASHED = Pattern.compile("\\d{2}-\\d{7}");

    private final Clock clock;
    /**
     * Task 0295 (context layer, hold 4): a value split over two lines after its own label whose joined characters pass
     * the kind's own check (ABA, Luhn with an issuer) is covered: the label and the check are two sources
     * ({@code securedoc.detection.context-layer.enabled}; default off: a person decides, as DET-25).
     */
    private boolean contextLayer;
    /**
     * Task 0279: a licence printed in spaced digit groups is a candidate too ({@code
     * securedoc.detection.own-label.spaced-licence}, internal; default on). Off: only an unbroken licence, as before.
     */
    private boolean spacedLicence = true;
    /**
     * Task 0291: the machine-readable zone check ({@code securedoc.detection.mrz-check.enabled}). Off here until the
     * adapter sets it; the setting defaults on since task 0327.
     */
    private boolean mrzCheck;
    /**
     * Task 0302: the zone check reads OCR's filler misreadings back as fillers ({@code
     * securedoc.detection.mrz-check.ocr-tolerant.enabled}; off here until the adapter sets it, the setting defaults on
     * since task 0327; only with the zone check on).
     */
    private boolean mrzOcrTolerant;

    OwnLabelRuleReader(Clock clock) {
        this.clock = clock;
    }

    /** Task 0295: whether the context layer's checks decide here (default off). */
    OwnLabelRuleReader withContextLayer(boolean on) {
        this.contextLayer = on;
        return this;
    }

    void detect(PageInput input, List<DetectedEntity> results) {
        detect(input, null, results);
    }

    /** Task 0167: {@code previous} is the page before (null when not at hand), for a label at its foot. */
    void detect(PageInput input, PageInput previous, List<DetectedEntity> results) {
        String text = input.text();
        if (text.isBlank()) return;
        OwnLabelRule.readingPage(input.pageNumber()); // check 1 cause 2: which page's covers apply (final check only)
        PageWords page = words(input);
        PageWords before = previous == null || previous.text().isBlank()
                || previous.pageNumber() != input.pageNumber() - 1 ? null : words(previous);
        LocalDate today = LocalDate.now(clock);
        Page p = new Page(input.pageNumber(), text, page, before, today, results, input.spans());
        // First: a split value's first piece alone may have the shape of a shorter value of its kind ("48201").
        splitAfterLabel(p);
        ssns(p);
        lastFours(p);
        datesOfBirth(p);
        mrz(p);
        cards(p);
        scores(p);
        routing(p);
        accounts(p);
        itins(p);
        eins(p);
        licences(p);
        passports(p);
        nationalIds(p);
        shortCodes(p, EntityType.CVV, 3, 4);
        shortCodes(p, EntityType.PIN, 4, 6);
        damagedAfterLabel(p);
    }

    private static PageWords words(PageInput input) {
        return input.spans().isEmpty() ? PageWords.fromText(input.text())
                : PageWords.fromPageText(new PageText(input.pageNumber(), 0, 0, input.text(), input.spans()));
    }

    private record Page(int number, String text, PageWords words, PageWords previous, LocalDate today,
                        List<DetectedEntity> results, List<TextSpan> spans) {
        /** The kind's label words are on this page, or on the page before (task 0167, a label at its foot). */
        boolean mayBeLabelled(EntityType kind) {
            return OwnLabelRule.mayBeLabelled(kind, words)
                    || (previous != null && OwnLabelRule.mayBeLabelled(kind, previous));
        }

        Evidence evidence(EntityType kind, ValueShape shape, ValuePlace place, boolean unsure) {
            return OwnLabelRule.evidence(kind, shape, words, place, unsure, previous);
        }
    }

    // ----------------------------------------------------------------------------------------------------- the kinds

    private void ssns(Page p) {
        Matcher m = SSN_SHAPE.matcher(p.text());
        while (m.find()) {
            String raw = m.group();
            String digits = digitsOf(m.group(1) + m.group(3) + m.group(5));
            if (digits.length() != 9 || realDigits(raw) < 7) continue;
            if (digits.charAt(0) == '9') continue; // task 0188: an ITIN, never an SSN; the ITIN reader decides it
            if (joinsAMoneyAmount(p.text(), m)) continue; // task 0204 (R5): "380.93 7,480.66" is two amounts
            String clean = digits.substring(0, 3) + "-" + digits.substring(3, 5) + "-" + digits.substring(5);
            // "412 55 7531" with spaces only is a strong shape too (D3): without a label it goes to a person.
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.SSN, clean, p.today());
            decide(p, EntityType.SSN, m.start(), m.end(), shape, misread(raw), DETECTOR_NAME);
        }
        Matcher bare = NINE_DIGITS.matcher(p.text());
        while (bare.find()) {
            String digits = digitsOf(bare.group(1));
            if (digits.length() != 9 || realDigits(bare.group(1)) < 7) continue;
            if (digits.charAt(0) == '9') continue; // task 0188: an ITIN, never an SSN
            // Nine digits together are many things: a weak shape, an SSN only with its own label.
            decide(p, EntityType.SSN, bare.start(1), bare.end(1), ValueShape.VALID, misread(bare.group(1)), DETECTOR_NAME);
        }
        if (strayMark) strayMarkSsns(p);
    }

    /**
     * The stray-mark rule for an SSN: OCR read one separator of a 3-2-4 SSN as ":", "," or "'" ("123-45:6789"), so no
     * SSN shape matched. Only under the SSN's own label, with no other label: a 3-2-4 run with a colon is also a time
     * or a reference, so its shape alone never covers it. Never a 9xx (an ITIN's), never where a finding already is.
     */
    private void strayMarkSsns(Page p) {
        Matcher m = STRAY_MARK_SSN.matcher(p.text());
        while (m.find()) {
            String middle = m.group(2) != null ? m.group(2) : m.group(3);
            String digits = m.group(1) + middle + m.group(4);
            if (digits.charAt(0) == '9') continue;
            int start = m.start();
            int end = m.end();
            if (p.results().stream().anyMatch(x -> x.pageNumber() == p.number() && x.startOffset() < end
                    && x.endOffset() > start)) continue;
            String clean = digits.substring(0, 3) + "-" + digits.substring(3, 5) + "-" + digits.substring(5);
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.SSN, clean, p.today());
            var evidence = p.evidence(EntityType.SSN, shape, ValuePlace.ofText(start, end), false);
            if (evidence.ownLabel() == null || evidence.otherLabel() != null) continue;
            decide(p, EntityType.SSN, start, end, shape, false, DETECTOR_NAME);
        }
    }

    /**
     * Task 0204 (C's R5 from 0201; v6b-26 bank statement, "ACH DEBIT UTILITY 380.93 7,480.66" read as an SSN shape): the
     * 3-2-4 match joins a money amount. Its first two groups are a number with a two-digit decimal part ("380.93", the
     * dot only there), or the digits around it continue as money: a two-digit decimal part or a thousands group right
     * after the last group ("7480.66", "7480,000"), or a thousands comma right before the first ("1,380"). A dashed or
     * spaced SSN, nine digits together, or one with dots throughout ("412.55.7531") is unchanged.
     */
    static boolean joinsAMoneyAmount(String text, Matcher m) {
        if (".".equals(m.group(2)) && !".".equals(m.group(4))) return true;
        String after = text.substring(m.end(), Math.min(text.length(), m.end() + 6));
        if (after.matches("(?s)(\\.\\d{2}|,\\d{3})(?!\\d).*")) return true;
        int start = m.start();
        return start >= 2 && text.charAt(start - 1) == ',' && Character.isDigit(text.charAt(start - 2));
    }

    private void lastFours(Page p) {
        if (!p.mayBeLabelled(EntityType.SSN)) return;
        Pattern phrase = OwnLabelRule.lastFourForms() ? LAST_FOUR_WRAPPED : LAST_FOUR;
        for (Pattern pattern : List.of(phrase, MASKED_SSN, FOUR_THEN_LABEL)) {
            Matcher m = pattern.matcher(p.text());
            while (m.find()) {
                decide(p, EntityType.SSN, m.start(1), m.end(1), ValueShape.VALID, false,
                        SensitiveDataDetectionPort.SSN_LAST_FOUR_DETECTOR);
            }
        }
    }

    /** The given date patterns with the dates written in words, the dashed form too when it is on. */
    private static List<Pattern> wordDates(Pattern... others) {
        List<Pattern> out = new java.util.ArrayList<>(List.of(others));
        out.add(WORD_DATE);
        if (OwnLabelRule.monthNameDashDate()) out.add(DASHED_WORD_DATE);
        return out;
    }

    private void datesOfBirth(Page p) {
        if (!p.mayBeLabelled(EntityType.DATE_OF_BIRTH)) return;
        Matcher m = NUMERIC_DATE.matcher(p.text());
        while (m.find()) {
            String raw = m.group();
            String mapped = LookAlikes.narrow(raw);
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, mapped, p.today());
            decide(p, EntityType.DATE_OF_BIRTH, m.start(), m.end(), shape, !raw.equals(mapped), DETECTOR_NAME);
        }
        for (Pattern pattern : wordDates(ISO_DATE)) {
            Matcher d = pattern.matcher(p.text());
            while (d.find()) {
                ValueShape shape = OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, d.group(), p.today());
                decide(p, EntityType.DATE_OF_BIRTH, d.start(), d.end(), shape, false, DETECTOR_NAME);
            }
        }
        if (OwnLabelRule.idDateForms()) {
            // Its shape is judged as the same date with slashes; only its own label makes it a date of birth.
            Matcher d = SPACED_DATE.matcher(p.text());
            while (d.find()) {
                String slashed = d.group(1) + "/" + d.group(2) + "/" + d.group(3);
                ValueShape shape = OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, slashed, p.today());
                decide(p, EntityType.DATE_OF_BIRTH, d.start(), d.end(), shape, false, DETECTOR_NAME);
            }
        }
        if (OwnLabelRule.partialDateOfBirth()) partialDatesOfBirth(p);
    }

    /**
     * Task 0378 (switch): a partial date ("May 1985", "05/1985", "XX/XX/1985", a year) never inside a whole date. Its own
     * date-of-birth label decides it ({@link OwnLabelRule#partialDateUnderItsLabel}); with none it is dropped.
     */
    private void partialDatesOfBirth(Page p) {
        List<int[]> whole = new java.util.ArrayList<>();
        for (Pattern pattern : wordDates(NUMERIC_DATE, ISO_DATE)) {
            Matcher d = pattern.matcher(p.text());
            while (d.find()) whole.add(new int[] {d.start(), d.end()});
        }
        Matcher m = PARTIAL_DATE_RUN.matcher(p.text());
        while (m.find()) {
            int start = m.start();
            int end = m.end();
            if (whole.stream().anyMatch(w -> w[0] < end && start < w[1])) continue;
            // Only a year that can be a birth year (the last 120 years): a future year is no proposal for a person.
            if (!OwnLabelRule.partialDate(m.group(), p.today())) continue;
            decide(p, EntityType.DATE_OF_BIRTH, start, end, ValueShape.NONE, false, DETECTOR_NAME);
        }
    }

    /** E7: the date of birth (positions 14-19) and the passport number (1-9) by their fixed place and check digits. */
    private void mrz(Page p) {
        String text = p.text();
        // Task 0291: a zone whose check digits all pass first; its lines are then not read again one by one.
        List<MrzZone.Zone> zones = mrzCheck ? MrzZone.find(text, mrzOcrTolerant) : List.of();
        for (MrzZone.Zone zone : zones) mrzZone(p, zone);
        int from = 0;
        while (from <= text.length()) {
            int newline = text.indexOf('\n', from);
            int to = newline < 0 ? text.length() : newline;
            if (!inZone(zones, from, to)) mrzLine(p, from, to);
            if (newline < 0) break;
            from = newline + 1;
        }
    }

    /** Task 0291: the text line [from, to) is one of a confirmed zone's lines. */
    private static boolean inZone(List<MrzZone.Zone> zones, int from, int to) {
        for (MrzZone.Zone zone : zones) {
            for (int i = 0; i < zone.lineStarts().length; i++) {
                if (zone.lineStarts()[i] < to && zone.lineEnds()[i] > from) return true;
            }
        }
        return false;
    }

    /**
     * Task 0291 (R1/R3; owner 8 Dec 21:03): a machine-readable zone whose check digits all pass ({@link MrzZone}). Every
     * character of its document number, date of birth and optional data was read as printed: the number is of its kind
     * (a passport's, or an ID card's national ID number), the date is a date of birth, optional data holding a digit is
     * a national ID number, each covered with its share of its line ({@link
     * SensitiveDataDetectionPort#MRZ_ZONE_DETECTOR}). The same number printed elsewhere on the page, as a whole token, is
     * that number: covered too, whatever its caption; so are the page's printed dates that are the zone's date of
     * birth (as task 0236 does for a passport's line 2). The expiry is no kind of the catalog and stays readable.
     */
    private void mrzZone(Page p, MrzZone.Zone zone) {
        String detector = SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR;
        MrzZone.Field number = zone.number();
        add(p, number.kind(), number.start(), number.end(), proven(number.kind()), detector);
        for (MrzZone.Field personal : zone.personal()) {
            add(p, personal.kind(), personal.start(), personal.end(), proven(personal.kind()), detector);
        }
        MrzZone.Field birth = zone.birth();
        LocalDate dob = mrzDate(birth.value(), p.today());
        if (dob != null) {
            add(p, EntityType.DATE_OF_BIRTH, birth.start(), birth.end(), proven(EntityType.DATE_OF_BIRTH), detector);
            for (int[] d : printedDates(p, dob)) {
                if (dateOfBirthFound(p, d[0], d[1])) continue;
                add(p, EntityType.DATE_OF_BIRTH, d[0], d[1], proven(EntityType.DATE_OF_BIRTH), DETECTOR_NAME);
            }
        }
        // The number printed elsewhere (the card's front, a form's field): the same characters as one token.
        List<MrzZone.Field> numbers = new java.util.ArrayList<>(zone.personal());
        numbers.add(0, number);
        for (MrzZone.Field value : numbers) {
            if (value.value().length() < 5) continue;
            Matcher copy = Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(value.value()) + "(?![A-Za-z0-9])")
                    .matcher(p.text());
            while (copy.find()) {
                if (inZone(List.of(zone), copy.start(), copy.end())) continue;
                add(p, value.kind(), copy.start(), copy.end(), proven(value.kind()), DETECTOR_NAME);
            }
        }
    }

    /** Task 0291: what the zone proves: the kind's own field code, a valid shape, nothing unsure: covered. */
    private static Outcome proven(EntityType kind) {
        return OwnLabelRule.decide(new Evidence(new FoundLabel("MRZ", LabelPlace.ID_FIELD_CODE, kind),
                ValueShape.VALID, null, false));
    }

    /** Task 0313 (b): whether a date's role label decides its kind, and a card's run ends before a date (default off). */
    private boolean dateRole;

    OwnLabelRuleReader withDateRole(boolean on) {
        this.dateRole = on;
        return this;
    }

    /**
     * Check 1 cause 1 B ({@code securedoc.detection.card-stops-at-date.enabled}, default off): a card's run that ends in
     * a spaced 1-2 digit group right before a slash ends before that group (the date's month), without the date role's
     * other changes; with this switch on, the date role's own run pattern is not used (C's look: it lost glued cards). On an ACH form's "card number, then
     * MM/YY" the greedy run took the month ("card + MM", 18 digits) and, with 0382's switch, became the card's value.
     */
    private boolean cardStopsAtDate;

    /** Check 1, B's Lambda case (design chat 15 Dec 01:47): see {@link #cards}. */
    private boolean cardBorderBar;

    /** Check 1, work10c cause 4 (design chat 15 Dec 06:03): see {@link #strayDotCards}. */
    private boolean cardStrayDot;

    /** See {@link #strayDotCards} and {@link #strayMarkSsns}; with it on, the card-stray-dot switch is not read. */
    private boolean strayMark;

    OwnLabelRuleReader withStrayMark(boolean on) {
        strayMark = on;
        return this;
    }

    OwnLabelRuleReader withCardStrayDot(boolean on) {
        cardStrayDot = on;
        return this;
    }

    /** See {@link #beforeColumnGap}. */
    private boolean cardColumnGap;

    OwnLabelRuleReader withCardColumnGap(boolean on) {
        cardColumnGap = on;
        return this;
    }

    /** A gap between two words of one row wider than this many times the taller word's height is a column gap. */
    private static final double COLUMN_GAP_HEIGHTS = 4;

    /**
     * {@code securedoc.detection.card-column-gap.enabled} (default off): the text offset where a run's words cross a column
     * gap on their row, or -1. OCR joins a row's fields with one space, so an old card's last four in the left column and
     * a rewards number in the right one read as one 16-digit run, which passes the check one time in ten. Measure over every
     * recorded page (queue/docs/check1-map/column_gap_measure.py): 49 true cards, each with gaps of at most 1.5 heights;
     * 6 of the 7 runs holding a must-not, 26 to 27 heights.
     */
    private static int beforeColumnGap(Page p, int start, int end) {
        if (!p.words().boxesKnown()) return -1;
        List<PageWord> words = p.words().wordsAt(ValuePlace.ofText(start, end));
        for (int i = 1; i < words.size(); i++) {
            PageWord a = words.get(i - 1);
            PageWord b = words.get(i);
            double height = Math.max(a.height(), b.height());
            boolean sameRow = Math.abs(a.top() - b.top()) < height;
            if (sameRow && b.left() - a.right() > height * COLUMN_GAP_HEIGHTS) return Math.max(start, b.start());
        }
        return -1;
    }

    /** Check 1, work10c leak (design chat 15 Dec 04:27): see {@link #licences}. */
    private boolean licenceAnyFormat;

    /** Check 1, work10c leak (design chat 15 Dec 04:27): see {@link #licences}. */
    OwnLabelRuleReader withLicenceAnyFormat(boolean on) {
        licenceAnyFormat = on;
        return this;
    }

    /** See {@link #licences}. */
    private boolean licenceLetterDash;

    OwnLabelRuleReader withLicenceLetterDash(boolean on) {
        licenceLetterDash = on;
        return this;
    }

    OwnLabelRuleReader withCardBorderBar(boolean on) {
        cardBorderBar = on;
        return this;
    }

    OwnLabelRuleReader withCardStopsAtDate(boolean on) {
        this.cardStopsAtDate = on;
        return this;
    }

    /** Task 0291: whether a confirmed machine-readable zone proves its values (default off). */
    OwnLabelRuleReader withMrzCheck(boolean on) {
        this.mrzCheck = on;
        return this;
    }

    /** Task 0302: whether the zone check reads OCR's filler misreadings back as fillers (default off). */
    OwnLabelRuleReader withMrzOcrTolerant(boolean on) {
        this.mrzOcrTolerant = on;
        return this;
    }

    /** One line, its spaces taken out; a place in the joined line maps back to the page text through {@code at}. */
    private void mrzLine(Page p, int from, int to) {
        StringBuilder joined = new StringBuilder(to - from);
        int[] at = new int[to - from];
        for (int i = from; i < to; i++) {
            char c = p.text().charAt(i);
            if (Character.isWhitespace(c)) continue;
            at[joined.length()] = i;
            joined.append(c);
        }
        Matcher m = MRZ_LINE.matcher(joined);
        if (!m.matches()) return;
        // Task 0169: the box is the value's share of the 44 characters (FindingLocationMapper.resolveMrzBox). With more or
        // fewer characters read, a share is not sure to hold the value: a person decides (CHARACTERS_UNSURE), with the
        // OCR word's box, instead of the whole line being covered.
        boolean unsure = joined.length() != SensitiveDataDetectionPort.MRZ_LINE_CHARACTERS;
        String detector = SensitiveDataDetectionPort.MRZ_DETECTOR;
        FoundLabel dobLabel = new FoundLabel("MRZ", LabelPlace.ID_FIELD_CODE, EntityType.DATE_OF_BIRTH);
        boolean dobChecks = checkDigit(m.group(4)) == digitOrFiller(m.group(5));
        LocalDate dob = mrzDate(m.group(4), p.today());
        ValueShape dobShape = dobChecks && dob != null ? ValueShape.VALID : ValueShape.NONE;
        int dobStart = at[m.start(4)];
        int dobEnd = at[m.end(4) - 1] + 1;
        // Task 0179 (owner option A, M1): two printed places agreeing settle the line's length. The printed date of birth,
        // covered under its own label, is the same date, and the MRZ date lies in one OCR word: the date is covered with
        // its share of that word (FindingLocationMapper.resolveMrzWordBox), never the whole word, which holds the
        // passport number too. Anything else: a person, as before.
        // Task 0236: the page's printed dates that are exactly the MRZ's checked date of birth also agree.
        List<int[]> sameDates = dobShape == ValueShape.VALID ? printedDates(p, dob) : List.of();
        boolean agreed = unsure && dobShape == ValueShape.VALID && (printedDateOfBirth(p, dob) || !sameDates.isEmpty())
                && FindingLocationMapper.resolveMrzWordBox(
                        new PageText(p.number(), 0, 0, p.text(), p.spans()), dobStart, dobEnd).isPresent();
        add(p, EntityType.DATE_OF_BIRTH, dobStart, dobEnd,
                OwnLabelRule.decide(new Evidence(dobLabel, dobShape, null, unsure && !agreed)),
                agreed ? SensitiveDataDetectionPort.MRZ_WORD_DETECTOR : detector);
        // Task 0236 (v6d-08/14/24): OCR misread the printed date's caption ("Date ofl birth"), so the rule found no own
        // label and dropped it; the final check, reading the delivered file exactly, then held it. A printed date that is
        // exactly the MRZ's date of birth, its check digit passing, is that date of birth: covered, whatever its caption.
        for (int[] d : sameDates) {
            if (dateOfBirthFound(p, d[0], d[1])) continue;
            add(p, EntityType.DATE_OF_BIRTH, d[0], d[1],
                    OwnLabelRule.decide(new Evidence(dobLabel, ValueShape.VALID, null, false)), DETECTOR_NAME);
        }
        String number = m.group(1).replace("<", "");
        if (number.isEmpty()) return;
        FoundLabel passportLabel = new FoundLabel("MRZ", LabelPlace.ID_FIELD_CODE, EntityType.PASSPORT_NUMBER);
        ValueShape numberShape = checkDigit(m.group(1)) == digitOrFiller(m.group(2)) ? ValueShape.VALID : ValueShape.NONE;
        add(p, EntityType.PASSPORT_NUMBER, at[m.start(1)], at[m.start(1) + number.length() - 1] + 1,
                OwnLabelRule.decide(new Evidence(passportLabel, numberShape, null, unsure)), detector);
    }

    /** Task 0236: the places [start, end) of the page's dates, look-alikes read as digits, that are {@code dob}. */
    private static List<int[]> printedDates(Page p, LocalDate dob) {
        List<int[]> out = new java.util.ArrayList<>();
        if (dob == null) return out;
        for (Pattern pattern : wordDates(NUMERIC_DATE, ISO_DATE)) {
            Matcher d = pattern.matcher(p.text());
            while (d.find()) {
                if (dob.equals(OwnLabelRule.date(lookAlikeDigits(d.group())))) out.add(new int[] {d.start(), d.end()});
            }
        }
        // Task 0398 (ts1w-21 "dd mm yyyy", 732304493054-07 "dd/mm/yyyy" with the day 12 or less): with the zone repair on,
        // a printed date that is exactly the zone's checked date of birth read day first or month first is that date of
        // birth too.
        if (MrzZone.repair()) {
            Matcher d = EITHER_ORDER_DATE.matcher(p.text());
            while (d.find()) {
                int a = Integer.parseInt(d.group(1));
                int b = Integer.parseInt(d.group(3));
                int y = Integer.parseInt(d.group(4));
                boolean same = y == dob.getYear() && ((a == dob.getDayOfMonth() && b == dob.getMonthValue())
                        || (a == dob.getMonthValue() && b == dob.getDayOfMonth()));
                int start = d.start();
                int end = d.end();
                if (same && out.stream().noneMatch(o -> o[0] == start && o[1] == end)) out.add(new int[] {start, end});
            }
        }
        return out;
    }

    /** Task 0236: a date of birth is already found (covered or held) over [start, end) on this page. */
    private static boolean dateOfBirthFound(Page p, int start, int end) {
        return p.results().stream().anyMatch(x -> x.entityType().equals(EntityType.DATE_OF_BIRTH.name())
                && x.pageNumber() == p.number() && x.startOffset() < end && x.endOffset() > start);
    }

    /** Task 0179: the page's printed date of birth, covered under its own label (not an MRZ reading), is {@code dob}. */
    private static boolean printedDateOfBirth(Page p, LocalDate dob) {
        if (dob == null) return false;
        return p.results().stream().anyMatch(x -> x.entityType().equals(EntityType.DATE_OF_BIRTH.name())
                && x.pageNumber() == p.number() && DETECTOR_NAME.equals(x.detectorName()) && x.reasonCode() == null
                && x.labelWords() != null && !x.labelWords().isBlank()
                && dob.equals(OwnLabelRule.date(lookAlikeDigits(p.text().substring(x.startOffset(), x.endOffset())))));
    }

    /**
     * Task 0241 (v6-14): a printed date with look-alikes read as digits (O and o as 0; I, l and | as 1), but only in a
     * part made of digits and look-alikes alone ("1O", "lI"): a month word has other letters and stays a word ("OCT",
     * "Jul"), so it still reads as a date.
     */
    static String lookAlikeDigits(String date) {
        Matcher part = DATE_PART.matcher(date);
        StringBuilder out = new StringBuilder(date.length());
        while (part.find()) {
            String text = part.group();
            boolean number = text.matches("[0-9OoIl|]+");
            part.appendReplacement(out, Matcher.quoteReplacement(!number ? text : LookAlikes.narrow(text)));
        }
        part.appendTail(out);
        return out.toString();
    }

    /** Task 0241: a run of letters, digits and look-alike bars, between a date's separators. */
    private static final Pattern DATE_PART = Pattern.compile("[A-Za-z0-9|]+");

    private void cards(Page p) {
        Matcher m = (dateRole && !cardStopsAtDate ? CARD_RUN_BEFORE_DATE : CARD_RUN).matcher(p.text());
        int from = 0;
        while (from < p.text().length() && m.find(from)) {
            String raw = m.group();
            int start = m.start();
            int end = m.end();
            from = end;
            if (cardColumnGap) {
                int right = beforeColumnGap(p, start, end);
                if (right > start) {
                    // The left column's part is read alone; the right one is looked at again as a run of its own.
                    from = right;
                    end = p.text().substring(start, right).stripTrailing().length() + start;
                    raw = p.text().substring(start, end);
                }
            }
            if (cardBorderBar) {
                // B's Lambda case (15 Dec 00:52): Tesseract read a table's rule line as a lone "|" before a 12-digit contract
                // number, and the look-alike class made it a 13-digit card. No printed card has a one-character end group, so a
                // first or last group of one look-alike glyph that is no digit, set apart by a space, is a border: dropped.
                Matcher bar = BAR_FIRST.matcher(raw);
                if (bar.find()) {
                    start += bar.end();
                    raw = p.text().substring(start, end);
                }
                bar = BAR_LAST.matcher(raw);
                if (bar.find()) {
                    end = start + bar.start();
                    raw = p.text().substring(start, end);
                }
            }
            if (cardStopsAtDate) {
                // C's look 01:11: only a month **after a gap** is cut ("4111 1111 1111 1111 12/27"); a slash glued to the
                // run ("4111111111111111/12", "…1111/Visa") never cuts it, so the switch never loses a find.
                // C's re-look 01:21 (a floor): only when the cut run is still 13-19 digits and the whole run fails Luhn. A run
                // that passes is a whole card whose last group is short ("3056 9309 0259 04/Diners", a 4-4-4-2 card).
                Matcher month = MONTH_BEFORE_SLASH.matcher(raw);
                if (end < p.text().length() && p.text().charAt(end) == '/' && month.find()) {
                    String cut = p.text().substring(start, start + month.start());
                    int left = digitsOf(cut).length();
                    if (left >= 13 && left <= 19 && !CardCheck.passes(digitsOf(raw))) {
                        end = start + month.start();
                        raw = cut;
                    }
                }
            }
            String digits = digitsOf(raw);
            if (digits.length() < 13 || digits.length() > 19 || realDigits(raw) < 10) continue;
            String clean = cardCharacters(raw);
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.CREDIT_CARD_NUMBER, clean, p.today());
            if (shape == ValueShape.NONE) {
                int cut = cardBeforeNextColumn(raw, p.today());
                if (cut > 0) {
                    raw = raw.substring(0, cut);
                    end = start + cut;
                    digits = digitsOf(raw);
                    clean = cardCharacters(raw);
                    shape = OwnLabelRule.shapeOf(EntityType.CREDIT_CARD_NUMBER, clean, p.today());
                }
            }
            // Under a card label on the page, a run that fails the card check is still read (a misread digit, an
            // unknown issuer): its own label decides it (OwnLabelRule.cardUnderItsLabel).
            if (shape == ValueShape.NONE && !OwnLabelRule.issuerPrefix(digits)
                    && !p.mayBeLabelled(EntityType.CREDIT_CARD_NUMBER)) {
                continue; // no card at all
            }
            decide(p, EntityType.CREDIT_CARD_NUMBER, start, end, shape, misread(raw), DETECTOR_NAME);
        }
        if (strayMark) strayDotCards(p, STRAY_MARK_RUN);
        else if (cardStrayDot) strayDotCards(p, STRAY_DOT_RUN);
    }

    /** The run with OCR's look-alike letters read as digits; spaces and dashes kept. */
    private static String cardCharacters(String raw) {
        return raw.chars().mapToObj(c -> Character.isDigit(c) || c == ' ' || c == '-'
                ? String.valueOf((char) c) : String.valueOf(digitsOf(String.valueOf((char) c)))).reduce("", String::concat);
    }

    /**
     * On a form's row the next column's number stands one space after the card ("5105 1051 0510 5100 123": the card,
     * then its code; "4111 1111 1111 1111 11/29": the card, then the expiry's month), and the run takes both. When the
     * whole run is no card, the longest leading part that ends at a space and is a card is the card; what follows is
     * left to its own column. A card here means the card check passes and an issuer's prefix fits its length (Amex 34
     * or 37 at 15 digits, and so on): a chance run passes the check alone one time in ten. Cut only at a space between
     * groups, never inside a group, so a card is never shortened. The length of that part, or -1 when none is a card.
     */
    private static int cardBeforeNextColumn(String raw, java.time.LocalDate today) {
        for (int gap = raw.lastIndexOf(' '); gap > 0; gap = raw.lastIndexOf(' ', gap - 1)) {
            String head = raw.substring(0, gap).stripTrailing();
            int digits = digitsOf(head).length();
            if (digits < 13) return -1;
            if (digits <= 19
                    && OwnLabelRule.shapeOf(EntityType.CREDIT_CARD_NUMBER, cardCharacters(head), today) == ValueShape.STRONG) {
                return head.length();
            }
        }
        return -1;
    }

    /**
     * Check 1, work10c cause 4 ({@code securedoc.detection.card-stray-dot.enabled}, default off; design chat 15 Dec 06:03,
     * C's guards 05:20). OCR read a speck as "." after a card's group ("4111 1111. 1111 1111", ts1w-10), so no card run was
     * made and only the final check found it. With the switch on, one "." or "," glued right after a group of 4 or more
     * digits, then a space, may join the run, when:
     * <ul>
     *   <li>the whole run is 13-19 digits and passes Luhn (a join is where a chance run appears);</li>
     *   <li>it ends at the row's value end: no digit follows it on its row after a space or a mark;</li>
     *   <li>it stands under the card's own label, with no other label: never covered on its shape alone (otherwise dropped).</li>
     * </ul>
     * OCR also reads a "." in place of the space between two groups of 4 digits ("6011 1111 1111.1117"). A dot glued
     * between digits is also an amount's or a version's, so a run joined there must be a strong card as well: the
     * check passes and an issuer's prefix fits its length.
     * Only runs the card loop could not make are looked at, so the switch never changes a card found today. PoC
     * (docs/card-stray-dot): 3,231 page traces, 3 new runs, 3 true cards, each under a card label. With
     * {@code stray-mark} on, ":" and "'" join too; a colon also ends a field, so a rewards number joined to the next
     * column's digits can pass the check, and only the card's own label keeps such a join out.
     */
    private void strayDotCards(Page p, Pattern run) {
        Matcher m = run.matcher(p.text());
        while (m.find()) {
            String raw = m.group();
            long marks = raw.chars().filter(c -> STRAY_MARKS.indexOf(c) >= 0).count();
            if (marks == 0) continue; // the card loop's own business
            if (strayMark && marks > 1) continue; // one stray mark; two make it something else (an amount, a list)
            String digits = digitsOf(raw);
            if (digits.length() < 13 || digits.length() > 19 || !CardCheck.passes(digits)) continue;
            int start = m.start();
            int end = m.end();
            if (FOLLOWED_BY_DIGIT.matcher(p.text()).region(end, p.text().length()).lookingAt()) continue;
            if (p.results().stream().anyMatch(x -> x.pageNumber() == p.number() && x.startOffset() < end
                    && x.endOffset() > start)) continue;
            String clean = raw.replaceAll("[.,:']", " ").replaceAll(" {2,}", " ");
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.CREDIT_CARD_NUMBER, clean, p.today());
            if (GLUED_DOT.matcher(raw).find() && shape != ValueShape.STRONG) continue;
            var evidence = p.evidence(EntityType.CREDIT_CARD_NUMBER, shape, ValuePlace.ofText(start, end), false);
            if (evidence.ownLabel() == null || evidence.otherLabel() != null) {
                log.debug("CARD_STRAY_DOT_DROPPED page={} why=NO_CARD_LABEL", p.number());
                continue;
            }
            log.info("CARD_STRAY_DOT_JOINED page={} digits={}", p.number(), digits.length());
            decide(p, EntityType.CREDIT_CARD_NUMBER, start, end, shape, false, DETECTOR_NAME);
        }
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OwnLabelRuleReader.class);

    /**
     * Cause 4: a card's digits, with one "." or "," glued after a group of 4 or more digits before a space, or one "."
     * between two groups of 4 or more digits.
     */
    private static final Pattern STRAY_DOT_RUN = Pattern.compile(
            "(?<![A-Za-z0-9])[0-9](?:(?:(?<=[0-9]{4})[.,] |(?<=[0-9]{4})\\.(?=[0-9]{4})|[ -]?)[0-9]){12,18}(?![A-Za-z0-9])");
    /** A "." (or, with the stray-mark rule, a "'") with a digit on both sides. */
    private static final Pattern GLUED_DOT = Pattern.compile("[0-9][.'][0-9]");

    /** The marks OCR reads from a speck or a smudge inside a value. */
    private static final String STRAY_MARKS = ".,:'";

    /**
     * The stray-mark rule's card run: {@link #STRAY_DOT_RUN} with ":" and "'" too. Glued after a group of 4 or more
     * digits and then a space: any of the four marks. Between two groups of 4 or more digits: "." or "'", never ",",
     * which joins an amount's thousands.
     */
    private static final Pattern STRAY_MARK_RUN = Pattern.compile(
            "(?<![A-Za-z0-9])[0-9](?:(?:(?<=[0-9]{4})[.,:'] |(?<=[0-9]{4})[.'](?=[0-9]{4})|[ -]?)[0-9]){12,18}(?![A-Za-z0-9])");

    /** The stray-mark rule's SSN: 3-2-4 with exactly one separator read as ":", "," or "'" (a "." is already one). */
    private static final Pattern STRAY_MARK_SSN = Pattern.compile(
            "(?<![\\w-])([0-9]{3})(?:[:,'] ?([0-9]{2})[- ]|[- ]([0-9]{2})[:,'] ?)([0-9]{4})(?![\\w-])");
    /** Cause 4: more digits on the row right after a run (a space, or a mark and a space, between). */
    private static final Pattern FOLLOWED_BY_DIGIT = Pattern.compile("[.,:;]? [0-9]");

    /** Check 1, B's Lambda case: a run's first or last group of one look-alike glyph that is no digit, set apart by a space. */
    private static final Pattern BAR_FIRST = Pattern.compile("^[lIO|oSB] ");
    private static final Pattern BAR_LAST = Pattern.compile(" [lIO|oSB]$");

    /** Check 1 cause 1 B: a run's last group of 1-2 characters after a space (a date's month glued to its slash). */
    private static final Pattern MONTH_BEFORE_SLASH = Pattern.compile(" [0-9lIO|oSB]{1,2}$");

    private void scores(Page p) {
        if (!p.mayBeLabelled(EntityType.CREDIT_SCORE)) return;
        Matcher m = SCORE.matcher(p.text());
        while (m.find()) {
            String raw = m.group(1);
            String digits = digitsOf(raw);
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.CREDIT_SCORE, digits, p.today());
            if (shape != ValueShape.VALID) continue;
            decide(p, EntityType.CREDIT_SCORE, m.start(1), m.end(1), shape, misread(raw), DETECTOR_NAME);
        }
    }

    private void routing(Page p) {
        Matcher m = NINE_DIGITS.matcher(p.text());
        while (m.find()) {
            String raw = m.group(1);
            String digits = digitsOf(raw);
            if (digits.length() != 9 || realDigits(raw) < 7) continue;
            if (digits.chars().distinct().count() == 1) continue; // "000000000": a blank field, no number
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.BANK_ROUTING_NUMBER, digits, p.today());
            if (shape != ValueShape.STRONG && !p.mayBeLabelled(EntityType.BANK_ROUTING_NUMBER)) {
                continue;
            }
            Evidence evidence = p.evidence(EntityType.BANK_ROUTING_NUMBER, shape,
                    ValuePlace.ofText(m.start(1), m.end(1)), misread(raw));
            Outcome outcome = OwnLabelRule.decide(EntityType.BANK_ROUTING_NUMBER, evidence);
            // An account label owns a nine-digit account number that happens to pass the ABA check: it is that account.
            if (outcome.reason() == ReasonCode.OTHER_LABEL_CLAIMS
                    && evidence.otherLabel().kind() == EntityType.BANK_ACCOUNT_NUMBER) {
                continue;
            }
            add(p, EntityType.BANK_ROUTING_NUMBER, m.start(1), m.end(1), outcome, DETECTOR_NAME);
        }
    }

    private void accounts(Page p) {
        if (!p.mayBeLabelled(EntityType.BANK_ACCOUNT_NUMBER)) return;
        // The accounts with letters are found first, so a plain digit run is set aside only inside one of them.
        List<int[]> mixed = accountWithLetters ? accountsWithLetters(p.text()) : List.of();
        Matcher m = ACCOUNT.matcher(p.text());
        while (m.find()) {
            String value = m.group(1);
            int start = m.start(1);
            int end = m.end(1);
            if (DATE_SHAPE.matcher(value).matches() || PHONE_SHAPE.matcher(value).matches()
                    || ZIP4_SHAPE.matcher(value).matches() || SSN_DASHED.matcher(value).matches()
                    || EIN_DASHED.matcher(value).matches() || OptInPatternDetector.isAmount(p.text(), start, end)
                    || OptInPatternDetector.partOfGroupedNumber(p.text(), start, end)
                    || MASK_BEFORE.matcher(p.text().substring(Math.max(0, start - 8), start)).find()) {
                continue;
            }
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.BANK_ACCOUNT_NUMBER, value, p.today());
            if (shape != ValueShape.VALID) continue; // 4-17 digits, or no account number at all
            // Part of a longer account with letters ("44029" of "44029-AB-17730"): that whole token is the value.
            if (inside(mixed, start, end)) continue;
            decide(p, EntityType.BANK_ACCOUNT_NUMBER, start, end, shape, false, DETECTOR_NAME);
        }
        // Only its own account label keeps one, as for a plain one.
        for (int[] span : mixed) {
            decide(p, EntityType.BANK_ACCOUNT_NUMBER, span[0], span[1], ValueShape.VALID, false, DETECTOR_NAME);
        }
        if (!spacedAccount) return;
        Matcher spaced = SPACED_ACCOUNT.matcher(p.text());
        while (spaced.find()) {
            // Each group alone is skipped above as part of a grouped number; the whole run is the value. A run of
            // groups that is a date, phone or SSN read with spaces is no account, and only 8-17 digits are.
            String value = spaced.group(1);
            String dashed = value.replace(' ', '-');
            if (DATE_SHAPE.matcher(dashed).matches() || PHONE_SHAPE.matcher(dashed).matches()
                    || SSN_DASHED.matcher(dashed).matches()
                    || OptInPatternDetector.isAmount(p.text(), spaced.start(1), spaced.end(1))) {
                continue;
            }
            if (value.replace(" ", "").length() < 8) continue;
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.BANK_ACCOUNT_NUMBER, value, p.today());
            if (shape != ValueShape.VALID) continue;
            decide(p, EntityType.BANK_ACCOUNT_NUMBER, spaced.start(1), spaced.end(1), shape, false, DETECTOR_NAME);
        }
    }

    /** Whether an account number printed in spaced digit groups is a candidate (default off). */
    OwnLabelRuleReader withSpacedAccount(boolean on) {
        this.spacedAccount = on;
        return this;
    }

    private boolean spacedAccount;

    /**
     * Each account-shaped token with letters among at least six digits; a word, a code like "W2" or a form number is
     * no account.
     */
    private static List<int[]> accountsWithLetters(String text) {
        List<int[]> spans = new ArrayList<>();
        Matcher m = ACCOUNT_WITH_LETTERS.matcher(text);
        while (m.find()) {
            if (withLettersAndDigits(m.group(1))) spans.add(new int[] {m.start(1), m.end(1)});
        }
        return spans;
    }

    private static boolean inside(List<int[]> spans, int start, int end) {
        for (int[] span : spans) {
            if (span[0] <= start && end <= span[1]) return true;
        }
        return false;
    }

    /** At least one letter and six digits, 8 to 34 letters and digits in all (an IBAN's length at most). */
    static boolean withLettersAndDigits(String value) {
        long digits = value.chars().filter(Character::isDigit).count();
        long letters = value.chars().filter(Character::isLetter).count();
        return letters >= 1 && digits >= 6 && digits + letters >= 8 && digits + letters <= 34;
    }

    /** Whether an account number with letters among its digits is a candidate (default off). */
    OwnLabelRuleReader withAccountWithLetters(boolean on) {
        this.accountWithLetters = on;
        return this;
    }

    private boolean accountWithLetters;

    /**
     * Task 0188 (owner 3 Dec 15:25, replaces 0138): every 9xx value is an ITIN, never an SSN, under an ITIN or SSN label
     * or none: read here as an SSN is read (a strong 3-2-4 shape with no label goes to a person). The ITIN switch decides
     * whether it is a finding at all.
     */
    private void itins(Page p) {
        Matcher m = ITIN.matcher(p.text());
        while (m.find()) {
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.ITIN, m.group(), p.today());
            if (shape == ValueShape.NONE) continue;
            decide(p, EntityType.ITIN, m.start(), m.end(), shape, false, DETECTOR_NAME);
        }
    }

    private void eins(Page p) {
        if (!p.mayBeLabelled(EntityType.EIN)) return;
        Matcher m = EIN.matcher(p.text());
        while (m.find()) {
            if (!OptInPatternDetector.isValidEinPrefix(Integer.parseInt(m.group(1)))) continue;
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.EIN, m.group(), p.today());
            decide(p, EntityType.EIN, m.start(), m.end(), shape, false, DETECTOR_NAME);
        }
    }

    private void licences(Page p) {
        if (!p.mayBeLabelled(EntityType.DRIVERS_LICENSE_NUMBER)) return;
        Matcher m = LICENCE.matcher(p.text());
        while (m.find()) {
            if (!OptInPatternDetector.plausibleLicense(m.group(1))) {
                // Check 1, work10c leak (switch): a licence-like value in no state format is a candidate whose shape is never
                // valid and whose characters are unsure: its own licence label sends it to a person, any other label or none
                // drops it. It is never covered.
                if (licenceAnyFormat && OptInPatternDetector.licenceLikeAnyFormat(m.group(1))) {
                    decide(p, EntityType.DRIVERS_LICENSE_NUMBER, m.start(1), m.end(1), ValueShape.NONE, true, DETECTOR_NAME);
                }
                continue;
            }
            decide(p, EntityType.DRIVERS_LICENSE_NUMBER, m.start(1), m.end(1), ValueShape.VALID, false, DETECTOR_NAME);
        }
        if (licenceLetterDash) {
            // A licence written with a dash after its letters ("A-123-456-789-012") is never a LICENCE match: the dash
            // stands where the first digit must. With that dash read away it takes the same checks as any licence. The
            // shape is common in file, invoice and ticket numbers ("AB-123456"), so only a licence label may cover it,
            // which decide() already demands.
            Matcher dashed = LETTER_DASH_LICENCE.matcher(p.text());
            while (dashed.find()) {
                String value = dashed.group(1);
                int dash = value.indexOf('-');
                if (!OptInPatternDetector.plausibleLicense(value.substring(0, dash) + value.substring(dash + 1))) continue;
                decide(p, EntityType.DRIVERS_LICENSE_NUMBER, dashed.start(1), dashed.end(1), ValueShape.VALID, false,
                        DETECTOR_NAME);
            }
        }
        if (!spacedLicence) return;
        Matcher spaced = SPACED_LICENCE.matcher(p.text());
        while (spaced.find()) {
            // The same checks as an unbroken licence, its spaces read as dashes: a spaced date, SSN, phone or ZIP+4
            // shape is never a licence.
            if (!OptInPatternDetector.plausibleLicense(spaced.group(1).replace(' ', '-'))) continue;
            decide(p, EntityType.DRIVERS_LICENSE_NUMBER, spaced.start(1), spaced.end(1), ValueShape.VALID, false,
                    DETECTOR_NAME);
        }
    }

    /** W10 cause 2: whether a strong card with no label is covered when a card word stands within two lines. */
    OwnLabelRuleReader withCardContextWords(boolean on) {
        this.cardContextWords = on;
        return this;
    }

    private boolean cardContextWords;

    /**
     * The card-context phrase (as the pack writes it) on the value's lines or within two lines above or below, or null.
     * Only the phrase is returned, never the line: the line may hold other values.
     */
    static String cardWordNear(String text, int start, int end) {
        return LanguagePack.cardWordNear(text, start, end);
    }

    /** Task 0279: whether a licence printed in spaced digit groups is a candidate (default on). */
    OwnLabelRuleReader withSpacedLicence(boolean on) {
        this.spacedLicence = on;
        return this;
    }

    private void passports(Page p) {
        if (!p.mayBeLabelled(EntityType.PASSPORT_NUMBER)) return;
        Matcher m = PASSPORT.matcher(p.text());
        while (m.find()) {
            if (!OptInPatternDetector.plausiblePassport(m.group(1))) continue;
            decide(p, EntityType.PASSPORT_NUMBER, m.start(1), m.end(1), ValueShape.VALID, false, DETECTOR_NAME);
        }
    }

    /**
     * Task 0291 (owner 8 Dec 21:03): a foreign national ID card's number, only with its own label (KindLabels: "National
     * ID", "DNI", "CURP", ...); a confirmed machine-readable zone proves it without a label ({@link #mrzZone}).
     */
    private void nationalIds(Page p) {
        if (!p.mayBeLabelled(EntityType.NATIONAL_ID_NUMBER)) return;
        Matcher m = NATIONAL_ID.matcher(p.text());
        while (m.find()) {
            ValueShape shape = OwnLabelRule.shapeOf(EntityType.NATIONAL_ID_NUMBER, m.group(1), p.today());
            if (shape == ValueShape.NONE) continue;
            decide(p, EntityType.NATIONAL_ID_NUMBER, m.start(1), m.end(1), shape, false, DETECTOR_NAME);
        }
    }

    /** CVV (3-4 digits) and PIN (4-6 digits): only with their own label; no "near a card" guess any more (R100). */
    private void shortCodes(Page p, EntityType kind, int min, int max) {
        if (!p.mayBeLabelled(kind)) return;
        shortCodes(p, kind, min, max, SHORT_NUMBER);
        // With glued labels read apart, a code glued to its label is a candidate too; its own label still decides.
        if (PageWords.gluedLabelValue()) shortCodes(p, kind, min, max, GLUED_SHORT_NUMBER);
    }

    private void shortCodes(Page p, EntityType kind, int min, int max, Pattern pattern) {
        Matcher m = pattern.matcher(p.text());
        while (m.find()) {
            int length = m.group(1).length();
            if (length < min || length > max) continue;
            // A group of a card read on this page is that card's, never its code: under a header row such as "Account
            // number on card | Security code" the label runs across both columns and reaches the card's last group.
            if (insideCard(p, m.start(1), m.end(1))) continue;
            decide(p, kind, m.start(1), m.end(1), ValueShape.VALID, false, DETECTOR_NAME);
        }
    }

    private static boolean insideCard(Page p, int start, int end) {
        return p.results().stream().anyMatch(x -> x.entityType().equals(EntityType.CREDIT_CARD_NUMBER.name())
                && x.pageNumber() == p.number() && x.startOffset() <= start && end <= x.endOffset());
    }

    /**
     * DET-25: a value split over two lines after its own label ("Routing number: 0210" / "00021"). Joined, it has the
     * kind's shape; joining is a guess, so a person decides (CHARACTERS_UNSURE), one finding per piece.
     */
    private void splitAfterLabel(Page p) {
        Matcher m = SPLIT.matcher(p.text());
        while (m.find()) {
            String first = m.group(1).strip();
            String second = m.group(2).strip();
            for (EntityType kind : LABELLED_KINDS) {
                // An SSN split after a dash is one value of the SSN pattern, covered as a whole.
                if (kind == EntityType.SSN || !p.mayBeLabelled(kind)) continue;
                String glue = first.endsWith("/") || first.endsWith("-") ? "" : kind == EntityType.CREDIT_CARD_NUMBER ? " " : "";
                ValueShape shape = OwnLabelRule.shapeOf(kind, first + glue + second, p.today());
                if (shape != ValueShape.VALID && shape != ValueShape.STRONG) continue;
                if (known(p, kind, m.start(1), m.end(2))) break;
                // Task 0295 (hold 4): with the context layer on, the joined value's own check settles the join.
                boolean joinProven = contextLayer
                        && com.securedoc.platform.application.detection.ownlabel.ContextLayer.valueCheckPasses(kind,
                        first + glue + second, p.today());
                Evidence evidence = p.evidence(kind, shape, ValuePlace.ofText(m.start(1),
                        m.start(1) + first.length()), !joinProven);
                if (!evidence.hasOwnLabel() || evidence.hasOtherLabel()) continue;
                Outcome outcome = OwnLabelRule.decide(kind, evidence);
                add(p, kind, m.start(1), m.start(1) + first.length(), outcome, DETECTOR_NAME);
                add(p, kind, m.start(2), m.start(2) + second.length(), outcome, DETECTOR_NAME);
                break;
            }
        }
    }

    /**
     * DET-25: a value with OCR's letters for digits right after its own label that the shape patterns could not take
     * ("Routing number: O21OOOO21"; "CVV: 7 34"). Read with the letters as digits it has the kind's shape: a person
     * decides (CHARACTERS_UNSURE). Without its own label nothing is found this way.
     */
    private void damagedAfterLabel(Page p) {
        for (Pattern pattern : List.of(MISREAD_TOKEN, SPACED_CODE)) {
            Matcher m = pattern.matcher(p.text());
            while (m.find()) {
                String raw = m.group(1);
                if (pattern == MISREAD_TOKEN && !misread(raw.replaceFirst("^[A-Z]{1,2}(?=[0-9])", ""))) continue;
                // A stray space is a code's damage (CVV, PIN); a longer number with a space is a grouped number.
                List<EntityType> kinds = pattern == SPACED_CODE ? List.of(EntityType.CVV, EntityType.PIN) : LABELLED_KINDS;
                if (pattern == SPACED_CODE && OptInPatternDetector.partOfGroupedNumber(p.text(), m.start(1), m.end(1))) continue;
                for (EntityType kind : kinds) {
                    if (known(p, kind, m.start(1), m.end(1)) || !p.mayBeLabelled(kind)) continue;
                    String read = pattern == SPACED_CODE ? raw.replace(" ", "") : mapped(kind, raw);
                    ValueShape shape = OwnLabelRule.shapeOf(kind, read, p.today());
                    if (shape != ValueShape.VALID && shape != ValueShape.STRONG) continue;
                    Evidence evidence = p.evidence(kind, shape, ValuePlace.ofText(m.start(1),
                            m.end(1)), true);
                    if (!evidence.hasOwnLabel() || evidence.hasOtherLabel()) continue;
                    add(p, kind, m.start(1), m.end(1), OwnLabelRule.decide(kind, evidence), DETECTOR_NAME);
                    break;
                }
            }
        }
    }

    /** The token with OCR's letters read as digits; a licence's or passport's leading letters stay letters. */
    private static String mapped(EntityType kind, String raw) {
        String head = "";
        String rest = raw;
        if (kind == EntityType.DRIVERS_LICENSE_NUMBER || kind == EntityType.PASSPORT_NUMBER
                || kind == EntityType.NATIONAL_ID_NUMBER) {
            Matcher lead = Pattern.compile("^[A-Z]{1,2}(?=[0-9OoIl|SB])").matcher(raw);
            if (lead.find()) {
                head = lead.group();
                rest = raw.substring(head.length());
            }
        }
        StringBuilder b = new StringBuilder(head);
        for (char c : rest.toCharArray()) b.append(LookAlikes.wide(c));
        return b.toString();
    }

    private static boolean known(Page p, EntityType kind, int start, int end) {
        return p.results().stream().anyMatch(x -> x.entityType().equals(kind.name()) && x.pageNumber() == p.number()
                && x.startOffset() < end && start < x.endOffset());
    }

    // --------------------------------------------------------------------------------------------------- decisions

    private void decide(Page p, EntityType kind, int start, int end, ValueShape shape, boolean unsure, String detector) {
        var evidence = p.evidence(kind, shape, ValuePlace.ofText(start, end), unsure);
        // Task 0229 (a): a value its own label's misreading stands over ("Dare of Hirth") goes to a person, not dropped.
        Outcome outcome = OwnLabelRule.nearMiss(kind, p.words(), ValuePlace.ofText(start, end), evidence,
                OwnLabelRule.decide(kind, evidence));
        // A card under its own label that fails the check is covered as read only when the run shows damage.
        outcome = OwnLabelRule.cardUnderItsLabel(kind, p.text().substring(start, Math.min(end, p.text().length())),
                p.words(), outcome);
        // Task 0378 (switch): a partial date of birth under its own label is covered as read.
        outcome = OwnLabelRule.partialDateUnderItsLabel(kind, p.text().substring(start, Math.min(end, p.text().length())),
                p.words(), outcome, p.today());
        // Task 0313 (b): a date with a role label beside it (expiry, issue, validity; 4a/4b on a card) is never a date of
        // birth or a licence number.
        if (dateRole && (kind == EntityType.DATE_OF_BIRTH || kind == EntityType.DRIVERS_LICENSE_NUMBER)
                && !outcome.dropped() && DateRole.hasRole(p.words(), ValuePlace.ofText(start, end))) {
            outcome = Outcome.drop(com.securedoc.platform.application.detection.ownlabel.DropReason.DATE_ROLE);
        }
        // W10 cause 2 (card imprint slips): a strong card with no label of its own, a card word within two lines.
        if (cardContextWords && kind == EntityType.CREDIT_CARD_NUMBER && shape == ValueShape.STRONG
                && !outcome.dropped() && !outcome.covers()
                && outcome.reason() == com.securedoc.platform.application.detection.ownlabel.ReasonCode.STRONG_SHAPE_NO_LABEL) {
            String word = cardWordNear(p.text(), start, end);
            if (word != null) outcome = Outcome.cover(word);
        }
        if (DebugTrace.on()) {
            // Task 0181: what the own-label rule saw (label, place, shape), in the development debug trace.
            DebugTrace.record(p.number(), "rules.evidence",
                    DebugTrace.data("kind", kind.name(),
                            "at", java.util.List.of(start, end), "shape", String.valueOf(shape), "unsure", unsure,
                            "evidence", String.valueOf(evidence)));
        }
        add(p, kind, start, end, outcome, detector);
    }

    /** One finding per line of the value, so a value split over two lines gets two small boxes, not one big one. */
    private void add(Page p, EntityType kind, int start, int end, Outcome outcome, String detector) {
        if (DebugTrace.on()) {
            // Task 0181: every decision of the rules, dropped ones too, in the development debug trace (values included).
            int to = Math.min(end, p.text().length());
            DebugTrace.record(p.number(), "rules.decision",
                    DebugTrace.data("kind", kind.name(),
                            "value", p.text().substring(Math.min(start, to), to), "at", java.util.List.of(start, end),
                            "detector", detector, "outcome", String.valueOf(outcome),
                            "decision", outcome.dropped() ? "DROP" : outcome.covers() ? "COVER" : "PERSON"));
        }
        if (outcome.dropped()) return;
        double confidence = outcome.covers() ? COVER : PERSON;
        String reason = outcome.reason() == null ? null : outcome.reason().name();
        String text = p.text();
        int from = start;
        while (from < end) {
            int newline = text.indexOf('\n', from);
            int to = newline < 0 || newline >= end ? end : newline;
            int s = from;
            int e = to;
            while (s < e && Character.isWhitespace(text.charAt(s))) s++;
            while (e > s && Character.isWhitespace(text.charAt(e - 1))) e--;
            if (e > s) {
                int fs = s;
                int fe = e;
                boolean known = p.results().stream().anyMatch(x -> x.entityType().equals(kind.name())
                        && x.pageNumber() == p.number() && x.startOffset() < fe && fs < x.endOffset());
                if (!known) {
                    p.results().add(new DetectedEntity(kind.name(), p.number(), s, e, confidence, detector,
                            DETECTOR_VERSION, reason, outcome.labelWords()));
                }
            }
            from = to + 1;
        }
    }

    // ------------------------------------------------------------------------------------------------------ helpers

    /** OCR's letters for digits: l I | → 1, O o → 0, S → 5, B → 8. */
    static String digitsOf(String raw) {
        StringBuilder digits = new StringBuilder(raw.length());
        for (char c : raw.toCharArray()) {
            char d = LookAlikes.wide(c);
            if (Character.isDigit(d)) digits.append(d);
        }
        return digits.toString();
    }

    private static boolean misread(String raw) {
        return raw.chars().anyMatch(c -> Character.isLetter(c) || c == '|');
    }

    private static int realDigits(String raw) {
        return (int) raw.chars().filter(Character::isDigit).count();
    }

    /** The ICAO 9303 check digit: weights 7, 3, 1; "<" is 0, letters A=10 to Z=35. */
    static int checkDigit(String field) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < field.length(); i++) {
            char c = field.charAt(i);
            int v = Character.isDigit(c) ? c - '0' : Character.isLetter(c) ? c - 'A' + 10 : 0;
            sum += v * weights[i % 3];
        }
        return sum % 10;
    }

    private static int digitOrFiller(String c) {
        return c.equals("<") ? 0 : c.charAt(0) - '0';
    }

    /** YYMMDD; a year after this one's last two digits is in the last century. */
    private static LocalDate mrzDate(String yymmdd, LocalDate today) {
        int yy = Integer.parseInt(yymmdd.substring(0, 2));
        int year = yy > today.getYear() % 100 ? 1900 + yy : 2000 + yy;
        try {
            LocalDate d = LocalDate.of(year, Integer.parseInt(yymmdd.substring(2, 4)), Integer.parseInt(yymmdd.substring(4)));
            return d.isAfter(today) ? null : d;
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }
}
