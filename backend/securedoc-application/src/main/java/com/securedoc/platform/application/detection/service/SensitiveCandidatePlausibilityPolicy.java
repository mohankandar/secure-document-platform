package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Type-specific plausibility guardrail for candidates that were already discovered by AI.
 *
 * <p>This class is intentionally not a discovery engine. The AI still receives every text-bearing
 * document first and may propose a candidate without any regex seed. This policy drops a structurally
 * impossible classification; since task 0103 most contextually doubtful ones are kept and sent to a
 * person for review instead of being dropped. Plausible uncertainty continues through normal
 * confidence/review policy.
 */
final class SensitiveCandidatePlausibilityPolicy {

    private static final Pattern BIRTH_CONTEXT = Pattern.compile(
            "(?i)\\b(?:date\\s+of\\s+birth|birth\\s*date|dob|born(?:\\s+on)?|birthday)\\b");

    private static final Pattern NON_BIRTH_DATE_CONTEXT = Pattern.compile(
            "(?i)\\b(?:(?:contract|sale|closing|effective|first\\s+payment|loan\\s+payment|"
                    + "signature|authorization|issue|report|servicing|expiration)\\s+date|date\\s+of\\s+sale|date|"
                    // Task 0147 (D13): an ID card's own words for its other dates.
                    + "exp|expires?|expiry|expired|expiration|iss|issued|valid\\s+(?:until|thru|through|to))\\b");

    private static final Pattern SSN_CONTEXT = Pattern.compile(
            "(?i)\\b(?:ssn|social\\s+security(?:\\s+number)?)\\b");

    /**
     * Labels for tax/business identifiers that can also contain nine digits but are not SSNs.
     * These are intentionally separate from the generic business-identifier pattern because
     * government tax forms frequently present "Federal ID Number OR Social Security Number"
     * in the same visual cell. The candidate must be bound to the nearest applicable label.
     */
    private static final Pattern NON_SSN_TAX_ID_CONTEXT = Pattern.compile(
            "(?i)\\b(?:federal\\s+(?:employer\\s+)?id(?:entification)?(?:\\s+number)?|"
                    + "employer\\s+identification(?:\\s+number)?|e\\.?i\\.?n\\.?|f\\.?e\\.?i\\.?n\\.?|"
                    + "business\\s+(?:tax\\s+)?id(?:entification)?(?:\\s+number)?|"
                    // Task 0138: "Individual Taxpayer Identification Number" is an ITIN's label; an ITIN counts as an SSN.
                    + "(?<!individual\\s)taxpayer\\s+identification(?:\\s+number)?|tax\\s+id(?:entification)?(?:\\s+number)?)\\b");

    private static final Pattern CARD_CONTEXT = Pattern.compile(
            "(?i)\\b(?:credit\\s+card|debit\\s+card|card\\s*(?:number|no\\.?|#)|payment\\s+card|"
                    + "pan|visa|master\\s*card|mastercard|amex|american\\s+express|discover)\\b");

    private static final Pattern SCORE_CONTEXT = Pattern.compile(
            "(?i)\\b(?:your\\s+credit\\s+score|credit\\s+score|fico(?:\\s+score)?|"
                    + "vantage(?:score)?(?:\\s+score)?|beacon\\s+score)\\b");

    private static final Pattern SCORE_RANGE_CONTEXT = Pattern.compile(
            "(?i)(?:range\\s+of\\s+scores|scores?\\s+range|range\\s+from|low\\s+of\\s+300|"
                    + "high\\s+of\\s+850|300\\s*(?:to|-)\\s*850|example|illustrative)");

    /** Task 0130: the one shared business-label list (was its own, shorter list). */
    private static final Pattern BUSINESS_IDENTIFIER_CONTEXT = BusinessIdentifierLabels.ANYWHERE;

    private static final List<DateTimeFormatter> DOB_FORMATTERS = List.of(
            strict("M/d/uuuu"),
            strict("M-d-uuuu"),
            strict("uuuu-M-d"),
            textFormatter("MMM d, uuuu"),
            textFormatter("MMMM d, uuuu"),
            textFormatter("d MMM uuuu"),
            textFormatter("d MMMM uuuu")
    );

    Evaluation evaluate(EntityType type,
                        String matchedText,
                        String trustedContext,
                        boolean maskSsnLastFour,
                        ValidationOutcome deterministicValidation) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(deterministicValidation, "deterministicValidation");
        String value = matchedText == null ? "" : matchedText.trim();
        String context = trustedContext == null ? "" : trustedContext;

        return switch (type) {
            case DATE_OF_BIRTH -> evaluateDob(value, context);
            case SSN -> evaluateSsn(value, context, maskSsnLastFour, deterministicValidation);
            case CREDIT_CARD_NUMBER -> evaluateCreditCard(value, context, deterministicValidation);
            case CREDIT_SCORE -> evaluateCreditScore(value, context);
            case PERSON_NAME -> evaluateName(value);
            // Task 0130 (item 4): a routing number whose check digit fails, with no routing label owning it, is not one
            // (the validator says CONTRADICTS only then).
            case BANK_ROUTING_NUMBER -> deterministicValidation == ValidationOutcome.CONTRADICTS
                    ? Evaluation.reject("ROUTING_CHECKSUM") : evaluateShape(type, value);
            case BANK_ACCOUNT_NUMBER, ITIN, EIN, DRIVERS_LICENSE_NUMBER, PASSPORT_NUMBER, NATIONAL_ID_NUMBER, CVV, PIN ->
                    evaluateShape(type, value);
            default -> Evaluation.accept();
        };
    }

    /**
     * Task 0103: the kinds the AI is now asked for too. Only the shape is checked (the digits a value of the kind can
     * have); what it is in the sentence is the AI's reading, and an AI-only finding goes to a person anyway.
     */
    private static Evaluation evaluateShape(EntityType type, String value) {
        int digits = digits(value).length();
        boolean onlyDigits = value.matches("[0-9 \\-]+");
        boolean fits = switch (type) {
            case BANK_ROUTING_NUMBER -> digits == 9 && onlyDigits;
            case BANK_ACCOUNT_NUMBER -> digits >= 4 && digits <= 17 && onlyDigits;
            case ITIN -> digits == 9 && onlyDigits && digits(value).startsWith("9");
            case EIN -> digits == 9 && onlyDigits;
            case NATIONAL_ID_NUMBER -> digits >= 2 && value.length() <= 24 && value.matches("[A-Za-z0-9 \\-]+");
            case DRIVERS_LICENSE_NUMBER -> (digits >= 4 && value.length() <= 20 && value.matches("[A-Za-z0-9 \\-]+"))
                    || ValueShapes.washingtonLicence(value);
            case PASSPORT_NUMBER -> digits >= 4 && value.length() <= 20
                    && value.matches("[A-Za-z0-9 \\-]+");
            case CVV -> digits >= 3 && digits <= 4 && onlyDigits;
            case PIN -> digits >= 4 && digits <= 6 && onlyDigits;
            default -> true;
        };
        return fits ? Evaluation.accept() : Evaluation.reject(type.name() + "_SHAPE");
    }

    /** Task 0072: a form of a name: letters, no digits, not a sentence. What it means is the AI's and the person's. */
    private static Evaluation evaluateName(String value) {
        boolean name = value.length() >= 2 && value.length() <= 80 && value.chars().noneMatch(Character::isDigit)
                && value.chars().filter(Character::isLetter).count() >= 2 && value.split("\\s+").length <= 8;
        return name ? Evaluation.accept() : Evaluation.reject("NAME_NOT_A_NAME");
    }

    private Evaluation evaluateDob(String value, String rawContext) {
        String context = withBirthLabelsOneLetterOff(rawContext);
        LocalDate parsed = parsePlausibleBirthDate(value);
        if (parsed == null) {
            return Evaluation.reject("DOB_VALUE_NOT_DATE");
        }
        int birthGap = nearestContextGap(BIRTH_CONTEXT, value, context);
        // Task 0130 (item 7): the bare "date" of a birth label ("Birth Date", "Date of Birth") is that label's own
        // word, not another date's label; and only a nearer other-date label owns the value (a tie does not).
        String otherDates = withoutBirthLabels(context);
        int nonBirthDateGap = nearestContextGap(NON_BIRTH_DATE_CONTEXT, value, otherDates);
        // A birth label right before the value, with no other date label between, owns it; a label after the value
        // ("DOB: 01/02/1980 Issue Date ...") starts the next field.
        int birthBefore = precedingGap(BIRTH_CONTEXT, value, context);
        int otherBefore = precedingGap(NON_BIRTH_DATE_CONTEXT, value, otherDates);
        boolean birthOwns = birthBefore >= 0 && birthBefore <= 40 && (otherBefore < 0 || birthBefore < otherBefore);
        if (!birthOwns && nonBirthDateGap >= 0 && nonBirthDateGap <= 60
                && (birthGap < 0 || nonBirthDateGap < birthGap)) {
            // The document names the date as another date ("First Payment Date"): clearly something else.
            return Evaluation.reject("DOB_CONTEXT_NOT_BIRTH");
        }
        if (birthGap < 0 || birthGap > 80) {
            // Task 0103: no label either way is not "something else": a person decides.
            return Evaluation.review("DOB_NO_BIRTH_LABEL");
        }
        return Evaluation.accept();
    }

    /** The context with every birth label blanked out (same length, so every place stays where it was). */
    /** Task 0244 part 2: birth label phrases (letters joined) a one-letter misreading may stand for. */
    private static final List<String> BIRTH_PHRASES = List.of("dateofbirth", "birthdate");
    private static final Pattern WORD = Pattern.compile("\\p{L}+");

    /**
     * Task 0244 part 2 (design chat 6 Dec 02:36; v6e-12's bank application read "Date off Birth"): one to three words
     * whose letters, joined, are a birth label with exactly one letter stray, missing, doubled or changed are read as
     * "dob" (the length kept, so every gap stays as it was). The date's own checks are as before.
     */
    static String withBirthLabelsOneLetterOff(String context) {
        if (context == null || context.isEmpty()) return context;
        List<int[]> words = new java.util.ArrayList<>();
        var m = WORD.matcher(context);
        while (m.find()) words.add(new int[] {m.start(), m.end()});
        StringBuilder out = new StringBuilder(context);
        for (int i = 0; i < words.size(); i++) {
            for (int n = 1; n <= 3 && i + n <= words.size(); n++) {
                int start = words.get(i)[0];
                int end = words.get(i + n - 1)[1];
                String letters = context.substring(start, end).toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
                if (BIRTH_PHRASES.stream().noneMatch(p -> !p.equals(letters) && oneEdit(letters, p))) continue;
                for (int k = start; k < end; k++) out.setCharAt(k, ' ');
                out.replace(start, start + 3, "dob");
                i += n - 1;
                break;
            }
        }
        return out.toString();
    }

    private static boolean oneEdit(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) return false;
        int i = 0;
        int j = 0;
        int edits = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) {
                i++;
                j++;
                continue;
            }
            if (++edits > 1) return false;
            if (a.length() > b.length()) i++;
            else if (a.length() < b.length()) j++;
            else {
                i++;
                j++;
            }
        }
        return edits + (a.length() - i) + (b.length() - j) <= 1;
    }

    private static String withoutBirthLabels(String context) {
        StringBuilder out = new StringBuilder(context);
        var m = BIRTH_CONTEXT.matcher(context);
        while (m.find()) {
            for (int i = m.start(); i < m.end(); i++) out.setCharAt(i, ' ');
        }
        return out.toString();
    }

    /** Task 0130: the gap from the nearest label that stands before the value (-1 when none does). */
    private int precedingGap(Pattern labelPattern, String value, String context) {
        if (value == null || value.isBlank() || context == null || context.isBlank()) return -1;
        int nearest = Integer.MAX_VALUE;
        int valueStart = context.indexOf(value);
        while (valueStart >= 0) {
            var labels = labelPattern.matcher(context);
            labels.region(0, valueStart);
            while (labels.find()) nearest = Math.min(nearest, valueStart - labels.end());
            valueStart = context.indexOf(value, valueStart + 1);
        }
        return nearest == Integer.MAX_VALUE ? -1 : nearest;
    }

    private Evaluation evaluateSsn(String value,
                                   String context,
                                   boolean maskSsnLastFour,
                                   ValidationOutcome deterministicValidation) {
        String digits = digits(value);
        int ssnGap = nearestContextGap(SSN_CONTEXT, value, context);
        int nonSsnTaxIdGap = nearestContextGap(NON_SSN_TAX_ID_CONTEXT, value, context);
        int businessIdentifierGap = nearestContextGap(BUSINESS_IDENTIFIER_CONTEXT, value, context);
        boolean explicitSsnContext = ssnGap >= 0 && ssnGap <= 80;
        boolean nonSsnTaxIdContext = nonSsnTaxIdGap >= 0 && nonSsnTaxIdGap <= 80;
        boolean businessIdentifierContext = businessIdentifierGap >= 0 && businessIdentifierGap <= 80;

        if (digits.length() == 4) {
            if (!maskSsnLastFour) {
                return Evaluation.reject("SSN_LAST4_POLICY_DISABLED");
            }
            return explicitSsnContext
                    ? Evaluation.accept()
                    : Evaluation.review("SSN_LAST4_WITHOUT_SSN_CONTEXT");
        }

        if (digits.length() != 9) {
            return Evaluation.reject("SSN_VALUE_NOT_NINE_DIGITS");
        }

        // EIN/FEIN and similar business tax IDs are nine digits too. Government forms can place
        // "Federal ID Number" and "Social Security Number" in the same cell, so the presence of
        // SSN wording somewhere nearby is not sufficient. When this exact value is closer to a
        // non-SSN tax-ID label, reject it as an SSN. The common EIN 2-7 rendering is an additional
        // strong signal, but proximity is what keeps a real 3-2-4 SSN below the SSN label valid.
        boolean einShaped = value.matches("\\d{2}[- ]\\d{7}");
        if (einShaped) {
            return Evaluation.reject("SSN_EIN_SHAPE");
        }
        if (nonSsnTaxIdContext
                && (!explicitSsnContext || nonSsnTaxIdGap <= ssnGap)) {
            return Evaluation.review("SSN_NON_PERSON_TAX_ID_CONTEXT");
        }
        if (deterministicValidation == ValidationOutcome.CONTRADICTS) {
            return Evaluation.reject("SSN_INVALID_STRUCTURE");
        }
        // Task 0130 (D7, item 3): a business label right before the value ("Form Reference 123-45-6789") and no SSN
        // label near it. A never-issued value is dropped above (the validator contradicts it); any other value goes to
        // a person, as task 0103 had it (owner 2026-11-30, option B).
        int businessBefore = precedingGap(BUSINESS_IDENTIFIER_CONTEXT, value, context);
        if (!explicitSsnContext && businessBefore >= 0 && businessBefore <= 40) {
            return Evaluation.review("SSN_BUSINESS_IDENTIFIER_CONTEXT");
        }
        if (businessIdentifierContext
                && (!explicitSsnContext || businessIdentifierGap < ssnGap)) {
            return Evaluation.review("SSN_BUSINESS_IDENTIFIER_CONTEXT");
        }
        if (explicitSsnContext) {
            return Evaluation.accept();
        }

        // A classic 3-2-4 rendering is still plausible enough for review even when the page has
        // weak semantic context. A bare nine-digit business identifier is not.
        boolean classicSsnShape = value.matches("\\d{3}[- ]\\d{2}[- ]\\d{4}");
        return classicSsnShape
                ? Evaluation.accept()
                : Evaluation.review("SSN_UNLABELED_COMPACT_NUMBER");
    }

    private Evaluation evaluateCreditCard(String value,
                                           String context,
                                           ValidationOutcome deterministicValidation) {
        String digits = digits(value);
        if (digits.length() < 13 || digits.length() > 19) {
            // V1 policy: last-four-only/masked PAN display is not independently redacted.
            return Evaluation.reject("CARD_NOT_FULL_PAN");
        }

        int cardGap = nearestContextGap(CARD_CONTEXT, value, context);
        int businessIdentifierGap = nearestContextGap(BUSINESS_IDENTIFIER_CONTEXT, value, context);
        boolean cardContext = cardGap >= 0 && cardGap <= 100;
        boolean businessIdentifierContext = businessIdentifierGap >= 0 && businessIdentifierGap <= 80;
        if (deterministicValidation == ValidationOutcome.CONTRADICTS && !cardContext) {
            // Task 0130 (D7, item 3): the check digit fails and nothing calls it a card: not a card number
            // ("Servicing Reference 6011223344556678"; task 0103 sent it to a person).
            return Evaluation.reject("CARD_LUHN_NO_CARD_LABEL");
        }
        if (businessIdentifierContext && (!cardContext || businessIdentifierGap < cardGap)) {
            return Evaluation.review("CARD_BUSINESS_IDENTIFIER_CONTEXT");
        }
        if (cardContext) {
            // Luhn remains supporting evidence only. A model-found, properly grounded full PAN in
            // explicit card context may still reach review if Luhn contradicts it.
            return Evaluation.accept();
        }
        return deterministicValidation == ValidationOutcome.SUPPORTS
                ? Evaluation.accept()
                : Evaluation.review("CARD_NO_PAYMENT_CONTEXT_OR_LUHN_SUPPORT");
    }

    private Evaluation evaluateCreditScore(String value, String context) {
        if (!value.matches("\\d{3}")) {
            return Evaluation.reject("SCORE_NOT_THREE_DIGITS");
        }
        int score;
        try {
            score = Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return Evaluation.reject("SCORE_NOT_NUMERIC");
        }
        if (score < 300 || score > 850) {
            return Evaluation.reject("SCORE_OUT_OF_RANGE");
        }
        // A range the page explains (300 to 850) is clearly not a person's score.
        if (isExplanatoryScoreValue(score, value, context)) {
            return Evaluation.reject("SCORE_EXPLANATORY_RANGE");
        }
        if (!hasAssociatedContext(SCORE_CONTEXT, value, context, 120)) {
            return Evaluation.review("SCORE_NO_CREDIT_CONTEXT");
        }
        return Evaluation.accept();
    }


    private boolean isExplanatoryScoreValue(int score, String value, String context) {
        if (!SCORE_RANGE_CONTEXT.matcher(context).find()) {
            return false;
        }

        // The common explanatory endpoints must never become a customer's score merely because
        // the same page also contains a real credit score.
        if (score == 300 || score == 850) {
            return true;
        }

        String quoted = Pattern.quote(value);
        Pattern candidateInRange = Pattern.compile(
                "(?i)(?:\\b" + quoted + "\\b\\s*(?:to|through|-)\\s*\\d{3}\\b"
                        + "|\\b\\d{3}\\b\\s*(?:to|through|-)\\s*\\b" + quoted + "\\b"
                        + "|(?:low|high)\\s+of\\s+\\b" + quoted + "\\b)");
        return candidateInRange.matcher(context).find();
    }

    /**
     * Returns the smallest character gap between this exact grounded value and a semantic label.
     * A broad page window can contain multiple unrelated fields, so simple label presence is not
     * enough to establish that the label describes this candidate.
     */
    private int nearestContextGap(Pattern labelPattern, String value, String context) {
        if (value == null || value.isBlank() || context == null || context.isBlank()) {
            return -1;
        }

        int nearest = Integer.MAX_VALUE;
        int valueStart = context.indexOf(value);
        while (valueStart >= 0) {
            int valueEnd = valueStart + value.length();
            var labels = labelPattern.matcher(context);
            while (labels.find()) {
                int gap;
                if (labels.end() <= valueStart) {
                    gap = valueStart - labels.end();
                } else if (valueEnd <= labels.start()) {
                    gap = labels.start() - valueEnd;
                } else {
                    gap = 0;
                }
                nearest = Math.min(nearest, gap);
            }
            valueStart = context.indexOf(value, valueStart + 1);
        }
        return nearest == Integer.MAX_VALUE ? -1 : nearest;
    }

    private boolean hasAssociatedContext(Pattern labelPattern,
                                         String value,
                                         String context,
                                         int maxGapChars) {
        int gap = nearestContextGap(labelPattern, value, context);
        return gap >= 0 && gap <= maxGapChars;
    }

    /**
     * {@code securedoc.detection.date-stray-mark.enabled} (default on since round 24): OCR reads a speck after a birth date's month word
     * as ":" or "." ("born July: 27, 1964"); the text AI names the date with the mark, and no date format reads it, so a
     * date the AI found was dropped as no date. With this on, one ":" or "." right after a leading month word is read
     * away; the formats still decide whether the rest is a date.
     */
    private static volatile boolean strayMarkAfterMonth;

    static void strayMarkAfterMonth(boolean on) {
        strayMarkAfterMonth = on;
    }

    private static final Pattern STRAY_MARK_AFTER_MONTH = Pattern.compile("^(\\p{L}{3,9})[:.](?=\\s)");

    private LocalDate parsePlausibleBirthDate(String value) {
        LocalDate date = parseBirthDate(value);
        // Only the dashed month-name form is added here; any other form the birth-date reading refuses stays refused.
        if (date == null && OwnLabelRule.monthNameDashDate()) {
            LocalDate dashed = OwnLabelRule.monthNameDashDate(value);
            LocalDate today = LocalDate.now();
            if (dashed != null && !dashed.isAfter(today) && !dashed.isBefore(today.minusYears(125))) return dashed;
        }
        if (date != null || !strayMarkAfterMonth) return date;
        var mark = STRAY_MARK_AFTER_MONTH.matcher(value);
        return mark.find() ? parseBirthDate(mark.group(1) + value.substring(mark.end())) : null;
    }

    private LocalDate parseBirthDate(String value) {
        LocalDate today = LocalDate.now();
        for (DateTimeFormatter formatter : DOB_FORMATTERS) {
            try {
                LocalDate date = LocalDate.parse(value, formatter);
                if (date.isAfter(today) || date.isBefore(today.minusYears(125))) {
                    return null;
                }
                return date;
            } catch (DateTimeException ignored) {
                // Try next supported representation.
            }
        }
        return null;
    }

    private static DateTimeFormatter strict(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.US).withResolverStyle(ResolverStyle.STRICT);
    }

    private static DateTimeFormatter textFormatter(String pattern) {
        return new DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern(pattern)
                .toFormatter(Locale.US)
                .withResolverStyle(ResolverStyle.STRICT);
    }

    private static String digits(String value) {
        return value == null ? "" : value.replaceAll("[^0-9]", "");
    }

    /**
     * @param review task 0103: plausible by its shape, but the words around it are missing or point elsewhere; the
     *               finding is kept and goes to a person (a missing label never drops a value)
     */
    record Evaluation(boolean plausible, String reasonCode, boolean review) {
        Evaluation {
            reasonCode = reasonCode == null || reasonCode.isBlank() ? "UNSPECIFIED" : reasonCode;
        }

        Evaluation(boolean plausible, String reasonCode) {
            this(plausible, reasonCode, false);
        }

        static Evaluation accept() {
            return new Evaluation(true, "PLAUSIBLE");
        }

        static Evaluation reject(String reasonCode) {
            return new Evaluation(false, reasonCode);
        }

        /** Task 0103: kept, for a person. */
        static Evaluation review(String reasonCode) {
            return new Evaluation(true, reasonCode, true);
        }
    }
}
