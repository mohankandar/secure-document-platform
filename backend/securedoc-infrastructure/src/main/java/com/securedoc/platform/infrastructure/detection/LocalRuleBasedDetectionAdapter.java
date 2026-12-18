package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.decide.shapes.CardCheck;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.Candidate;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationEvidence;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local deterministic recognizer/validator that runs in parallel with AI semantic discovery.
 * It provides supporting structured evidence; it does not gate whether AI is allowed to find
 * sensitive content. Detects SSN, email, phone number, date-of-birth, credit card number
 * (Luhn-validated), and contextual credit-score patterns.
 *
 * <p>The same component also validates AI-discovered structured candidates. Validation can
 * support, contradict, or be not-applicable. It never discovers a candidate on behalf of AI.
 */
@Component
public class LocalRuleBasedDetectionAdapter implements SensitiveDataDetectionPort, SensitiveDataValidationPort {

    private static final String DETECTOR_NAME = "local-rule-based";
    private static final String DETECTOR_VERSION = "2.0.0"; // 2.0.0: task 0162 (own label and shape); 1.9.0: task 0103

    // Email pattern
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");

    // Phone number pattern: various US formats
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "\\b(?:\\+1[- ]?)?\\(?\\d{3}\\)?[- ]?\\d{3}[- ]?\\d{4}\\b");

    private static final Pattern SCORE_CONTEXT_PATTERN = Pattern.compile(
            "(?i)\\b(?:credit\\s*score|fico(?:\\s*score)?|vantage(?:score)?(?:\\s*score)?|beacon\\s*score)\\b");

    private static final Pattern SSN_CONTEXT_PATTERN = Pattern.compile(
            "(?i)\\b(?:ssn|social\\s+security(?:\\s+number)?)\\b");

    private static final Pattern NON_SSN_TAX_ID_CONTEXT_PATTERN = Pattern.compile(
            "(?i)\\b(?:federal\\s+(?:employer\\s+)?id(?:entification)?(?:\\s+number)?|"
                    + "employer\\s+identification(?:\\s+number)?|e\\.?i\\.?n\\.?|f\\.?e\\.?i\\.?n\\.?|"
                    + "business\\s+(?:tax\\s+)?id(?:entification)?(?:\\s+number)?|"
                    // Task 0138: "Individual Taxpayer Identification Number" is an ITIN's label; an ITIN counts as an SSN.
                    + "(?<!individual\\s)taxpayer\\s+identification(?:\\s+number)?|tax\\s+id(?:entification)?(?:\\s+number)?)\\b");

    /** Task 0130: the one shared business-label list (was its own, shorter list). */
    private static final Pattern BUSINESS_IDENTIFIER_CONTEXT_PATTERN =
            com.securedoc.platform.application.detection.service.BusinessIdentifierLabels.ANYWHERE;

    private static final Pattern CARD_CONTEXT_PATTERN = Pattern.compile(
            "(?i)\\b(?:credit\\s+card|debit\\s+card|card\\s*(?:number|no\\.?|#)|payment\\s+card|"
                    + "pan|visa|master\\s*card|mastercard|amex|american\\s+express|discover)\\b");

    private final OptInPatternDetector optInPatterns = new OptInPatternDetector();
    private final OwnLabelRuleReader ownLabelRule = new OwnLabelRuleReader(java.time.Clock.systemDefaultZone());

    /**
     * Task 0279 (v6e-20 leak): a licence printed in spaced digit groups is a candidate for the own-label rule
     * ({@code securedoc.detection.own-label.spaced-licence}, internal, default on; named on STARTUP_SETTINGS).
     */
    /**
     * W10 cause 2: a strong card with no label, with a card word within two lines, is covered
     * ({@code securedoc.detection.card-context-words.enabled}, default off; named on STARTUP_SETTINGS).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void cardContextWords(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.CARD_CONTEXT_WORDS_VALUE)
            boolean on) {
        ownLabelRule.withCardContextWords(on);
    }

    /**
     * An account number printed in digit groups with single spaces is a candidate under its own label
     * ({@code securedoc.detection.spaced-account.enabled}, default off; named on STARTUP_SETTINGS).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void spacedAccount(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.SPACED_ACCOUNT_VALUE)
            boolean on) {
        ownLabelRule.withSpacedAccount(on);
    }

    /**
     * An account number with letters among its digits is a candidate under its own label
     * ({@code securedoc.detection.account-with-letters.enabled}, default off; named on STARTUP_SETTINGS).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void accountWithLetters(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.ACCOUNT_WITH_LETTERS_VALUE)
            boolean on) {
        ownLabelRule.withAccountWithLetters(on);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public void spacedLicence(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.SPACED_LICENCE_VALUE)
            boolean on) {
        ownLabelRule.withSpacedLicence(on);
    }

    /**
     * Task 0291 (R1/R3): a machine-readable zone (ICAO 9303 TD1, TD2, TD3) whose check digits all pass proves its
     * document number, date of birth and optional national number, and the same number printed elsewhere on the page
     * ({@code securedoc.detection.mrz-check.enabled}, default on since task 0327, the owner's word 10 Dec; named on
     * STARTUP_SETTINGS).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void mrzCheck(
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.VALUE)
            boolean on) {
        ownLabelRule.withMrzCheck(on);
    }

    /**
     * Task 0313 (b): a date with a role label beside it (expiry, issue, validity) is never a date of birth or a licence
     * number, and a card number's run ends before a date ({@code securedoc.detection.date-role.enabled}, default off;
     * named on STARTUP_SETTINGS).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void dateRole(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.DATE_ROLE_VALUE)
            boolean on) {
        ownLabelRule.withDateRole(on);
    }

    /** Check 1 cause 1 B: a card's run ends before a date's slash ({@code securedoc.detection.card-stops-at-date.enabled}, default off). */
    @org.springframework.beans.factory.annotation.Autowired
    public void cardStopsAtDate(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.CARD_STOPS_AT_DATE_VALUE)
            boolean on) {
        ownLabelRule.withCardStopsAtDate(on);
    }

    /** Check 1, B's Lambda case: a lone look-alike glyph ending a card run is a border ({@code securedoc.detection.card-border-bar.enabled}, default off). */
    @org.springframework.beans.factory.annotation.Autowired
    public void cardBorderBar(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.CARD_BORDER_BAR_VALUE)
            boolean on) {
        ownLabelRule.withCardBorderBar(on);
    }

    /** Check 1, work10c cause 4: a card run broken by a stray "." or "," after a group, under a card label ({@code securedoc.detection.card-stray-dot.enabled}, default off). */
    @org.springframework.beans.factory.annotation.Autowired
    public void cardStrayDot(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.CARD_STRAY_DOT_VALUE)
            boolean on) {
        ownLabelRule.withCardStrayDot(on);
    }

    /** Check 1: a licence written with a dash after its leading letters ({@code securedoc.detection.licence-letter-dash.enabled}, default on since round 24). */
    @org.springframework.beans.factory.annotation.Autowired
    public void licenceLetterDash(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.LICENCE_LETTER_DASH_VALUE)
            boolean on) {
        ownLabelRule.withLicenceLetterDash(on);
    }

    /** One stray mark inside a card or SSN run, under its own label ({@code securedoc.detection.stray-mark.enabled}, default on since round 24). */
    @org.springframework.beans.factory.annotation.Autowired
    public void strayMark(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.STRAY_MARK_VALUE)
            boolean on) {
        ownLabelRule.withStrayMark(on);
    }

    /** A card run never joins digits across a column gap ({@code securedoc.detection.card-column-gap.enabled}, default off). */
    @org.springframework.beans.factory.annotation.Autowired
    public void cardColumnGap(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.CARD_COLUMN_GAP_VALUE)
            boolean on) {
        ownLabelRule.withCardColumnGap(on);
    }

    /** Check 1, work10c leak: a licence in no known state format goes to a person ({@code securedoc.detection.licence-any-format.enabled}, default off). */
    @org.springframework.beans.factory.annotation.Autowired
    public void licenceAnyFormat(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.LICENCE_ANY_FORMAT_VALUE)
            boolean on) {
        ownLabelRule.withLicenceAnyFormat(on);
    }

    /**
     * Task 0295 (context layer, hold 4): a value split over two lines after its own label whose joined characters pass
     * the kind's own check is covered ({@code securedoc.detection.context-layer.enabled}, default off; named on
     * STARTUP_SETTINGS).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void contextLayer(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_LAYER_VALUE)
            boolean on) {
        ownLabelRule.withContextLayer(on);
    }

    /**
     * Task 0302: the zone check reads OCR's usual misreadings of a zone's fillers (a lower-case letter or a mark, one or
     * two fillers dropped or added at a line's end, one lone letter in an optional-data field) back as fillers; every
     * check digit must still pass ({@code securedoc.detection.mrz-check.ocr-tolerant.enabled}, default on since task 0327;
     * named on STARTUP_SETTINGS).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void mrzOcrTolerant(
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.detection.ownlabel.MrzCheckSetting.OCR_TOLERANT_VALUE)
            boolean on) {
        ownLabelRule.withMrzOcrTolerant(on);
    }

    @Override
    public DetectionOutput detect(List<PageInput> pages) {
        List<DetectedEntity> entities = new ArrayList<>();

        PageInput previous = null;
        for (PageInput page : pages) {
            if (!page.text().isBlank()) {
                detectInPage(page, previous, entities);
            }
            previous = page; // task 0167: a label at the foot of this page may own the top of the next
        }

        return new DetectionOutput(entities);
    }

    @Override
    public ValidationEvidence validate(Candidate candidate) {
        String type = candidate.entityType().trim().toUpperCase(Locale.ROOT);
        return switch (type) {
            case "SSN", "SOCIAL_SECURITY_NUMBER" -> validateSsn(candidate.matchedText(), candidate.contextText());
            case "CREDIT_CARD", "CREDIT_CARD_NUMBER" ->
                    validateCreditCard(candidate.matchedText());
            case "DATE_OF_BIRTH", "DOB" -> validateDob(candidate.matchedText(), candidate.contextText());
            case "CREDIT_SCORE", "FICO_SCORE" -> validateCreditScore(candidate.matchedText(), candidate.contextText());
            // Task 0130 (item 4): real checks for these kinds too, so a valid, labelled value can be supported.
            case "BANK_ROUTING_NUMBER" -> validateRouting(candidate.matchedText(), candidate.contextText());
            case "DRIVERS_LICENSE_NUMBER" -> OptInPatternDetector.plausibleLicense(
                    candidate.matchedText().trim().toUpperCase(Locale.ROOT))
                    ? ValidationEvidence.supports(DETECTOR_NAME, DETECTOR_VERSION)
                    // Another country's or an unusual state format: no opinion, never a reason to drop it.
                    : ValidationEvidence.notApplicable(DETECTOR_NAME, DETECTOR_VERSION);
            default -> ValidationEvidence.notApplicable(DETECTOR_NAME, DETECTOR_VERSION);
        };
    }

    /**
     * Task 0130 (item 4): nine digits with a valid ABA check digit are a routing number. Without one it is not, unless a
     * routing label owns it (then a misread or a typo is possible and a person looks: no opinion).
     */
    private ValidationEvidence validateRouting(String raw, String contextText) {
        String value = raw.trim();
        String digits = value.replaceAll("[^0-9]", "");
        if (!value.matches("[0-9 \\-]+") || digits.length() != 9) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
        if (OptInPatternDetector.isAbaValid(digits)) {
            return ValidationEvidence.supports(DETECTOR_NAME, DETECTOR_VERSION);
        }
        return OptInPatternDetector.routingLabelBefore(contextText, value)
                ? ValidationEvidence.notApplicable(DETECTOR_NAME, DETECTOR_VERSION)
                : ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
    }

    /**
     * Task 0130 (owner decision 2): the rule readers' own binding of a value to its label, on the value's line. SSN, card,
     * date of birth and score here; the opt-in kinds in {@link OptInPatternDetector#ownLabelOnLine}.
     */
    @Override
    public boolean ownLabelOnLine(String entityType, String text, int start, int end) {
        if (entityType == null || text == null || start < 0 || end > text.length() || start >= end) return false;
        String line = lineBefore(text, start);
        return switch (entityType.trim().toUpperCase(Locale.ROOT)) {
            case "SSN" -> SSN_LABEL_ANY.matcher(line).find() && ssnLabelOwns(text, start, end)
                    && !OTHER_OWNER_LABEL.matcher(line).find();
            case "CREDIT_CARD_NUMBER" -> (CARD_WORD_ANY.matcher(line).find() || CARD_CONTEXT_PATTERN.matcher(line).find())
                    && !OTHER_OWNER_LABEL.matcher(line).find();
            case "DATE_OF_BIRTH" -> BIRTH_LABEL_ANY.matcher(line).find() && birthLabelOwns(text, start, end)
                    && !otherDateLabelOwns(text, start);
            case "CREDIT_SCORE" -> SCORE_LABEL_ANY.matcher(line).find();
            default -> optInPatterns.ownLabelOnLine(entityType.trim().toUpperCase(Locale.ROOT), text, start, end);
        };
    }

    /**
     * Task 0130 (D7, item 3): numbers the SSA never issues, and the two best-known never-valid ones (the card-sample
     * 123-45-6789 and the 1938 wallet insert 078-05-1120). Areas 900-999 are not on this list: a 9xx value is an ITIN
     * (task 0188), which the reader finds as an ITIN and, under a business label, leaves alone as this list does.
     */
    static boolean neverIssuedSsn(String digits) {
        if (digits.length() != 9) return false;
        String area = digits.substring(0, 3);
        String group = digits.substring(3, 5);
        String serial = digits.substring(5);
        return area.equals("000") || area.equals("666") || group.equals("00") || serial.equals("0000")
                || digits.equals("123456789") || digits.equals("078051120");
    }

    private ValidationEvidence validateSsn(String raw, String contextText) {
        String digits = raw.replaceAll("[^0-9]", "");
        if (raw.trim().matches("\\d{2}[- ]\\d{7}")) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
        if (digits.length() == 9 && isCloserNonSsnTaxIdentifier(raw, contextText)) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
        if (digits.length() == 4 && hasExplicitSsnContext(contextText)) {
            // Last-four-only SSN is semantically valid in explicit SSN context. It is not a
            // structurally complete SSN, so this validator supports the contextual classification
            // rather than requiring a nine-digit format.
            return ValidationEvidence.supports(DETECTOR_NAME, DETECTOR_VERSION);
        }
        if (digits.length() != 9) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }

        // For redaction, the relevant question is whether this exposed value is presented as an
        // SSN in the document, not whether SSA could historically have issued it. Synthetic/test
        // values intentionally use non-assignable ranges (for example 987-xx-xxxx) and still need
        // protection when explicitly labeled as Social Security Numbers.
        if (hasExplicitSsnContext(contextText)) {
            return ValidationEvidence.supports(DETECTOR_NAME, DETECTOR_VERSION);
        }
        // Task 0130 (D7): without an SSN label, a number no SSN can be ("Form Reference 123-45-6789") is not one.
        return neverIssuedSsn(digits)
                ? ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION)
                : ValidationEvidence.notApplicable(DETECTOR_NAME, DETECTOR_VERSION);
    }

    private boolean hasExplicitSsnContext(String contextText) {
        if (contextText == null || contextText.isBlank()) {
            return false;
        }
        return SSN_CONTEXT_PATTERN.matcher(contextText).find();
    }

    private boolean isCloserNonSsnTaxIdentifier(String raw, String contextText) {
        if (contextText == null || contextText.isBlank() || raw == null || raw.isBlank()) {
            return false;
        }
        String value = raw.trim();
        int candidateStart = contextText.indexOf(value);
        if (candidateStart < 0) {
            return value.matches("\\d{2}[- ]\\d{7}")
                    && NON_SSN_TAX_ID_CONTEXT_PATTERN.matcher(contextText).find();
        }
        int candidateEnd = candidateStart + value.length();
        int taxIdGap = nearestContextGap(
                NON_SSN_TAX_ID_CONTEXT_PATTERN, contextText, candidateStart, candidateEnd, contextText.length());
        int ssnGap = nearestContextGap(
                SSN_CONTEXT_PATTERN, contextText, candidateStart, candidateEnd, contextText.length());
        boolean einShaped = value.matches("\\d{2}[- ]\\d{7}");
        return taxIdGap >= 0 && (einShaped || ssnGap < 0 || taxIdGap <= ssnGap);
    }

    private ValidationEvidence validateCreditCard(String raw) {
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() < 13 || digits.length() > 19) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
        return CardCheck.passes(digits)
                ? ValidationEvidence.supports(DETECTOR_NAME, DETECTOR_VERSION)
                : ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
    }

    private ValidationEvidence validateDob(String raw, String contextText) {
        String value = raw.trim();
        if (!value.matches("\\d{1,2}[/-]\\d{1,2}[/-]\\d{4}")) {
            // Textual or otherwise non-standard dates can still be semantically valid; this
            // validator has no reliable opinion rather than falsely contradicting the AI.
            return ValidationEvidence.notApplicable(DETECTOR_NAME, DETECTOR_VERSION);
        }
        String normalized = value.replace('-', '/');
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("M/d/uuuu").withResolverStyle(ResolverStyle.STRICT);
        try {
            LocalDate date = LocalDate.parse(normalized, formatter);
            LocalDate today = LocalDate.now();
            if (date.isAfter(today) || date.isBefore(today.minusYears(125))) {
                return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
            }
            // Structural date validity is only supporting evidence for DOB when the supplied
            // semantic context actually ties the date to birth. Otherwise it is just a date.
            if (!hasExplicitDobContext(contextText)) {
                return ValidationEvidence.notApplicable(DETECTOR_NAME, DETECTOR_VERSION);
            }
            return ValidationEvidence.supports(DETECTOR_NAME, DETECTOR_VERSION);
        } catch (DateTimeException e) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
    }

    private boolean hasExplicitDobContext(String contextText) {
        if (contextText == null || contextText.isBlank()) {
            return false;
        }
        return Pattern.compile("(?i)\\b(?:date\\s+of\\s+birth|birth\\s*date|dob|born|birthday|birth)\\b")
                .matcher(contextText).find();
    }

    private ValidationEvidence validateCreditScore(String raw, String context) {
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() != 3) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
        int score;
        try {
            score = Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
        if (score < 300 || score > 850) {
            return ValidationEvidence.contradicts(DETECTOR_NAME, DETECTOR_VERSION);
        }
        if (context != null && SCORE_CONTEXT_PATTERN.matcher(context).find()) {
            return ValidationEvidence.supports(DETECTOR_NAME, DETECTOR_VERSION);
        }
        // A valid-range number without our known keywords is not enough to contradict semantic
        // understanding; AI may recognize other industry-specific score labels.
        return ValidationEvidence.notApplicable(DETECTOR_NAME, DETECTOR_VERSION);
    }

    private void detectInPage(PageInput page, PageInput previous, List<DetectedEntity> results) {
        String text = page.text();
        detectPattern(text, EMAIL_PATTERN, "EMAIL_ADDRESS", 0.90, page.pageNumber(), results);
        detectPattern(text, PHONE_PATTERN, "PHONE_NUMBER", 0.85, page.pageNumber(), results);
        // Kept as is (task 0162 item 6): routing and account on a check's MICR line, by the line's own fields. First, so
        // the own-label rule leaves those values to it.
        optInPatterns.detectCheckLinesOnly(text, page.pageNumber(), results);
        // Task 0162 (owner D1-D4): every kind found by its shape and decided by the one own-label rule. The scores,
        // character windows and unlabelled guesses of tasks 0069-0147 are gone (old detectors no longer called).
        ownLabelRule.detect(page, previous, results);
    }

    // ------------------------------------------------------------------------------------------------ task 0103

    /** SSN labels, also old, short and Spanish ones. */
    private static final Pattern SSN_LABEL_ANY = Pattern.compile(
            "(?i)(?<![a-z])(?:ssn|s\\.s\\.n\\.?|ss\\s*(?:#|no\\.?|num)|soc(?:ial|\\.)?\\s*sec(?:urity|\\.)?"
                    + "(?:\\s*(?:number|no\\.?|num|#))?|(?:n[uú]mero\\s+de\\s+)?seguro\\s+social)(?![a-z])");

    /**
     * Business labels that own the value right after them on the line ("Reference no. 123-45-6789"). Task 0130: the
     * one shared list, same words and shape as before.
     */
    private static final Pattern OTHER_OWNER_LABEL =
            com.securedoc.platform.application.detection.service.BusinessIdentifierLabels.OWNS_NEXT;

    /** Words that make a date something other than a birth date when they are its label. */
    private static final Pattern NON_BIRTH_DATE_WORDS = Pattern.compile(
            "(?i)(?<![a-z])(?:date\\s+of\\s+(?:sale|issue|service|loss|death|hire|filing|purchase)|sale|issue[ds]?|"
                    + "payment|due|closing|effective|authori[sz]ation|expir(?:ation|es|y|ed)|exp|report|signature|"
                    + "signed|contract|servicing|processing|statement|opened|since|dated|as\\s+of|period|from|"
                    + "through|thru|filed|recorded|received|posted|maturity|hired|employed|start(?:ed)?|ended|"
                    + "end|purchase[d]?|delivery|shipped|order(?:ed)?|revised|rev\\.?|printed|updated|created|"
                    + "modified|deadline|appointment|hearing|invoice|transaction|valid|death|died|deceased|iss|"
                    + "fecha\\s+de\\s+(?:emisi[oó]n|vencimiento|pago|firma))(?![a-z])");

    /** Birth labels, also old, short and Spanish ones. */
    private static final Pattern BIRTH_LABEL_ANY = Pattern.compile(
            "(?i)(?<![a-z])(?:date\\s+of\\s+birth|birth\\s*date|birthdate|b['’]?\\s*date|d\\.?\\s*o\\.?\\s*b\\.?|"
                    + "born(?:\\s+on)?|birthday|birth|fecha\\s+de\\s+nacimiento|f\\.?\\s*nac\\.?|nacid[oa](?:\\s+el)?|"
                    + "nacimiento)(?![a-z])");

    private static final Pattern SCORE_LABEL_ANY = Pattern.compile(
            "(?i)(?<![a-z])(?:credit\\s*score|fico(?:\\s*score)?|vantage\\s*score|vantagescore|beacon(?:\\s*score)?|"
                    + "empirica|credit\\s+rating|score|puntaje(?:\\s+de\\s+cr[eé]dito)?|"
                    + "puntuaci[oó]n(?:\\s+de\\s+cr[eé]dito)?)(?![a-z])");

    /** Spanish and short card words; on the number's own line they say it is a card. */
    private static final Pattern CARD_WORD_ANY = Pattern.compile(
            "(?i)(?<![a-z])(?:cards?|tarjeta|exp(?:iry|ires|iration)?\\.?|valid\\s+thru|cvv2?|cvc2?|visa|"
                    + "master\\s*card|amex|discover)(?![a-z])");

    /** The text on the value's line before it, back to the line start. */
    private static String lineBefore(String text, int start) {
        return text.substring(text.lastIndexOf('\n', Math.max(0, start - 1)) + 1, start);
    }

    /** An SSN label (any wording) before the value, nearer than another owner, or right after it on its line. */
    private static boolean ssnLabelOwns(String text, int start, int end) {
        int ssnBefore = precedingGap(SSN_LABEL_ANY, text, start, 120);
        int otherBefore = precedingGap(BUSINESS_IDENTIFIER_CONTEXT_PATTERN, text, start, 120);
        if (ssnBefore >= 0 && (otherBefore < 0 || ssnBefore <= otherBefore)) return true;
        // "287-65-4321 (SSN)"; a business label right before the value still owns it (task 0099).
        if (OTHER_OWNER_LABEL.matcher(lineBefore(text, start)).find()) return false;
        int lineEnd = text.indexOf('\n', end);
        String after = text.substring(end, Math.min(lineEnd < 0 ? text.length() : lineEnd, end + 25));
        return after.matches("[\\s(]*(?i:ssn|social\\s+security).*");
    }

    /** A birth label before the value (the value's line or the two above), nearer than any other date word. */
    private static boolean birthLabelOwns(String text, int start, int end) {
        int birth = precedingGap(BIRTH_LABEL_ANY, text, start, 160);
        int other = precedingGap(NON_BIRTH_DATE_WORDS, text, start, 160);
        if (birth >= 0 && (other < 0 || birth <= other)) return true;
        // "03/14/1979 (date of birth)"
        int lineEnd = text.indexOf('\n', end);
        String after = text.substring(end, Math.min(lineEnd < 0 ? text.length() : lineEnd, end + 25));
        return BIRTH_LABEL_ANY.matcher(after).lookingAt() || after.matches("\\s*[(\\[]?\\s*(?i:dob|date of birth|born).*");
    }

    /** Another date word is the nearest label before the date on its line, or heads its column on the line above. */
    private static boolean otherDateLabelOwns(String text, int start) {
        int other = precedingGap(NON_BIRTH_DATE_WORDS, text, start, 100);
        if (other < 0) return false;
        int birth = precedingGap(BIRTH_LABEL_ANY, text, start, 100);
        return birth < 0 || other < birth;
    }

    private static LocalDate date(int year, int month, int day) {
        try {
            return LocalDate.of(year, month, day);
        } catch (DateTimeException | IllegalArgumentException e) {
            return null;
        }
    }

    private static int month(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        String[][] names = {{"jan", "ene"}, {"feb"}, {"mar"}, {"apr", "abr"}, {"may"}, {"jun"}, {"jul"}, {"aug", "ago"},
                {"sep", "set"}, {"oct"}, {"nov"}, {"dec", "dic"}};
        for (int i = 0; i < names.length; i++) {
            for (String start : names[i]) if (n.startsWith(start)) return i + 1;
        }
        return 0;
    }

    private int nearestContextGap(Pattern labelPattern,
                                  String text,
                                  int candidateStart,
                                  int candidateEnd,
                                  int radius) {
        if (text == null || text.isBlank()) {
            return -1;
        }
        int windowStart = Math.max(0, candidateStart - radius);
        int windowEnd = Math.min(text.length(), candidateEnd + radius);
        String context = text.substring(windowStart, windowEnd);
        int relativeStart = candidateStart - windowStart;
        int relativeEnd = candidateEnd - windowStart;
        int best = Integer.MAX_VALUE;
        Matcher label = labelPattern.matcher(context);
        while (label.find()) {
            int gap;
            if (label.end() <= relativeStart) {
                gap = relativeStart - label.end();
            } else if (label.start() >= relativeEnd) {
                gap = label.start() - relativeEnd;
            } else {
                gap = 0;
            }
            best = Math.min(best, gap);
        }
        return best == Integer.MAX_VALUE ? -1 : best;
    }

    /** Task 0099: how far before {@code start} the nearest label of the pattern ends; -1 when none is that close. */
    private static int precedingGap(Pattern labelPattern, String text, int start, int radius) {
        int from = Math.max(0, start - radius);
        Matcher label = labelPattern.matcher(text);
        label.useTransparentBounds(true).region(from, start);
        int best = -1;
        while (label.find()) best = start - label.end();
        return best;
    }

    /** Only the match offsets are kept; the matched text itself is never carried out (task 0015). */
    private void detectPattern(String text, Pattern pattern, String entityType, double confidence,
                               int pageNumber, List<DetectedEntity> results) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            results.add(new DetectedEntity(
                    entityType, pageNumber, matcher.start(), matcher.end(), confidence,
                    DETECTOR_NAME, DETECTOR_VERSION));
        }
    }
}
